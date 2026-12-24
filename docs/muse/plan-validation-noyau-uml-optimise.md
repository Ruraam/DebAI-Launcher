# DebAI-Launcher — plan de validation du noyau UML optimisé

Ordre arrêté par Rom le 2026-12-20. Principe : une variable à la fois, mesures avant conclusions, noyau actuel conservé comme solution de secours, aucun root Android, aucun KVM. Chaque étape se termine par un verdict explicite Go / No-Go de Rom avant de passer à la suivante ; un échec à une étape ne bloque pas automatiquement les suivantes, mais il doit être documenté et son impact sur la suite évalué.

## Porte 0 — référence figée (préalable, ne change pas l'ordre)

- Validation matérielle de l'APK `a4db098` sur le S24+ selon `protocole-retest-arret-backend19.md` : cycles démarrage/arrêt, RAM 2↔4 Gio, persistance, crash → redémarrage sur PRoot → sessions OpenCode retrouvées → démarrage UML manuel.
- Noyau actuel figé comme secours : binaire, configuration exacte, SHA-256, provenance (source, toolchain, commande de build) archivés ; retour à ce noyau possible sans perte du disque Debian ni des sessions PRoot.
- Banc de mesures de référence sur ce noyau, dans des conditions consignées (RAM invitée, température/batterie approximatives, charge hôte) : démarrage à froid/chaud, 100 fork+exec, SHA-256 64 Mio, écriture/lecture 64 Mio avec fsync, démarrage OpenCode, CPU au repos. Médiane de plusieurs runs, pas un seul chiffre.
- Sans cette référence, aucune régression ultérieure ne sera attribuable : c'est elle qui rend les étapes 1 à 5 comparables.

## Étape 1 — CPU accounting : corriger les mesures et les timers

Objectif : que le temps invité dise la vérité. Tant que les timers mentent, toutes les mesures SMP et PREEMPT des étapes 3 et 4 sont suspectes ; c'est pour cela que cette étape est première.

À vérifier/corriger :
- Horloges invitées (`CLOCK_MONOTONIC`, `CLOCK_REALTIME`, `CLOCK_BOOTTIME`) comparées au temps mural hôte sur des durées courtes et longues, au repos et sous charge.
- Comptabilité CPU : `/proc/stat`, `times()`, `getrusage()`, temps user/system/idle/iowait, cohérence avec la charge réelle (boucle CPU étalonnée, sleep étalonné).
- Timers : précision et dérive de `nanosleep`/timers POSIX, fréquence de tick effective, comportement au repos (le noyau invité ne doit pas brûler de CPU hôte en idle).
- Effets de bord : ordonnancement Android sur l'Exynos 2400 (quel cœur, quelle fréquence) consigné quand il peut biaiser une mesure, au lieu d'être confondu avec un coût UML.

Critères de sortie : écarts horloge invité/hôte bornés et documentés ; comptabilité CPU cohérente avec les charges étalonnées ; CPU idle invité proche de zéro côté hôte ; banc de référence rejoué et comparable à la porte 0.

## Étape 2 — Compatibilité ULPM dans l'invité

Objectif : qu'ULPM puisse fonctionner dans Debian UML comme il le ferait sur un Linux ordinaire, sans root Android. Le root invité UML n'est pas le root Android ; chaque capacité activée dans le noyau invité élargit néanmoins sa surface, donc activation minimale et justifiée une par une.

À valider, dans cet ordre :
- Namespaces : user, mount, pid, net, uts, ipc — création et isolation effectives dans l'invité, limites et messages d'erreur propres en cas de refus.
- Bubblewrap rootless dans l'invité : sandbox d'une application de test, binds minimaux, D-Bus fail-closed cohérent avec les règles ULPM déjà validées.
- SquashFS : montage/lecture d'un LPK réel, zstd, performances de lecture, comportement en cas d'image corrompue (refus propre, pas de crash noyau).
- FUSE : `/dev/fuse` disponible et utilisable dans l'invité, montage/démontage propres, arrêt UML avec un montage FUSE actif.
- OverlayFS : upper/work sur l'ext4 invité, écritures, whiteouts, persistance après arrêt/redémarrage UML.
- Bout en bout : installation et lancement d'un LPK de test par ULPM dans l'invité, désinstallation propre, aucun résidu.

