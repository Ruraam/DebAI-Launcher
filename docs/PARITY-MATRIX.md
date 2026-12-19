# Matrice de parité PRoot/UML — intégration dans l’architecture OmaLauncher

État du 18 décembre 2026, branche `feat/linux-runtime-experimental`.
Exigence directrice : **même launcher, mêmes interfaces, même expérience
utilisateur ; seul le moteur Linux change.** Aucune application Linux
parallèle, aucune seconde UI, aucun nouveau compositeur, aucun agent IA
réécrit. La sonde UML reste un outil de diagnostic, pas un produit.

## Backend18 en cours

Mesures et protocole dans [Backend18](BACKEND18.md). Les essais utilisent
une image synthétique privée et le banc Android du S24+.

| Fonction | Résultat UML | Vérification restante |
|---|---|---|
| RAM | cinq démarrages, arrêts propres, mesures invité et PSS | sélection, alerte et persistance dans l’APK |
| mise et shims | versions persistantes de Node, npm, Git et Kilo | installation via le menu |
| Kilo 7.9.0 | écran de connexion dans le PTY du Runtime à 2 Gio | Ghostty, sortie par Ctrl+C, compte et requête |
| Codex 0.178.0 | shim persistant et écran de connexion dans le PTY | Ghostty, authentification et requête |
| OpenCode 2.6.1 | installé, version et sortie PTY après redémarrage | interaction Ghostty, authentification et requête |
| Navigateur | lo, TCP, socket Unix et réception HTTPS au banc et callback synthétique validé | navigateur Android et fournisseur réel |
| Debup | 105 entrées, cache Kotlin et invalidation externe mesurés | rendu Compose, invalidation après transactions et bloc système |
| Stockage | empreintes stables pendant les cycles RAM | mise à niveau APK sur environnement isolé |
| PRoot | choix par défaut conservé | non-régression complète après mise à jour |

## Backend17 — historique

Référence installée [Backend16, 37d70e9b](BACKEND16.md). Les constats
matériels sont limités aux actions observées. « Partiel » désigne un
chemin incomplet ou dont la validation de bout en bout manque. « Absent »
signifie que l’intégration Android vers UML reste à fournir, même si
Debian dispose du logiciel correspondant.

| Domaine | Points de dépendance et état UML |
|---|---|
| Ghostty, shell interactif | **Validé sur Backend16**. Deux terminaux, même boot_id et terminal en mode avion. TerminalWindows partage le client UML, BackendTerminalSession remplace le PTY hôte pour le shell. TerminalFont et les commandes spécialisées dépendent encore des fichiers et scripts PRoot. |
| Debian et conservation | **Validé sur Backend16**. Noyau 7.2.0-rc4 ARM64, 2 Gio et témoin Backend15_OK. La croissance transactionnelle relève des essais antérieurs et reste dans UmlGrowth. |
| Runtime et installation | **Partiel**. Runtime, LinuxScreen et UmlRuntime exposent sélection, démarrage, arrêt et état. Bootstrap, Provisioner, LinuxService, ProcShim et LinuxDns préparent encore PRoot. Installation UML via UmlDisk. |
| Commandes | **Partiel**. LinuxCommands et ShellResult pour les requêtes migrées. LinuxEngine.process, GuestShell, ShellPool, guestFile et les consommateurs de ProcessBuilder restent liés aux processus ou fichiers Android. |
| APT et Debup | **Partiel**. dbp doctor 8/8 dans chaque terminal Backend16. Backend17 raccorde Apt, DebupJson, PackagesScreen et DebupCenterScreen. Contrôler les plans, les installations, les erreurs, les filtres et les mises à jour dans l’APK installée. [Backend17-fix](BACKEND17-FIX.md) sépare les bilans et les caches SystemUpdates. La maintenance globale mise reste propre à PRoot. Centre, contrôles et application de 21 mises à jour APT validés sur copies S24+. Application d’une mise à jour GitHub Debup non testée. |
| Agents et mise | **Partiel**. [Backend18](BACKEND18.md) raccorde AgentStore, mise, le menu et Ghostty au runtime sélectionné. Authentification, TUI et requêtes à valider séparément par agent. Voix et édition OWL dépendent encore de PRoot. |
| Raccourcis et widgets | **Partiel**. Un raccourci de shell ordinaire peut rejoindre UML. Commandes spécialisées, scripts OWL, WidgetEngine, WidgetServices, dépendances et flux restent liés à PRoot. Installation automatique de dépendances bloquée en sélection UML. |
| Applications et thèmes | **Absent**. LinuxAppCatalog, CliApps, LinuxApps, DefaultApps, LauncherFont, GuestThemeConfig, ThemeStore, icônes et lanceurs lisent les fichiers PRoot. La suppression depuis le tiroir est bloquée en mode UML. |
| Fichiers et stockage partagé | **Absent**. GuestFs, FilesScreen, EditorScreen, PhoneFolders, PhoneBridge, OpenBridge et ShareInActivity traduisent des chemins via le rootfs et les montages PRoot. L’ext4 n’est pas un dossier Android. |
| Presse-papiers | **Partiel**. Les interactions de NativeTerminalView sont côté Android. Clipboard, Input et le transfert de sélection Wayland nécessitent le pont graphique invité. |
| Time Machine | **Absent**. WidgetEngine installe assets/timemachine, appelé par 98-timemachine.owl. Dépôt Git sous HOME et configuration .config/omalauncher de PRoot. Aucune sauvegarde de l’ext4 par ce mécanisme. |
| Compositeur et Wayland | **Absent**. WaylandServer, wlbridge.c, WindowRenderer et le transfert de descripteurs utilisent le socket hôte et les montages PRoot. Conserver le compositeur. |
| Audio | **Absent**. AudioBridge et PulseAudio utilisent une FIFO partagée et des processus PRoot. |
| Accélération | **Absent**. Gpu et GpuDrivers installent des pilotes dans le rootfs et configurent ICD et environnement Mesa dans Proot.command. |
| Services et synchronisation | **Partiel**. Le superviseur UML gère commandes et PTY. SessionBus, ComputerLink, DeviceSync, SSH, services de fichiers et processus durables dépendent encore de l’environnement PRoot. |
| Distribution | **Partiel**. L’APK expérimentale embarque le noyau et les outils natifs. fetch-proot.sh, libproot, le chargeur, les vérifications de licence et les workflows restent nécessaires. |

