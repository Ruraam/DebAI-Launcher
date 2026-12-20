# Backend19 — infrastructure Debian/UML native

## Objectif

Retirer progressivement les mécanismes hérités d'Arch et de PRoot, en gardant
Debian/UML comme environnement natif. PRoot reste l'environnement de
développement tant que UML ne peut pas le remplacer intégralement.

## Lot 1 — crash à l'arrêt d'UML et au changement de backend

Cause démontrée, relevée dans logcat sur le S24+ :

```
FATAL EXCEPTION: main
java.lang.IllegalStateException: UML stopping
    at dev.omalauncher.linux.UmlRuntime.request(UmlRuntime.kt:43)
    at dev.omalauncher.linux.UmlRuntime.terminal(UmlRuntime.kt:59)
    at dev.omalauncher.Runtime$umlCommands$1$1(Runtime.kt:252)
```

Une commande UML demandée pendant l'arrêt (par exemple une liste de
fichiers, un terminal ou une action de widget relancées par une
`LaunchedEffect` Compose) touchait `check(phase == Starting || Ready)` dans
`UmlRuntime.request`, et l'exception remontait non attrapée dans le
dispatcher Android de l'UI : le launcher était tué.

Contournement du propriétaire : changer la RAM UML avant l'arrêt évite de
provoquer l'arrêt pendant qu'une commande est en cours. Ce n'est pas un
correctif.

Correctif `0ee4fb86` : `UmlCommands.run` renvoie un `ShellResult` d'erreur
(code 1, message du runtime) quand la connexion échoue ou quand le travail
se termine exceptionnellement, au lieu de propager l'exception.
`CancellationException` continue de remonter pour que l'annulation garde son
sens. Couvert par `LinuxCommandsTest`.

Suite, sur l'APK `b737503b` : le même type de crash subsistait à un autre
endroit, `ShellGuestFiles.existing` levant `IOException: UML stopping`
depuis un `LaunchedEffect` qui rafraîchissait le catalogue du tiroir pendant
l'arrêt. `LinuxAppCatalog` garde désormais sa liste précédente quand le
backend échoue, et le chargement des icônes ne peut plus tuer l'UI
(`dbb23f85`). Aucune trace ne permet de corréler la taille de RAM au crash :
les deux sens de changement (4 vers 2 et 2 vers 4) produisent la même
exception, et l'app ne journalise ni `mem=` ni la préférence. Le changement
de RAM n'est donc pas la cause démontrée.

## Lot 2 — gestionnaire de fichiers sous UML

Cause du `/root` et du « Système » vides : l'écran transformait toute erreur
de liste en liste vide (`runCatching { ... }.getOrDefault(emptyList())`),
donc un guest arrêté, un arrêt en cours ou une commande refusée
ressemblaient à un dossier vide.

Correctif : l'écran garde le `Result` de la liste, affiche le message
d'erreur du guest en rouge avec une action « retry », et ne montre plus
jamais une erreur comme un dossier vide. Le titre de la fenêtre distingue
désormais les deux systèmes (« Android · … » pour `phone:`, « linux · … »
pour Debian), sans nouveau repli vers PRoot : `Runtime.guestFiles` choisit
`ShellGuestFiles` dès qu'UML est sélectionné.

Couvert par `ShellGuestFilesTest` (échec de listing portant le message du
guest).

## Lot 3 - audit de performances UML

Même banc dans la session PRoot et dans le guest UML (copie isolée, 2 Gio,
64 Mio de données, même image de test) :

| Mesure | PRoot | Guest UML | Rapport |
|---|---|---|---|
| CPU, sha256 de 64 Mio | 320 ms | 740 ms | 2,3x |
| 100 fork+exec | 1254 ms | 4183 ms | 3,3x |
| Écriture 64 Mio, fsync | 323 ms | 790 ms | 2,4x |
| Lecture 64 Mio | 64 ms | 90 ms | 1,4x |
| Réseau DNS/connexion/total | 0,16/0,26/0,55 s | 0,21/0,25/0,47 s | équivalent |