Critères de sortie : chaque capacité prouvée par un test réel dans l'invité ou déclarée non supportée avec la raison exacte ; aucun crash noyau ; arrêt/redémarrage UML propres avec montages actifs ; sessions PRoot et disque Debian intacts.

## Étape 3 — SMP : tester 1, 2 et 4 vCPU

Objectif : savoir si le multicœur invité apporte un gain réel sur le S24+, et à quel coût. Le multicœur UML ne doit pas être présumé être un simple réglage : faisabilité et stabilité d'abord, performances ensuite.

Protocole :
- Même noyau, même RAM invitée, seule la configuration vCPU change : 1 (référence), 2, 4.
- Stabilité : démarrages/arrêts répétés, charge parallèle soutenue, arrêt pendant une charge, crash → redémarrage sur PRoot toujours garanti.
- Mesures : banc de référence complet à chaque configuration, plus charges parallèles (compilation ou équivalent, fork+exec en parallèle, OpenCode), temps mural, CPU hôte consommé, température/batterie approximatives.
- Rendement marginal explicite : gain 1→2 et 2→4 rapporté au CPU hôte et à la chaleur, pas seulement au temps mural. Un gain faible payé cher en batterie est un No-Go légitime.

Critères de sortie : configuration vCPU recommandée et justifiée par les mesures, ou maintien à 1 vCPU documenté ; aucune instabilité nouvelle ; le choix reste configurable et réversible.

## Étape 4 — PREEMPT : mesurer réactivité et performances

Objectif : choisir le modèle de préemption sur mesures, pas sur réputation. À tester sur la configuration vCPU retenue à l'étape 3, une variable à la fois.

À mesurer pour chaque modèle candidat :
- Réactivité : latence d'ordonnancement sous charge (type cyclictest ou équivalent invité), latence fork+exec, réactivité du terminal et d'OpenCode pendant une charge CPU.
- Débit : banc de référence complet (SHA-256, E/S, fork+exec en série et en parallèle).
- Coûts : CPU au repos, CPU hôte sous charge, température/batterie approximatives, taille du noyau.
- Stabilité : cycles démarrage/arrêt, arrêt sous charge, crash → PRoot.

Critères de sortie : modèle retenu justifié par le compromis mesuré réactivité/débit/énergie pour l'usage DebAI (terminal, agents de code, applications du tiroir) ; un modèle plus réactif mais nettement plus coûteux en débit ou en batterie peut être refusé en connaissance de cause.

## Étape 5 — Noyau final

Objectif : réunir uniquement les modifications validées aux étapes 1 à 4, rien d'autre.

- Configuration finale versionnée comme fragment explicite par rapport au noyau de secours : chaque écart doit pointer vers l'étape qui l'a validé.
- Build reproductible documenté : source, toolchain, commande, SHA-256 du binaire, taille.
- Validation complète rejouée sur le noyau final assemblé (pas seulement sur les étapes isolées) : banc de référence, compatibilité ULPM bout en bout, cycles démarrage/arrêt, RAM 2↔4 Gio, persistance, crash → redémarrage sur PRoot, sessions OpenCode PRoot et environnement de test intacts.
- Le noyau actuel reste la solution de secours, sélectionnable et testé comme tel ; le retour arrière ne doit exiger ni réinstallation ni perte de données.
- Verdict final de Rom : adoption comme première configuration UML optimisée pour DebAI-Launcher et l'écosystème Ruraam, ou maintien du noyau actuel avec les raisons documentées.

## Règles permanentes