Voir [les essais Backend17](BACKEND17.md). La parité exige aussi le
fonctionnement hors ligne, l’isolation des profils, la récupération après
interruption et la validation de la migration des données.

## Historique Backend13 à Backend16

Les [essais Backend13 et Backend14](BACKEND14.md) précisent les mesures,
les limites de validation et la récupération du stockage. PRoot reste
le choix stable par défaut.

| Domaine | Historique Backend13 | Backend14 | Parité restante |
|---|---|---|---|
| Runtime | Deux PTY dans Ghostty sur le S24+ | UmlRuntime partagé, arrêt contrôlé, trois cycles sur copie | [Backend16](BACKEND16.md) sur copie, parcours Ghostty et reprise Android à confirmer |
| Stockage | Disque 1 Gio | 1 → 2 Gio validé par l’utilisateur, 4 Gio sur copie | Métadonnées et prérequis traités par [Backend15](BACKEND15.md), restauration guidée à compléter |
| Terminal | Bash et substitution de processus | Ctrl+C, Ctrl+U, top, taille, fermeture et réouverture au niveau PTY | Ghostty validé après redémarrage, couverture des raccourcis à compléter |
| Réseau | APT, IPv4, HTTPS et Debup 8/8 | Essais hors ligne et en ligne sur copie agrandie | IPv6 et tests sans VPN |
| Agents, mise et fichiers | PRoot | Audit des chemins, aucun transfert | Exécution commune, profils, sauvegardes et accès invité |

Inventaire reproductible :
`git grep -nE '\b[Pp]root\b|libproot|PROOT_|proot' -- app/src/main/kotlin app/build.gradle.kts scripts .github`
(compter les appels, pas les commentaires). Fichiers les plus couplés au
type concret `Proot` au jour de l’audit : `Bootstrap.kt` (21),
`Runtime.kt` (18), `Gpu.kt` (13), `PhoneBridge.kt` (11),
`ComputerLink.kt` (10), `WidgetEngine.kt` (9), `Agents.kt` (9).
Déjà mutualisés sur `LinuxEngine` (Codex, commits antérieurs) :
`Shell.kt` (`run`/`runJob`/`trackedJob`), `GuestShell.kt`, `Apt.kt`,
`SystemUpdates.kt`, `SessionBus.kt`, `TerminalSession.kt`,
`Runtime.engine` (préparation/arrêt). Statuts ci-dessous :
**PRoot** = uniquement PRoot aujourd’hui · **Mutualisé** = passe par
`LinuxEngine` · **Sonde** = validé dans la sonde UML seulement ·
**Conception** = documenté, non commencé.

