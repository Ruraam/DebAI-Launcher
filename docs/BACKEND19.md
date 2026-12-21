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

## Validation matérielle K1 complémentaire

### Imputation par charge (K1, même copie isolée, CLK_TCK=100)

| Charge (2,5 s murale) | CPU_CLOCK | rusage user/sys | /proc/stat delta user/sys | VTIMER 300 ms |
|---|---|---|---|---|
| boucle utilisateur volatile | 2,490 | 2,490 / 0,000 | 2,500 / 0,000 | FIRED à 0,305 s (user 0,310) |
| `syscall(SYS_getpid)` | 2,510 | 2,510 / 0,000 | 2,520 / 0,000 | FIRED à 0,334 s (user 0,330) |
| lectures /dev/zero | 2,510 | 2,520 / 0,000 | 2,520 / 0,000 | FIRED à 0,312 s (user 0,310) |

Conclusion : K1 réconcilie exactement /proc/stat, getrusage et CLOCK_PROCESS_CPUTIME_ID
et le timer virtuel suit le temps CPU consommé, mais il **ne distingue pas** les
charges utilisateur et système : les trois charges sont créditées à user avec
sys=0. La réserve documentée (« un tick pendant un appel système est crédité à
l'utilisateur ») est donc **confirmée par la mesure**, et K1 n'est pas
définitivement validé au sens du critère du propriétaire. Le patch doit être
affiné (déterminer `is_user` depuis le contexte interrompu, pas seulement
l'existence d'un mm) avant K2.

### Réconciliation des anciens deltas

Les deltas précédents (12 182 puis 12 377 ticks) venaient de /proc/stat lu
autour de la boucle, où K0 créditait au système **tous** les ticks, y compris
l'activité du noyau UML et l'inactivité non arrêtée, alors que getrusage
donnait 0,49 s pour la boucle. Dans K1, le même type de relevé donne des
deltas égaux à getrusage (2,5 s), donc la comparaison est cohérente.

### Provenance du noyau K1 chargé

- Binaire : SHA-256 `756cfec0582c30a999ff9249e93f99992a6eddaa921a138aa6a7fa0067c39f4b`, 8 166 296 octets, vérifié sur l'appareil.
- Run : https://github.com/Ruraam/DebAI-Launcher/actions/runs/50617815790
- Patch cpu-accounting : SHA-256 `87afbb30c9dc83cbc13ddac1c4e1017649eac70412fc251dafa4b601e1c07648`.
- Diff de configuration K0/K1 : vide (0 octet).
- `uname -a` K0 : `Linux (none) 7.2.0-rc4-g32e5e10b81d8 #1 Sun Dec 20 03:22:24 UTC 2026 aarch64 GNU/Linux` (relevé du binaire installé).
- `uname -a` K1 : `Linux (none) 7.2.0-rc4-g32e5e10b81d8-dirty #1 Sun Dec 20 11:18:23 UTC 2026 aarch64 GNU/Linux`.
- `-dirty` : arbre source avec modification non commitée (le patch appliqué) au moment du build, suffixe ajouté par scripts/setlocalversion.
- Deux builds K1 de même taille mais d'empreinte différente : l'horodatage de compilation est intégré au noyau (`#1 Sun Dec 20 ...`), donc les bits diffèrent entre runs ; la provenance (source, patch, config, outils) est identique.

### Code de sortie 1 après l'arrêt

Le `1` venait de la dernière commande de ma chaîne shell (`ps -A | grep libuml`, qui sort en 1 quand aucun processus ne correspond, ce qui est l'état attendu après l'arrêt), pas d'un échec du guest : `UML_BACKEND_POWERDOWN_OK`, `EXIT=0` et ext4 valide sont dans le journal, et le processus pilote s'est terminé avec le code 0.

## K1bis - diagnostic de l'imputation (avant compilation)

### Chemins concernés dans le portage UML ARM64

- `arch/um/os-Linux/skas/process.c`, `userspace()` : boucle qui exécute
  l'invité et reçoit les pièges. Le chemin seccomp y pose
  `regs->is_user = 1` quand le piège vient du stub (appel système entré
  depuis l'utilisateur), puis le noyau traite l'appel. Rien ne remet
  `is_user` à 0 à la sortie, et ce drapeau décrit le point d'entrée, pas le
  contexte présent.
- `arch/um/kernel/time.c`, `um_timer()` : le tick appelle le handler du
  clock event. `update_process_times(user_mode(get_irq_regs()))` lit les
  `regs` du signal d'alarme, construits par
  `arch/um/os-Linux/signal.c` (`timer_alarm_handler()` ->
  `timer_real_alarm_handler()` -> `memset(&regs, 0, ...)` quand la
  mcontext manque) : `is_user` y vaut toujours 0.
- `arch/um/os-Linux/signal.c`, `sig_handler_common()` : initialise aussi
  `r.is_user = 0` pour tous les signaux.
- `arch/um/kernel/process.c` : `fork_handler()` et `new_thread_handler()`
  entrent dans `userspace()`, où l'invité exécute son code utilisateur.
- `arch/um/include/asm/processor-generic.h` : `struct thread_struct`
  contient `struct pt_regs regs` (donc `regs.regs.is_user`) mais aucun état
  « en appel système ».

### Mécanisme retenu pour K1bis

Le contexte interrompu ne peut pas être déduit du seul `mcontext` (adresse
PC du code hôte interrompu) de façon portable. Le mécanisme fiable est une
frontière explicite : un drapeau par tâche (`thread_struct.in_syscall`)
positionné juste avant le traitement de l'appel système et levé juste après,
dans `userspace()` ; `um_timer()` fixe alors
`is_user = current->mm != NULL && !current->thread.in_syscall`.
La tâche idle et les threads noyau ont `mm == NULL` : exclus. Si
`get_irq_regs()` est NULL, aucun `is_user` n'est modifié (aucun déréférencement).

Alternatives si le drapeau s'avère insuffisant : comptabilisation aux
frontières entrée/sortie d'appel système avec horodatage par tâche
(delta CPU entre entrée et sortie), au prix d'une mesure par appel.

### Décision

Arrêt au diagnostic : aucun patch approximatif n'est produit pour passer les
tests. La compilation K1bis et la validation des quatre charges attendent un
correctif dérivé de ce mécanisme.

## K1bis - état par tâche et résultats matériels

### Mécanisme

Nouveau champ `in_guest_user` dans `struct thread_struct`
(`arch/um/include/asm/processor-generic.h`), à 1 pendant que le stub exécute
le code utilisateur de l'invité et à 0 pendant le traitement d'un piège.
`set_in_guest_user()` (défini dans `arch/um/kernel/skas/process.c`, déclaré
dans `shared/skas/skas.h`, même motif que `current_mm_id()`) est appelé dans
`userspace()` autour des deux attentes du stub (seccomp et ptrace).
`um_timer()` lit `get_current()->thread.in_guest_user` pour `is_user`, avec
garde sur `get_irq_regs()`.

Cycle de vie : `copy_thread()` repart de `INIT_THREAD`, donc un enfant ne
peut pas hériter du drapeau ; la boucle `userspace()` est unique par tâche
et par CPU, sans réentrance ; un appel système bloquant dort avec le
drapeau à 0 et le retrouve à 0 après reprise ; les gestionnaires de signaux
invités s'exécutent dans le stub, drapeau à 1 ; idle et threads noyau ont
`mm == NULL` et ne passent jamais par le stub.

### Provenance

- Noyau K1bis : SHA-256 `b104905c5c711055d3427f8afea274a8eee81ed5a76775fbb0efa416865dc692`, 8 166 296 octets, vérifié sur l'appareil.
- Run : https://github.com/Ruraam/DebAI-Launcher/actions/runs/50632935308
- Patch K1bis : SHA-256 `56f5393b6628cd5aebb4b05641380181f27245fce028c0fe202841adf5d2fc40` ; patch K1 : `87afbb30…7648`.
- Configuration : `6ba1aed9e2a156fbdfbc2bccd40e4e2e22d28244b71da7065735002055eec478`, identique à K0/K1 (diff vide).
- `uname -a` : `Linux (none) 7.2.0-rc4-g32e5e10b81d8-dirty #1 Sun Dec 20 13:49:38 UTC 2026 aarch64 GNU/Linux`.
- Défaut relevé : le fichier de provenance du workflow cite le hash du patch K1 même pour K1bis ; à corriger dans le workflow.

### Résultats matériels (même copie isolée, 2048 Mio, CLK_TCK=100)

| Charge (2,5 s) | WALL | CPU_CLOCK | rusage user/sys | /proc/stat Δ user/sys | VTIMER 300 ms |
|---|---|---|---|---|---|
| boucle volatile | 2,500 | 2,480 | 2,440 / 0,040 | 2,460 / 0,040 | FIRED 0,304 s |
| `syscall(SYS_getpid)` | 2,505 | 2,470 | 2,270 / 0,200 | 2,300 / 0,200 | FIRED 0,328 s |
| lectures /dev/zero | 2,507 | 2,490 | 2,270 / 0,220 | 2,290 / 0,220 | FIRED 0,336 s |
| repos 60 s | - | - | - | idle 93,3 %, user 5,2 %, sys 1,6 % | superviseur 2,7 %, tâches 1,56 s |

### Verdict

K1bis progresse : le temps système n'est plus nul, idle est correctement
séparé, le timer virtuel se déclenche à environ 300 ms de CPU accumulé, les
compteurs par processus et globaux se réconcilient à quelques dizaines de
millisecondes, et l'arrêt reste propre (ext4 valide, EXIT=0, aucun panic).
Mais l'imputation des charges d'appels système reste dominée par user
(~90 %), loin de l'objectif de 20 % : le tick UML est un signal hôte, livré
quand les signaux sont débloqués, et le code noyau qui les bloque reporte
le tick dans le contexte utilisateur suivant. Cette limite est structurelle
pour un tick par signal.

K1bis n'est donc pas définitivement validé. Piste suivante (déjà proposée) :
comptabilisation aux frontières d'entrée/sortie des appels système avec
horodatage par tâche, qui ne dépend pas de l'échantillonnage par signal.

## K1bis - diagnostic complémentaire (vérité terrain)

### Série de blocs /dev/zero (K1bis, 2 s par taille, tampon préalloué et touché)

| Bloc | Appels | Volume | rusage user/sys | /proc/stat Δ user/sys | VTIMER 300 ms |
|---|---|---|---|---|---|
| 4 Kio | 11 190 | 43 Mo | 1,870 / 0,100 | 1,900 / 0,100 | 0,310 s (user 0,300) |
| 64 Kio | 10 198 | 637 Mo | 1,840 / 0,130 | 1,870 / 0,130 | 0,333 s (user 0,310) |
| 1 Mio | 6 288 | 6 288 Mo | 1,910 / 0,070 | 1,940 / 0,070 | 0,318 s (user 0,319) |
| 8 Mio | 2 184 | 17 472 Mo | 1,930 / 0,060 | 1 940 / 0,060 | 0,317 s (user 0,310) |

Le temps système ne croît pas avec le volume alors que le noyau copie des pages
entières : l'imputation reste portée par user. Côté Android, les processus UML
(libuml et ses enfants) ont consommé 1 715 ticks (17,15 s CPU hôte) sur une
fenêtre de 160 s incluant les quatre charges. Le CPU du stub côté Android ne
correspond donc pas au temps utilisateur du point de vue du noyau invité.

### Biais de livraison des ticks

Le tick UML est un signal hôte (SIGALRM). `arch/um/os-Linux/signal.c` :
`timer_alarm_handler()` ne traite le signal que si `signals_enabled`,
sinon il pose `signals_pending |= SIGALRM_MASK` ; le code noyau bloque les
signaux autour de ses sections critiques (`block_signals()`/`unblock_signals()`,
`block_signals_trace()`). Le tick accumulé pendant le travail noyau est donc
livré au prochain déblocage, souvent la reprise de l'attente du stub, où
`in_guest_user` vaut 1 : il est crédité à user. Hypothèse confirmée par
l'analyse des chemins et cohérente avec les mesures (sys plafonné ~5-8 %).

### Conséquences fonctionnelles des timers

`ITIMER_VIRTUAL` de 300 ms s'est déclenché dans tous les cas à 0,31-0,33 s de
CPU crédité user (jamais au temps mural seul). En revanche la sémantique du
temps utilisateur n'est pas garantie : la fraction mal imputée à user n'est
pas quantifiée et peut être nettement supérieure à la part observée en sys
(5-8 %), puisque tout le travail noyau livré tardivement est crédité user.
L'écart de déclenchement du timer n'est donc pas borné à quelques dizaines de
millisecondes. Aucun déclenchement prématuré au sens « avant 300 ms de temps
mural » n'a été observé dans les conditions testées, ce qui n'est pas une
garantie universelle.

### Repos 60 s

idle 93,3 %, user 5,2 %, sys 1,6 % ; superviseur 2,7 %, total des tâches
1,56 s. Les 5,2 % se répartissent entre le superviseur, bash et les outils de
mesure eux-mêmes (ps ~86 %, head ~42 % sur leurs courtes durées) ; le total
/proc/stat étant par système et le relevé par tâches instantané, la différence
restante (≈1,9 s) relève d'une résolution et d'un échantillonnage différents,
non d'une preuve de mauvaise imputation.

### Pertinence du seuil de 20 %

En UML, les appels système de l'invité sont exécutés par le noyau UML et
partiellement par le stub hôte : la frontière user/sys du noyau invité ne
recouvre pas la même réalité que sur un Linux natif. Le seuil de 20 % est
donc un objectif utile mais pas une vérité architecturale.

### Provenance

Le fichier de provenance du run 50632935308 cite le hash du patch K1
(`87afbb30…`) alors que K1bis a utilisé `56f5393b6628cd5aebb4b05641380181f27245fce028c0fe202841adf5d2fc40`.
Métadonnées historiques conservées telles quelles ; le workflow a été corrigé
pour les prochains builds (patch choisi selon la variante), et un push ordinaire
ne déclenche plus de build (condition `[kernel-build]` dans le message).

### Acté (clôture provisoire)

- Temps CPU total, idle et échelle /proc/stat : cohérents dans les conditions testées.
- Répartition user/sys : incorrecte sur les charges système.
- ITIMER_VIRTUAL : déclenchement observé, sémantique du temps utilisateur non garantie.
- Biais de livraison des ticks-signal : étayé par l'analyse du code et les mesures.
- Critère d'imputation système : non satisfait.
- K1ter : différé ; étudier plus tard le coût et la faisabilité d'une
  comptabilisation aux frontières.
- Les futures mesures K2/K3/K4 de performance utiliseront le temps CPU total et
  le temps mural, jamais la répartition user/sys comme preuve de performance.
- K0, K1 et K1bis sont conservés avec leurs artefacts, patches, configurations
  et résultats.

### Recommandation

- C (limitation documentée) est défendable : conséquence fonctionnelle bornée
  mais non quantifiée précisément (timers fonctionnels), statistiques
  imparfaites. Aucun écart chiffré n'a été démontré.
- B (K1ter, comptabilisation aux frontières) serait nécessaire pour une
  attribution exacte user/sys ; surcoût à mesurer.
- A (validation de K1bis) supposerait d'acter que le critère de 20 % ne
  s'applique pas à l'architecture UML.

Décision au propriétaire ; aucune suite n'a été lancée.

## K2 - compatibilité ULPM/LPK

Base K1bis (patch `56f5393b…fc40`), source `32e5e10b`, HZ=100,
PREEMPT_VOLUNTARY, SMP désactivé. Diff complet K1bis -> K2 publié dans
`docs/BACKEND19-K2-config.diff` : toutes les options demandées résolvent en
`=y` (namespaces, seccomp et filtre, cgroups, FUSE, SquashFS et ses
compresseurs, OverlayFS, loop). `CGROUP_NS` n'existe plus dans ce noyau.
Les seules différences entre la config calculée localement et celle du run
sont des métadonnées d'outils (clang 19 local contre 18 en CI).

Provenance : noyau `e6fc971b81ae33150c4cf56c3918e37c0de52d33dfbf70e23bfec561c43f25d9`,
8 496 064 octets, config `784aa0d4…ccf2e`, run 50638508046. Le champ
« patch » de la provenance citait encore le patch K1 pour K2 ; corrigé ensuite
(`f2ea11d0`), métadonnées historiques conservées.

Après diagnostic, les contrôleurs cgroups `memory`, `pids` et `cpuset`
manquaient (options non auto-sélectionnées). Rebuild K2 ciblé, base K1bis
inchangée, seules options ajoutées : `MEMCG`, `CGROUP_PIDS`, `CPUSETS` :
noyau `a86117a02cf3a4b0075bb64ebb1d51fe8fd6650a80887e080e24eca2514921ca`,
8 561 600 octets, config
`3f427187990c31f8babfa096dccf9abbf67e5822176adace9481f8f4ff6abe51`, run
50645294221 (commit `5a9ab9d5`). Le noyau K2 est chargé par le harnais privé
depuis `cache/b18test/k1-native` ; il n'est pas installé à la place du noyau de
l'APK.

Qualification matérielle (copie isolée, 2048 Mio) :

| Test | Statut |
|---|---|
| unshare U/m/p/n/i/u en root | PASS |
| unshare U, U-m, U-p, U-n, U-i, U-u non privilégié | PASS |
| bubblewrap rootless (--unshare-all), uid 1000 | PASS |
| Identité bubblewrap : `id`, `uid_map`, `gid_map` avant/après | PASS : 1000 avant ; 1000 dedans, mapping identité `1000 1000 1` lu depuis le namespace initial, `CapEff` vide. `unshare -r` donne `0 1000 1` (root interne) par comparaison. La ligne `1000 0 1` n'apparaît qu'avec `--dev` : vue d'un userns de montage interne à bwrap, pas un privilège sur l'hôte |
| Isolation pid/net de bubblewrap | PASS : 5 processus visibles, seules interfaces `lo` et `sit0`, aucune route externe, code de sortie 0 |
| seccomp avec un filtre valide | PASS |
| cgroups | cpu, io, memory, pids disponibles ; `memory` et `pids` activables dans `subtree_control` ; `cpuset` impossible : `CPUSETS` dépend de `SMP`, désactivé par politique K2 |
| SquashFS + loop : montage, lecture, lecture seule, démontage, aucun loop résiduel | PASS |
| OverlayFS root (lower intacte, upper modifiée) | PASS |
| OverlayFS natif rootless (`unshare -r -m`) : montage, copy-up, lower intacte, démontage | PASS |
| /dev/fuse | PASS après chmod 666 (il est en 600 root par défaut) |
| squashfuse non privilégié : montage, lecture, lecture seule, démontage | PASS |
| fuse-overlayfs non privilégié : lecture lower, écriture upper, copy-up, lower intacte, démontage | PASS |
| ULPM v6.0.0 (LPK format 5) | Cycle complet PASS en UID 1000 : clé Ed25519 dédiée, `pack` (LPK signé, trailer de 104 octets), `inspect` (manifeste lu, signature valide et approuvée), `install`, `run`, `list`, `remove` |
| Exécution ULPM | PASS avec `--no-gui --no-audio` : bwrap effectif (uid 1000, namespaces PID et mount distincts, 2 processus visibles), LPK monté par squashfuse en FUSE (`/app`, `user_id=1000`), code de retour de l'application (7) propagé |
| Test négatif de signature | PASS : un octet altéré dans le payload fait refuser le paquet par `inspect` et `install` |
| Limites ULPM | `run` par défaut échoue sur les sockets de root (`/run/user/0/pulse`, `/run/user/0/wayland-0`) : ULPM suppose l'uid 0 ; contourné par `--no-gui --no-audio`. Sans `/dev/fuse` accessible, ULPM se rabat sur une extraction unsquashfs (message explicite). Des processus `squashfuse`/`bwrap` restent zombies (`defunct`, parent PID 1) après le run |

Correction intégrée : `init.sh` met `/dev/fuse` en 666 (validé par le test).
ULPM n'utilise pas les contrôleurs cgroups (`sandbox.sh` n'emploie que
`--unshare-cgroup-try`), donc l'absence de `cpuset` n'est pas un blocage.
Arrêt propre, ext4 valide, `EXIT=0`, aucun montage ni loop résiduel.

## K3 - SMP (qualification)

Base K2 reconstruit (`a86117a0…`, config `3f427187…`, run 50645294221), même
patch K1bis (`56f5393b…fc40`), même source `32e5e10b`, même disque de test.
Seules options ajoutées : `SMP`, `NR_CPUS=4`, `CPUSETS`. Diff complet K2 -> K3
publié dans `docs/BACKEND19-K3-config.diff` (46 entrées, toutes conséquences
automatiques de Kconfig) : `TREE_RCU`/`TREE_SRCU` remplacent
`TINY_RCU`/`TINY_SRCU`, `QUEUED_SPINLOCKS`, `QUEUED_RWLOCKS`, spin-on-owner,
`CONTEXT_TRACKING`, `CPU_ISOLATION`, `UNION_FIND`, `RPS`/`XPS`/`RFS_ACCEL`/
`NET_FLOW_LIMIT`, `CPUSETS` ; retrait de `SUSPEND`, `SUSPEND_FREEZER`,
`PM_SLEEP` et `ARCH_SUSPEND_POSSIBLE` (la suspension UML est impossible sous
SMP), de `FORCE_NR_CPUS`, `FW_CACHE` et `NEED_PER_CPU_KM`. `UML_TIME_TRAVEL_SUPPORT`
dépend de `!SMP` : déjà désactivé sous K2, il ne peut pas être activé sous K3.
HZ=100 et PREEMPT_VOLUNTARY inchangés.

Provenance : noyau `63a154068fb11a29bbea075607f76191a0372485bb6b55bb7f7f9faad7f8a0c9`,
9 169 320 octets, config `6cb0aed89b78af279abef1319d5accac525c68b74d5daaa6e0dbedf7be881ddb`,
run 50672677900 (commit `6382f826`). Le nombre de vCPU se choisit à l'exécution
avec le paramètre UML `ncpus=` (transmis par le harnais privé via `UML_NCPUS`) :
un seul noyau sert pour K3-1, K3-2 et K3-4.


Résultats matériels (copie isolée, 2048 Mio, un seul noyau K3, `ncpus=` à
l'exécution). `seccomp=on` est indispensable : en mode ptrace, UML plafonne à
1 vCPU (« SMP is not supported with ptrace userspace »), et `seccomp=` est
désactivé par défaut. Le harnais privé transmet `ncpus=` et `seccomp=`
(`UML_NCPUS`, `UML_SECCOMP`) sans modification de l'APK.

| vCPU demandés | nproc | /proc/cpuinfo | /proc/stat | dmesg |
|---|---|---|---|---|
| 1 | 1 | 1 | cpu0 | Brought up 1 node, 1 CPU |
| 2 | 2 | 2 | cpu0-1 | Brought up 1 node, 2 CPUs |
| 4 | 4 | 4 | cpu0-3 | Brought up 1 node, 4 CPUs |

Stabilité : trois cycles complets de démarrage et d'arrêt par configuration, tous
terminés par `UML_BACKEND_POWERDOWN_OK`, `EXIT=0`, ext4 valide sans récupération,
aucun processus UML ni montage résiduel. Démarrage mesuré ~8 s, arrêt < 1 s.
Aucun panic ni oops. Les incidents rencontrés en marge (coupures adb, redémarrages
du serveur, un `ConcurrentModificationException` du harnais, un disque sale après
session tuée puis réparé en laissant ext4 rejouer son journal) sont des
défaillances harnais/adb, pas du noyau SMP.

Charges (60 s, 4 workers CPU) : K2 ~51-54 k itérations par worker, K3-2 ~48-49 k,
K3-4 ~52-55 k ; 300 fork+exec sans échec dans chaque cas ; flux mémoire parallèles
et charge mixte CPU/E-S terminés. Les compteurs d'itérations ne montrent pas de
gain net : la boucle bash est dominée par le surcoût de scheduling UML, pas par
le CPU brut.

Bancs (médianes des rounds chauds, plage entre parenthèses, en secondes) :

| Test | K2 (UP) | K3-1 | K3-2 | K3-4 |
|---|---|---|---|---|
| sha256 64 Mio | 0,233 (0,231-0,235) | 0,325 (0,303-0,347) | 0,239 (0,206-0,285) | 0,238 (0,212-0,285) |
| 100 fork+exec | 0,667 (0,662-0,672) | 1,092 (0,976-1,208) | 0,978 (0,805-1,134) | 0,861 (0,722-1,000) |
| écriture 64 Mio + fsync | 0,184 (0,176-0,193) | 0,375 (0,327-0,423) | 0,306 (0,225-0,341) | 0,224 (0,189-0,285) |
| lecture 64 Mio | 0,042 (0,041-0,043) | 0,080 (0,068-0,092) | 0,060 (0,042-0,093) | 0,052 (0,048-0,064) |
| 4 x sha256 16 Mio en parallèle | 0,366 (0,361-0,372) | 0,488 (0,482-0,495) | 0,308 (0,247-0,379) | 0,234 (0,128-0,366) |

Lecture : le noyau SMP à 1 vCPU est plus lent que K2 partout (+33 % à +104 %),
c'est le surcoût propre à SMP. Avec 2 vCPU le mono-thread revient au niveau K2
mais fork+exec reste +47 % ; avec 4 vCPU fork+exec reste +29 %. Le gain sur la
charge parallèle est de 1,58x (2 vCPU) et 2,08x (4 vCPU) par rapport à K3-1, et
de 16 % et 36 % par rapport à K2. La variance du banc parallèle à 4 vCPU est
élevée. Les mesures ont été faites dans l'ordre K3-1 (ptrace, écarté), K3-2,
K3-4, K3-1 (seccomp), K2 : l'alternance n'était donc que partielle, et seul le
dernier K3-1 est comparable (mode userspace identique).

Repos (60 s, mêmes conditions) :

| Config | CPU invité occupé | Ticks CPU Android des processus UML | RSS |
|---|---|---|---|
| K2 | 110/6278 = 1,75 % | 0 | 648 Ko + 61,5 Mo |
| K3-1 | 87/6274 = 1,4 % | 0 | 612 Ko + 147 Mo |
| K3-2 | 92/6289 = 1,5 % | 0 | 684 Ko + 61,8 Mo |
| K3-4 | 80/6288 = 1,3 % | non mesuré (serveur redémarré) | - |

La température n'est pas lisible depuis adb shell, et le load average de l'hôte
était de 17 à 19 pendant les mesures (autres apps et sessions PRoot), ce qui
limite leur portée. Un pourcentage d'idle élevé n'est pas une preuve d'économie
de batterie.

ULPM/LPK : PASS sur K3-1, K3-2 et K3-4 (installation en UID 1000, exécution
`--no-gui --no-audio` avec montage squashfuse et bubblewrap, code de sortie 7,
désinstallation). Anomalies identiques à celles déjà connues sous K2.

CPUSETS : `CONFIG_CPUSETS=y` (assertion CI) et `SMP=y`, mais le contrôleur est
absent de `cgroup.controllers` de la hiérarchie unifiée, `+cpuset` renvoie
EINVAL, `/proc/cgroups` ne liste que des contrôleurs v1 (le noyau le dit
lui-même) et dmesg ne montre aucune erreur d'initialisation. Cause non
déterminée dans le périmètre K3 ; sans impact, ULPM n'utilisant que
`--unshare-cgroup-try`. `memory` et `pids` sont disponibles (activation vérifiée
sous K2 ; sous K3, l'écriture combinée avec `cpuset` échoue en EINVAL à cause de
ce seul contrôleur).

Verdicts séparés :
- K3-1 : stable, fonctionnalités K2 conservées, mais plus lent que K2 sur tous
  les postes - No-Go en performance, et référence du surcoût SMP.
- K3-2 : stable, ULPM OK, mono-thread au niveau K2, fork+exec +47 %, gain
  parallèle de 1,58x vs K3-1 et 16 % vs K2 - candidat.
- K3-4 : stable, ULPM OK, gain parallèle de 2,08x vs K3-1 (36 % vs K2),
  fork+exec +29 %, variance élevée - candidat.
Aucune sélection définitive sans arbitrage du propriétaire ; K2 reste la
solution de secours.


## K4 - PREEMPT (qualification)

Base K3 (`63a15406…f8a0c9`, config `6cb0aed8…81ddb`, run 50672677900), même
patch K1bis (`56f5393b…fc40`), même source `32e5e10b`, SMP et NR_CPUS=4
conservés. Seul écart : `PREEMPT` complet remplace `PREEMPT_VOLUNTARY`. Diff
complet K3 -> K4 publié dans `docs/BACKEND19-K4-config.diff` (13 entrées) :
`PREEMPT_BUILD`, `PREEMPT`, `PREEMPT_COUNT`, `PREEMPTION`, `PREEMPT_RCU`
ajoutés, `PREEMPT_VOLUNTARY` retirés, `UNINLINE_SPIN_UNLOCK` remplace les
`INLINE_*_UNLOCK`. HZ reste 100.

Provenance : noyau `9db92703b634e2d90804c3ef42917ea186ed23615fd0744d199e5e91a59a0176`,
9 234 856 octets, config `65c8ad7e2c7fc90bd55310f3b239ead70dfd2d6bd6d6eec0d6d9b923fc850292`,
run 50696293432 (commit `e15ef08d`). Chargé par le harnais privé, `seccomp=on`,
`ncpus=4`. Le script de variante K4 empile désormais sur K3 (SMP inclus).

Arbitrage du propriétaire après le rapport K3 : K3-2 écarté (fork+exec +47 %
contre K2 pour +16 % de gain parallèle), K3-4 retenu comme base de K4.

Résultats matériels (copie isolée, 2048 Mio, mêmes tâches K3-4 / K4-4,
alternance partielle A-B) :

| Latence sous charge (dépassement d'un sleep de 10 ms) | K3-4 | K4-4 A | K4-4 B |
|---|---|---|---|
| médiane au repos (µs) | 1383 | 1159 | 1354 |
| médiane sous charge (µs) | 1137 | 1109 | 1087 |
| p95 / p99 / pire sous charge (µs) | 3379 / 20757 / 36334 | 3159 / 18582 / 34480 | 2538 / 15402 / 26939 |
| 100 x /bin/true sous charge (ms) | 5676 | 8881 | 7944 |
| 10 x date sous charge (ms) | 1056 | 1797 | 1651 |

| Banc (médianes des rounds chauds, s) | K3-4 | K4-4 A | K4-4 B |
|---|---|---|---|
| sha256 64 Mio | 0,317 | 0,449 | 0,373 |
| 100 fork+exec | 1,105 | 2,143 | 1,581 |
| écriture 64 Mio + fsync | 0,332 | 0,710 | 0,704 |
| lecture 64 Mio | 0,069 | 0,087 | 0,090 |
| 4 x sha256 parallèle | 0,143 | 0,214 | 0,200 |

Stabilité : trois cycles complets de démarrage et d'arrêt propres (ext4 valide,
`UML_BACKEND_POWERDOWN_OK`, `EXIT=0`, aucun résidu), `nproc=4` vérifié. Repos
60 s : 94/24304 ticks occupés (0,39 %), 0 tick CPU Android des processus UML,
RSS 624 Ko + 315 Mo. Température non lisible. ULPM/LPK : `run-exit=7`, PASS.

Verdict K4 : PREEMPT est **écarté** selon les critères figés avant mesure.
Aucun gain net de latence interactive (médiane inchangée ~1,1 ms ; queues
légèrement meilleures, p99 15-19 ms contre 21 ms) mais réponse aux commandes
courtes sous charge systématiquement plus mauvaise (+40 à +70 %) et fork+exec
dégradé de +43 à +94 % contre K3-4 re-mesuré, bien au-delà des 10 % tolérés
(écriture 64 Mio : +112 %). Le noyau final part de K3-4 en PREEMPT_VOLUNTARY.
Rappel des limites : variance élevée, charge hôte 17-19, alternance partielle,
un seul échantillon K3-4 valide en alternance.


## Étape 5 - noyau final et intégration

Décision du propriétaire : K3 retenu comme noyau de référence (SMP jusqu'à
4 vCPU, mode SECCOMP, PREEMPT_VOLUNTARY, HZ=100), K4 archivé, K2 conservé
comme secours, K1ter différé. L'artefact K3 déjà qualifié
(`63a15406…f8a0c9`, 9 169 320 octets, config `6cb0aed8…81ddb`, run
50672677900) est réutilisé sans rebuild.

Comptage CPU sous SECCOMP (`ncpus=4`, le diagnostic K1bis ayant été fait
sous ptrace) :

| Charge | Résultat |
|---|---|
| boucle utilisateur 5 s | user=450 ticks, sys=2 |
| getpid x2M | user=31,58 s, sys=0,13 s (99,6 % user) |
| lecture /dev/zero 64 Mio (dd) | non attribuée au shell parent (limite de la sonde) |
| ITIMER_VIRTUAL 100 ms | déclenché, 110 ms de temps virtuel observé |
| repos | voir tableau ci-dessous |

Le défaut d'attribution user/sys persiste donc en mode SECCOMP : ce n'est
pas un artefact de ptrace. Le temps CPU total reste fiable, la répartition
non ; aucune attribution exacte n'est revendiquée. K1ter n'est pas engagé.

Repos 60 s (agrégat invité, ticks Android des processus UML) :

| Config | Occupé invité | Ticks CPU Android | RSS |
|---|---|---|---|
| K2 | 110/6278 = 1,75 % | 0 | ~62 Mo |
| K3-1 | 87/6274 = 1,4 % | 0 | 612 Ko + 147 Mo |
| K3-2 | non mesuré (échantillons invalidés) | 0 (échantillon 1 vCPU) | 61,8 Mo |
| K3-4 | 55/24302 = 0,23 % | 0 | 624 Ko + 315 Mo |

Température non lisible depuis adb shell. Un idle élevé n'est pas une preuve
d'économie de batterie.

Intégration (commit `aa18b600`) : dans l'écran Debian UML existant, choix de
1/2/4 vCPU et du mode SECCOMP/ptrace, persistés avec les préférences `uml`,
transmis explicitement au noyau (`ncpus=`, `seccomp=on`), appliqués au
prochain démarrage seulement, avec affichage configuré/actif et
avertissement quand ptrace ramène à 1 vCPU. Le harnais de démarrage logue les
valeurs effectives (`nproc`, RAM, mode) lues dans l'invité.

Archive autonome BKernel-UML : `/root/work/bkernel-uml/` (README, noyaux
K2/K3/K4 avec SHA-256 et provenance, patchs, configs et diffs, workflow de
build, scripts de qualification, résultats bruts, limitations).

APK de qualification (workflow « UML probe APK », run 50715133939, commit
`c9c36362`, CI verte) : `app-foss-debug.apk`, 65 867 637 octets, SHA-256
`50d989c4953445dc3a6c90b0e89823470d9f0b6d135c589a40b559e6d3c50df0`,
téléchargé dans `/root/work/b18/apk/probe-k3.apk`. Même applicationId
(`dev.debailauncher`), signé avec le keystore debug persistant (mise à jour
par-dessus sans désinstallation). Son `libuml.so` est un rebuild de la
configuration K3 (même taille, 9 169 320 octets, SHA-256 `1f9743fc…`), pas
l'artefact qualifié `63a15406…` : la reproductibilité se juge sur la
provenance et la config, pas sur les bits (horodatage intégré). Retour arrière :
réinstaller l'APK précédent (`124ae279…`) ou la version de l'utilisateur.

Non fait à ce stade : ligne UML dans Fastfetch, tests ULPM depuis l'APK de
qualification (ils exigent de l'installer sur l'appareil, donc accord
explicite), validation matérielle de l'APK.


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