- Sans root Android, sans KVM, à toutes les étapes.
- Une variable à la fois ; toute mesure publiée avec ses conditions (noyau, vCPU, RAM, modèle PREEMPT, état thermique approximatif).
- Stabilité avant vitesse : un gain de performance qui dégrade démarrage, arrêt, persistance ou retour PRoot est un échec, pas un compromis.
- Les sessions OpenCode PRoot et l'environnement de test de Rom ne sont jamais le prix d'un essai noyau.
- Aucune fusion, publication ou changement de noyau par défaut sans validation explicite de Rom.

## Annexe 2026-12-20 — variantes K0 à K4 et état rapporté par SubQ

D'après la capture du rapport SubQ partagée par Rom le 2026-12-20 (à revérifier sur les artefacts, pas seulement sur le rapport) :

- SMP est déclaré côté sous-architecture (`=y` dans la configuration actuelle) ; quand SMP est actif, `NR_CPUS` va de 2 à 64, donc `NR_CPUS=4` est valide côté Kconfig — la stabilité réelle à 2 et 4 vCPU reste à prouver sur le S24+.
- Aucune option PREEMPT propre à UML : préemption générique du noyau, `PREEMPT_VOLUNTARY` actuellement, préemption complète à tester.
- `HZ=100` par défaut dans `arch/um/Kconfig`, conservé tel quel dans toutes les variantes.
- Patch de comptabilisation préparé par SubQ (`/root/work/b18/uml-cpu-accounting.patch`, correctif upstream adapté à `um_timer()`, par-CPU, sans `handle_irq_event()`), non appliqué au moment du rapport. Deux réserves explicites avant acceptation : `get_irq_regs()` peut être NULL, et un tick survenant pendant un appel système serait quand même crédité à l'utilisateur — à confronter au selftest POSIX timers, avec vérification de `is_user`.
- Source complète non locale au moment du rapport (arbre partiel et binaire de référence seulement) ; source à récupérer : `zalexdev/linux-um-arm64`, à la révision exacte du noyau actuellement utilisé par DebAI-Launcher.
- Rien n'avait été intégré à l'APK ni modifié dans le noyau actuel ; disque Debian et sessions PRoot intacts.

Accord donné par Rom à SubQ le 2026-12-20 : récupérer les sources complètes et compiler, en privilégiant GitHub Actions et la chaîne ARM64/Bionic existante plutôt qu'une compilation longue sur le S24+. Variantes, une variable à la fois, testées progressivement sur une copie isolée sans modifier le disque Debian original, `HZ=100` et sécurité Android inchangés, pas d'APK finale avant d'avoir identifié la meilleure configuration stable :

- **K0** : noyau actuel de référence (porte 0).
- **K1** : K0 + correction CPU accounting (étape 1), réserves `is_user`/`get_irq_regs()` vérifiées avant validation du correctif.
- **K2** : K1 + options nécessaires à ULPM (étape 2) : namespaces, cgroups, seccomp, fuse, squashfs, overlayfs, loop en `=y` après vérification des dépendances Kconfig ; chaque option justifiée, distinguer OverlayFS noyau et fuse-overlayfs, SquashFS noyau et squashfuse.
- **K3** : K2 + SMP, maximum 4 vCPU (étape 3 : tester 1, 2 et 4 vCPU).
- **K4** : K2 + PREEMPT complet (étape 4), en parallèle de K3 et non empilé dessus, pour garder une variable à la fois.
- **Noyau final** (étape 5) : combinaison des seuls éléments validés de K1 à K4, revalidée assemblée ; si K3 et K4 sont tous deux validés, leur combinaison est une variante à part entière à tester, pas une évidence.