| Fonctionnalité | Implémentation actuelle | Dépendance PRoot directe | Réutilisable tel quel | Adaptation UML requise | Limites | Tests de non-régression | Critère matériel | État |
|---|---|---|---|---|---|---|---|---|
| Cycle de vie Linux | `Runtime.kt`, `Proot.prepare/stop/killAll` | `proot.stopped`, `procShim`, `prepare()` (binds, faux /proc, /sys) | `engine.prepare/stop/killAll` déjà appelés par Runtime | `prepare` = instances/placeholder guest ; `stop` = arrêt superviseur propre + sync | Distinguer disque présent / guest joignable / setup terminé | Suite JVM + smoke PRoot terminal/drawer | Démarrage auto à la 1ʳᵉ demande, arrêt sans orphelins | Mutualisé (interface), impl. sonde |
| Installation 1ʳᵉ utilisation | `Bootstrap.kt`, `StepJournal`, `Provisioner`, `ManagedFiles` | Étapes tar, écritures `/etc`, journal `rootfs-steps-debian.json`, suppressions directes du rootfs | `RootfsTransfer` (reprise, SHA-256), `UmlDisk.ensureInstalled` (manifeste ECDSA, publication atomique) | Branche ext4 dans le même parcours ; `Download`/`Extract` = étapes existantes ; aucun re-téléchargement si disque présent | Deux formats issus de la même recette (`build-debian-rootfs.sh`) pendant la transition | `UmlDiskTest` (publication atomique, reprise, offline) | Installation propre depuis zéro avec le même parcours UX | Sonde validée ; Bootstrap PRoot |
| Commandes one-shot | `Shell.kt`, `GuestShell.kt`, `ShellPool` | `process()` rend un `ProcessBuilder` par commande — incompatible avec un guest durable | Sémantique `run`/`runJob`/`trackedJob`, `OutputTail`, codes de sortie | Sessions superviseur identifiées (voir backend v0) derrière la même sémantique ; l’interface `process()` devra évoluer sans casser les appelants | Une commande perdue après envoi ne se rejoue pas (effets de bord) | `UmlBackendTest` + suite | Plusieurs commandes simultanées dans un même guest | Backend v0 sonde |
| Terminal | TerminalSession, PtyNative, Ghostty | PTY hôte par défaut | InteractiveSession, TerminalWindows, NativeTerminalView | BackendTerminalSession et ptmx invité, TIOCSWINSZ | Shell interactif seul, opt-in | JVM et scripts/test-uml-supervisor.py | Ghostty Backend15 validé sur S24+, tests PTY Backend16 sur copie | Expérimental |
| Centre Debup / APT | `Apt.kt`, `DebupJson.kt`, `SystemUpdates.kt`, écrans existants | Aucune pour les jobs (`engine.trackedJob`) ; `readGuestText` dpkg | Tout le Centre, formats JSON Debup 5.0, transactions/annulation | Aucune adaptation UI ; exécution via backend | Cache par installation à isoler pendant la transition | Séries Debup CI + sonde (`UML_DEBUP_*`) | Recherche APT/GitHub, install/retrait/update réels dans UML, persistance | Mutualisé ; ops réelles sonde validées |
| Agents IA | `Agents.kt`, `AgentStore`, `VoiceSession`, `AgentLink` (ACP), `WidgetPrompts` | Type `Proot` concret : `home`, `launcherConfig`, `applications`, `rootfs` (config Codex écrite hôte), `proot.trackedJob` | **Toute** l’implémentation agents : sélection, modèles, fournisseurs, auth, configs, historiques, intégration terminal/OWL/voix | Uniquement les chemins d’exécution : fichiers via ops guest, lancement via sessions backend ; profils vides d’abord, aucun token copié automatiquement | Sandbox Codex sous PRoot déjà contourné par des commentaires existants — à revalider sous UML, pas à réécrire | Suite JVM agents + smoke PRoot | OpenCode/Codex lancés à l’identique sous UML, session vide puis autorisée | PRoot — **ne pas toucher** |
| mise | `Agents.kt` (`curl https://mise.run \| sh`, `mise self-update`) | Chemins `~/.local/bin/mise`, shims `~/.local/share/mise/shims` vérifiés sans suivre les liens | Mécanisme actuel complet | **Aucune** : l’amont jdx/mise v2026.12.10 ne publie aucun `.deb` (binaires glibc/musl + `install.sh`, SHASUMS signés) ; un `.deb` maison créerait une maintenance parallèle et casserait les chemins shim | `mise` reste géré par lui-même, Debup ne le remplace pas | Suite agents | Installation agents via mise inchangée sous UML | Décidé : inchangé |
| OWL / widgets | `WidgetEngine.kt`, `WidgetServices.kt`, `Streams.kt` | `Managed` écrits dans `proot.home/rootfs` (guides agents, scripts `omalauncher*.sh`) | Compilateur OWL, rendu, services | Écritures via ops guest bornées ; instructions générées selon le moteur ; shells via sessions backend | Source de vérité widgets/style reste Android | Suite widgets + sonde shells | Widget shell + flux à l’identique | PRoot |
| D-Bus session | `SessionBus.kt` | Adresse socket guest constante ; daemon lancé via `engine.run` (processus one-shot bloquant côté PRoot) | Adresse, clients, contrat | Daemon long-vie lancé en session superviseur détachée au démarrage du backend | Le modèle one-shot PRoot ne se transpose pas tel quel | Suite + smoke | `dbus-daemon` répondant pour les flux existants | Mutualisé (contrat), session à câbler |
| Wayland / fenêtres | `WaylandServer`, `Compositor`, `wlbridge.c`, `Input`, `Clipboard`, `Gpu` | Socket + passage de FD (`SCM_RIGHTS`), surfaces `wl_shm` partagées en mémoire hôte ; `proot.waylandSocket/graphicsEnv` | Compositor, rendu, entrées, presse-papiers — **rien à réécrire** | Relais conscient du protocole : recréer objets/fd côté Android, copier les buffers `wl_shm`, respecter commit/release/tailles ; DMA-BUF/Vulkan non promis, Xclipse/Mesa/Zink en étude ultérieure | Un FD invité n’a aucun sens côté hôte ; latence/copies à mesurer | Suite + smoke graphique PRoot | App simple affichée, entrées, resize, multi-fenêtres, presse-papiers, audio | Audit seulement |
| Drawer / apps Linux | `LinuxAppCatalog`, `LinuxApps`, `CliApps`, `AppRemovals`, `DefaultApps`, icônes | Lecture directe `rootfs/**/*.desktop`, suppressions de fichiers Android, `proot.applications/home` | Recherche, drawer, icônes, lancement | Lecture `.desktop` dans le guest via backend ; suppression = transaction guest ; lancement = session détachée (sémantique `keepChildren`) | Ne jamais présenter un chemin Android comme un fichier ext4 | Suite catalogue | App du drawer affichée dans le launcher comme aujourd’hui | PRoot |
| Fichiers partagés | `PhoneBridge`, `OpenBridge`, `ShareInActivity`, `FilesFs`, éditeur, `PhoneFolders` | `guestFile`/`guestFs` = mapping chemin hôte (le rootfs PRoot *est* un répertoire) | Autorisations SAF, UI fichiers/éditeur, règles anti-traversée | Ops bornées dans le guest via backend ; transferts explicites vers les dossiers autorisés ; refus liens sortants | Aucun accès hôte implicite depuis le guest | Suite fichiers | `omalauncher ls/get/put/pick`, partage entrant dans `~/Downloads` guest | PRoot |
| Audio | `AudioBridge.kt` | FIFO `pulse.fifo` hôte + PulseAudio guest via `proot.run` | Config PulseAudio générée, contrat FIFO | PulseAudio dans le guest ; flux PCM borné via le canal backend (pas de FIFO hôte dans l’ext4) | Latence/jitter à mesurer | Smoke voix PRoot | Audio voix/agents à l’identique | PRoot |
| Sync/SSH appareils | `ComputerLink.kt`, `DeviceSync.kt` | Chemins rootfs directs, `proot.process(START)`, fichiers d’état lus en hôte | Protocole, UI, scripts `omalauncher*.sh` | sshd et scripts dans le guest via backend ; état lu/écrit dans le guest | Services entrants désactivés pendant les essais | Suite sync | Appareil lié, widgets synchronisés | PRoot |
| GPU/Zink | `Gpu.kt`, `GpuDrivers.kt`, `graphicsEnv` | `hostFile` des pilotes/ICD, variables d’env PRoot par commande | Détection pilotes, sélection, écrans | Env guest via backend ; pilotes = paquets Debian guest ; Xclipse seulement après transport de base | Aucune promesse GPU avant mesure | Smoke graphique | Rendu logiciel d’abord, puis accélération mesurée | PRoot |
| TimeMachine | `assets/timemachine`, script installé par `WidgetEngine` | Export par fichiers du répertoire PRoot | Sélection versionnée existante | Export cohérent **depuis le guest** (sync, sélection, empreintes) ; jamais de copie à chaud de l’image ext4 ; restauration en profil séparé ; secrets seulement explicites | Image + runtime nécessaire à la restauration à journaliser | Smoke TimeMachine PRoot | Export/restore UML + retour arrière PRoot testés | PRoot |
| Paramètres Linux | `LinuxScreen`, `LicensesScreen`, réglages `Runtime` | Références `proot.*` résiduelles (4+1) | Tous les écrans — aucun écran UML parallèle | Afficher `engine.id`/capacités ; la sonde reste l’outil de diagnostic | — | `HardcodedTextTest`, suite | Aucun changement UX | PRoot |
| Construction/retrait | `fetch-proot.sh`, `patches/proot`, workflows | `libproot*`, chargeur, fastpath, checks APK | NDK déjà lu depuis `fetch-proot.sh` par les workflows (point de découplage prêt) | Retrait en dernier, par morceaux, après parité complète | Ne pas retirer de composants OmaLauncher utilisés avec PRoot | CI complète | APK sans PRoot seulement en Phase E | PRoot |