Le coût dominant est la création de processus (12,5 ms à 41,8 ms par
fork+exec), puis le CPU (un seul vCPU, UML interprété sur ARM64). Le réseau
n'est pas en cause. Ces surcoûts viennent du noyau UML : aucun correctif de
code ne les démontre sans changer le noyau ou le chantier multicœur, hors
périmètre.

Démarrage d'OpenCode : il n'est pas installé dans l'image de test. Les
facteurs mesurés (3,3x sur les forks, 2,3x sur le CPU) expliquent un
démarrage lent, mais « Restarting service… » demande les journaux
d'OpenCode sur le disque réel du propriétaire. Aucune correction à
l'aveugle.

Widgets : les commandes périodiques sont dédupliquées à une seconde et
coûtent au pire un processus invité toutes les 5 s, sous 1 % d'un vCPU.
Aucun surcoût démontré.

Aucun correctif de code n'est justifié par ces mesures.

## Audit approfondi des performances UML (S24+, Exynos 2400)

### Carte des cœurs et ordonnancement

| CPU | Fréquence max | Capacité | Cœur présumé |
|---|---|---|---|
| cpu0-3 | 1,96 GHz | 253 | Cortex-A520 |
| cpu4-6 | 2,59 GHz | 653 | Cortex-A720 |
| cpu7-8 | 2,90 GHz | 730 | Cortex-A720 |
| cpu9 | 3,20 GHz | 1024 | Cortex-X4 |

Affinité réelle : `0-9` (aucun épinglage). Une tâche CPU en PRoot et le processus
`libuml` sont toutefois servis par cpu9 (Cortex-X4) : 40 échantillons sur 40
pour libuml. En charge, cpu9 mesuré à 2,2-2,3 GHz (pas 3,2). Zones thermiques
non lisibles depuis le shell Android : température non mesurable ainsi.

### Mesures PRoot détaillées (3 tours, stables)

| Bench | real | user | sys |
|---|---|---|---|
| CPU sha256 64 Mio | 0,11 s | 0,05 s | 0,08 s |
| 100 fork+exec | 0,29 s | 0,08 s | 0,09 s |
| Écriture 64 Mio fsync | 0,08 s | 0 | 0,07 s |
| Lecture 64 Mio | 0,017 s | 0 | 0,015 s |

110 changements de contexte volontaires. Les mesures précédentes (CPU 320 ms,
100 forks 1254 ms) diffèrent de 3 à 4 fois : la variance selon la charge et le
cœur attribué domine, d'où l'exigence de répétitions alternées.

### UML