Grille de vérification au retour de SubQ, pour chaque variante : révision source exacte et provenance (fork, écart vs upstream), diff de configuration complet par rapport à K0, SHA-256 et taille du binaire, lien du run GitHub Actions, résultats du selftest POSIX timers et des mesures d'horloge/comptabilité pour K1, tests matériels par capacité pour K2, mesures 1/2/4 vCPU avec rendement marginal pour K3, réactivité/débit/énergie pour K4, copie isolée utilisée, disque original et sessions PRoot intacts, limitations honnêtes. Aucune variante ne devient le noyau par défaut sans verdict Go de Rom.

### Point d'étape 2026-12-20 11:46 — préparation K0-K4 vérifiée sur GitHub

Commit `c1ee1b44` sur `feat/linux-runtime-experimental` (« Prepare the K0 to K4 UML kernel variants »), vérifié par Muse : `docs/BACKEND19.md`, `patches/uml/cpu-accounting.patch`, `scripts/uml-kernel-variant.sh`. Source épinglée `zalexdev/linux-um-arm64@32e5e10b81d8882bdaf77b71e4106a941840c750`. Base K0 : `HZ=100`, `PREEMPT_VOLUNTARY`, `UML_SUBARCH_SUPPORTS_SMP=y`, SMP désactivé (`NR_CPUS=1`). K2 : NAMESPACES, USER_NS, PID_NS, NET_NS, IPC_NS, UTS_NS, CGROUPS, SECCOMP, SECCOMP_FILTER, FUSE_FS, SQUASHFS + variantes, OVERLAY_FS, BLK_DEV_LOOP en `=y` ; `CGROUP_NS` inexistant dans ce noyau, ignoré. K3 : `SMP=y`, `NR_CPUS=4`, time-travel UML et suspension désactivés automatiquement (`depends on !SMP`) — compromis à consigner dans le verdict SMP. K4 : `PREEMPT=y`, HZ 100, options ULPM intactes. Le patch protège déjà le cas NULL (`if (regs) regs->regs.is_user = true;`) ; reste la réserve du tick pendant un appel système crédité à l'utilisateur, à trancher par le selftest POSIX timers et les mesures. Vérifications Kconfig hors ligne seulement, zéro compilation à ce stade ; rien intégré à l'APK, disque et sessions PRoot intacts selon SubQ.

Vigilances pour les builds CI : le script de variantes doit échouer bruyamment si une option demandée ne survit pas à `olddefconfig` (assertions sur le `.config` final par variante, diff complet vs K0 publié avec l'artefact), et l'application du patch doit être idempotente ou explicitement à usage unique sur arbre propre. Prochaine étape recommandée : build CI de K1 seul, artefact + SHA-256 + diff de config, puis test matériel CPU accounting sur copie isolée avant tout build K2.

### Point d'étape 2026-12-20 12:18 — premier build K1 réussi, provenance à compléter

D'après la capture partagée par Rom, commits vérifiés sur GitHub par Muse : `4bb36233` (workflow une variante à la fois avec provenance), `6fc80a3d`, `23c3a319` (protocole de validation matérielle K1), `5231f524` (correction de l'upload des fichiers de provenance). Premier build CI K1 réussi (run 50616630972) : artefact `kernel/linux` de 8 166 296 octets, SHA-256 `153616f500045fcb139de52ccded98cfe1758e264dae675ac863dd394d05fbcb6`, diff de configuration K0/K1 vide — configurations identiques, seul le patch distingue K1, exactement l'attendu. Défaut trouvé par SubQ : fichiers de provenance absents de l'artefact, les variables `$VARIANT` dans le `path:` du workflow n'étant pas expandues ; binaire sécurisé, correction poussée, second build K1 lancé (run 50617815790, commit `5231f524`) en attente de l'artefact complet avec provenance au moment de la capture.

Vigilance : comparer le SHA-256 du second binaire à celui du premier. S'ils diffèrent, l'expliquer (horodatages de build, chemins, non-reproductibilité) et ne tester matériellement que l'artefact dont la provenance complète est publiée ; ne jamais mélanger les deux binaires dans les rapports.