## Backend UML permanent — v0 sonde (historique)

Superviseur permanent en sonde (bouton dédié), corrigé après le premier
échec matériel (heredoc console avant shell prêt, aucun hello) :
paquet Debian interne `debai-uml-supervisor` (Perl cœur uniquement,
`guest/uml/supervisor.pl`) intégré à la recette commune pour les
nouvelles images et livré aux disques existants par le média
secondaire `ubd2r` (patron Debup, copie à taille exacte + sha256
comparé), boot étagé acquitté par marqueurs (shell → init commune
`/proc`/`/sys`/`devpts`/`/run` → tty/printk → réseau → installation →
exec), arrêt gracieux du guest avant toute destruction. Le protocole
trames JSON+base64 passe désormais par le canal série dédié
`ssl0=fd:N` (`/dev/ttyS64`) via le launcher `uml-run` dérivé d’umnet
(`patches/uml/umnet-supervisor.patch`, thread relais vers un socket
Unix applicatif `LocalSocket`) : les messages du noyau restent sur la
console, les trames ne s’y mélangent plus. Requêtes parallèles, flux
streamés, `kill` par groupe, `ping`, PTY direct et redimensionnement ont été
exercés en sonde. Sur le S24+ de l’utilisateur, Backend9 a changé la taille
de Bash de 31×91 à 24×80. Le repli avec racine occupée laisse l’arrêt à valider.

**Backend10 — implémenté, à valider sur matériel.** L’action Terminal · UML
de la sonde Debian garde le verrou exclusif et partage un noyau entre les
nouvelles fenêtres sans commande ni agent après `UML_TERMINAL_READY`.
Les fenêtres ouvertes restent sur leur moteur. Arrêter dans la sonde
rétablit le routage ordinaire. Le disque UML et la racine PRoot restent
distincts. Voir [le protocole de recette](RUNTIME-PROBES.md#backend10).

Avec VPN et NextDNS activés (configuration validée matériellement),
le DNS direct fonctionne (`198.18.53.53`), le DNS via le forwarder
passt est refusé : la configuration statique contourne ce forwarder
(le guest interroge le DNS Android directement), le marqueur reste
informatif. La compatibilité sans VPN ni NextDNS reste à valider avant
remplacement définitif de PRoot, sans bloquer le backend.

Amont à récupérer plus tard, hors chantier backend : Omalauncher
1.22.0 annonce l’accès des agents IA aux capteurs Android ; compatibilité
à étudier lors de la resynchronisation, sans modifier l’implémentation
agents existante dans cette branche.