Instructions ARM64 natives : les écarts ne sont pas une interprétation CPU.
Chaque appel système de l'invité passe par le noyau UML (processus hôte), sur
un seul vCPU. Les ratios précédents (2,3x CPU, 3,3x forks, 2,4x écriture,
réseau comparable) n'ont pas pu être reproduits aujourd'hui : le harnais de
test `app_process` a été tué au démarrage de façon répétée (aucun OOM dans
logcat, même symptôme intermittent qu'ailleurs). Aucune conclusion chiffrée
n'a été extrapolée à sa place.

### Classification

- Limitation intrinsèque d'UML : un seul vCPU (hors chantier SMP), coût de
  transition invité vers noyau UML pour chaque appel système, mémoire de
  l'invité servie depuis le processus hôte.
- Optimisable dans notre implémentation : le nombre de processus invités par
  opération. `UmlCommands` lance un `exec` complet par commande, sans session
  réutilisable ; le catalogue lit un fichier `.desktop` par commande et une
  icône par commande.

### Optimisations proposées, classées

1. Session shell persistante dans le superviseur - gain élevé (une commande
   coûte un fork+exec d'invité, ~42 ms mesurés), complexité moyenne, risque
   moyen (isolation entre commandes à préserver).
2. Regrouper les lectures du catalogue : une commande qui liste et concatène
   les `.desktop`, une pour toutes les icônes - gain élevé pour le tiroir,
   complexité faible, risque faible.
3. Regrouper les commandes de l'écran Fichiers (liste + lieux + icône) -
   gain moyen, complexité faible, risque faible.
4. Réduire les allers-retours protocolaires (trames de 1536 octets
   acquittées une à une) - gain sur les gros transferts, complexité moyenne,
   risque moyen.
5. Ne rien changer à l'affinité ni aux fréquences : non demandé, non démontré
   utile, et la limitation est le mono-vCPU.

OpenCode : non installé dans l'image de test ; « Restarting service… » exige
ses journaux sur le disque réel. Les coûts mesurés (fork+exec dominant)
expliquent un démarrage lent mais ne prouvent pas la cause du message.

## Audit du compte de temps CPU UML ARM64

Symptôme matériel : `time bash -c 'for ((i=0;i<500000;i++)); do :; done'`
donne real 19,010 s, user 0,000 s, sys 4,470 s, et les compteurs user/nice
de /proc/stat restent à zéro.

Chaîne du défaut (décrite par le patch upstream de Thomas Weißschuh,
[PATCH RFC] um: time: fix userspace detection during tick accounting, 17 juin
2025) : `um_timer()` -> handler du tick -> `tick_periodic()` ->
`update_process_times(user_mode(get_irq_regs()))` ->
`account_process_tick(task, user_tick=false)` : le contexte interrompu n'est
jamais marqué utilisateur, donc tout le temps est crédité au système.

Vérification dans notre arbre (`kernel-study/uml`, commit 32e5e10b,
Linux 7.2.0-rc4) :

- `arch/um/kernel/time.c` : `um_timer()` ne positionne pas
  `get_irq_regs()->regs.is_user`. Le correctif upstream est **absent**.
- `arch/um/os-Linux/signal.c` : `sig_handler_common()` met `r.is_user = 0`,
  et le chemin du timer (`deliver_alarm()` -> `timer_alarm_handler(NULL)`
  -> `memset(&regs, 0, sizeof(regs))`) laisse `is_user` à 0.
- `struct pt_regs` contient `struct uml_pt_regs regs` (ptrace-generic.h) :
  c'est bien `regs->regs.is_user` que le patch viserait.
- `account_process_tick()` est déclarée dans `include/linux/kernel_stat.h`
  (code générique, non présent en entier dans cet arbre partiel).

Conséquences : CPUCLOCK_VIRT ne progresse pas, ITIMER_VIRTUAL/SIGVTALRM ne
se déclenchent pas (le selftest `tools/testing/selftests/timers/posix_timers.c`
s'y bloque, absent de cet arbre partiel), et les outils qui lisent le temps
user (`ps`, `top`) affichent 0. `get_irq_regs()` ne servait ici qu'au
mconsole, faute de l'infrastructure générique dans l'arbre partiel.

Peut-il expliquer les problèmes de temporisation d'OpenCode ? Ce n'est pas
démontré : la boucle de readiness (/api/info 503) et les 174 s de
« Location services » viennent de l'initialisation du serveur. Le compte de
temps cassé peut fausser des timeouts basés sur ITIMER_VIRTUAL ou des
mesures de CPU, à vérifier par trace avant toute conclusion. La mesure du
bash loop (19 s) n'était pas isolée (OpenCode redémarrait) : à refaire au
calme.

Recommandation (audit seulement) : évaluer le patch upstream sur une copie,
avec le selftest posix_timers, avant toute application. Ne toucher ni HZ, ni
PREEMPT, ni SMP pour ce défaut.

## Préparation des variantes de noyau K0 à K4

Source épinglée récupérée : `zalexdev/linux-um-arm64` à
`32e5e10b81d8882bdaf77b71e4106a941840c750`, exactement la révision que le
launcher utilise (2,1 Go, arbre complet local).

Vérifications Kconfig hors ligne (defconfig ARM64 UML puis options, sans
aucune compilation) :

- Base : `CONFIG_HZ=100`, `PREEMPT_VOLUNTARY`, `UML_SUBARCH_SUPPORTS_SMP=y`,
  SMP désactivé (`NR_CPUS=1`).
- K2 (ULPM) : toutes les options demandées passent en `=y` (NAMESPACES,
  USER_NS, PID_NS, NET_NS, IPC_NS, UTS_NS, CGROUPS, SECCOMP,
  SECCOMP_FILTER, FUSE_FS, SQUASHFS et ses 6 variantes, OVERLAY_FS,
  BLK_DEV_LOOP). `CGROUP_NS` n'existe plus dans ce noyau et est ignorée.
- K3 (K2 + SMP) : `CONFIG_SMP=y`, `CONFIG_NR_CPUS=4`. Incompatibilités
  automatiques : le time-travel UML et la suspension sont désactivés
  (`depends on !SMP`).
- K4 (K2 + préemption complète) : `CONFIG_PREEMPT=y`, HZ reste 100, options
  ULPM intactes.

Artefacts : `patches/uml/cpu-accounting.patch` (correctif upstream adapté à
`um_timer`, à valider par le selftest POSIX timers ; reserves : `get_irq_regs()`
peut être NULL, un tick pendant un appel système serait crédité à
l'utilisateur) et `scripts/uml-kernel-variant.sh` (applique une variante à un
arbre configuré).

Reste à faire : constructions CI des variantes, puis tests progressifs sur
copie isolée (comptage CPU, ULPM/LPK, SMP à 1/2/4 vCPU, PREEMPT) avant toute
intégration à l'APK.

## Protocole de validation matérielle de K1

Même copie isolée du disque pour K0 et K1 (jamais l'original), même APK,
même harnais, mêmes conditions. Chaque test donne PASS, FAIL ou NA.

1. Selftests POSIX timers : `tools/testing/selftests/timers/posix_timers`,
   en particulier le cas ITIMER_VIRTUAL/SIGVTALRM (il se bloque quand
   CPUCLOCK_VIRT n'avance pas).
2. ITIMER_VIRTUAL/SIGVTALRM : armer un timer virtuel court sur une boucle
   CPU et vérifier que le signal arrive après le temps virtuel demandé,
   ni immédiatement ni jamais.
3. CLOCK_PROCESS_CPUTIME_ID : `clock_gettime` avant/après une boucle CPU
   doit progresser d'un ordre égal au temps réel de la boucle.
4. Horloges invité/hôte : comparer CLOCK_MONOTONIC du guest à la durée
   murale mesurée côté Android sur la même fenêtre (tolérance de quelques %).
5. /proc/stat et getrusage sous charge étalonnée : une boucle utilisateur
   doit donner user dominant, une boucle d'appels système (lectures
   /dev/zero) doit donner sys dominant.
6. CPU au repos : delta de /proc/stat sur 60 s sans tâche, user quasi nul.
7. Performances K0/K1 : banc identique (sha256 64 Mio, 100 forks,
   écriture/lecture), trois tours alternés, comparer l'enveloppe de variance.

Critères de justesse (au-delà de la disparition du zéro) :

- user progresse et approche le temps CPU réel de la tâche utilisateur
  (±20 % du temps réel pour une tâche purement CPU) ;
- SIGVTALRM se déclenche au temps virtuel demandé ;
- CLOCK_PROCESS_CPUTIME_ID progresse ;
- réserve « tick pendant un appel système » : sur une charge d'appels
  système, user ne doit pas dépasser ~20 % du temps CPU total ;
- réserve `get_irq_regs()` NULL : aucun panic ni oops au boot et pendant
  les tests (contrôle dmesg), le garde-fou du patch devant suffire ;
- aucune régression de performance hors enveloppe K0.

## Lots suivants
- Audit des performances UML/PRoot : LinuxEngine, superviseur, commandes
  concurrentes, E/S, démarrage d'OpenCode (« Restarting service… »).
- btop adapté aux terminaux mobiles, avec une implémentation Debian
  indépendante de PRoot.
- Intégration des configurations mobiles btop et Fastfetch dans les paquets
  système `.deb` existants.

## Contraintes

Noyau UML inchangé, PR #8 en draft, disque Debian et sessions utilisateur
préservés. Les tests sensibles se font sur des copies isolées.
