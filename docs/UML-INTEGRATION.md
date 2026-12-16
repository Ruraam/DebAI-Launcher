# Intégrer UML au parcours Linux existant

État du 16 décembre 2026, branche `feat/linux-runtime-experimental`, PR #8
en brouillon. Cet audit complète les plans historiques de phase 0.
Le propriétaire du Galaxy S24+ Exynos 2400 a confirmé le démarrage natif
de Debian 13 ARM64 et la persistance entre démarrages après le correctif
de publication du disque. Aucun journal brut de ce nouveau test n’est
joint au dépôt. Cette confirmation porte sur ces deux résultats seulement.

Le seul moteur actif de `Runtime` reste `Proot`. La sonde exécute une
séquence finie avec `init=/bin/sh` et arrêt. La sélectionner comme moteur
normal aujourd’hui couperait les sessions interactives. Aucun sélecteur
supplémentaire ni second parcours de première installation.

## Cartographie du code

Les chemins Kotlin sont relatifs à `app/src/main/kotlin/dev/omalauncher`.
Inventaire reproductible avec `git grep -nE '\b[Pp]root\b|libproot|PROOT_' -- app/src/main app/build.gradle.kts scripts .github`.
Les références dans les commentaires sont à distinguer des appels.

| Domaine | Code conservé et raccordement actuel | Travail avant bascule |
|---|---|---|
| Cycle de vie | `Runtime.kt`, `LinuxService`, `LinuxScreen`, `Setup.kt`, `LinuxProgress`. Préparation, arrêt et interruption globale passent par `engine`. | Les drapeaux `stopped`, `procShim`, les réglages CPU et la mesure d’un arbre de fichiers sont encore propres à PRoot. Distinguer disque présent, guest disponible et configuration terminée. |
| Installation | `linux/Bootstrap.kt`, `StepJournal`, `Provisioner`, `ManagedFiles`, `linux/RootfsTransfer.kt`, `linux/UmlDisk.kt`. Le téléchargement, les plages HTTP et le calcul SHA-256 sont mutualisés. | Isoler les étapes tar, les accès directs à `/etc`, les suppressions et le journal PRoot. L’étape ext4 doit utiliser `ensureInstalled`. |
| Commandes | `LinuxEngine.kt`, `Shell.kt`, `GuestShell.kt`, `ShellPool`, `Runtime.launch`. Sorties, statuts, reprise, `keepChildren` et `JobState` conservés. | Remplacer le besoin d’un `ProcessBuilder` par session par un canal vers un superviseur invité. Une commande perdue après envoi ne peut pas être rejouée automatiquement si elle modifie les données. |
| Processus | `engine.terminate` pour shells et flux OWL. `ProcessTree.kt` connaît les descendants Android et le chargeur PRoot. | Utiliser un identifiant de session, un groupe de processus invité et son état de sortie. Arrêter une commande sans tuer le noyau. Ajuster aussi `ComputerLink`, `DeviceSync` et `VoiceSession`. |
| Environnement et montages | `Proot.command`, `prepare`, `hostFile`, `GuestFs`, `ProcShim`, `LinuxDns`. Conserver HOME, PATH, XDG, langue, D-Bus et variables applicatives utiles. | Générer les variables dans le guest avec une liste explicite. Monter proc, sysfs, devpts et tmpfs côté guest. Laisser à PRoot ses binds, `PROOT_*`, l2s, fastpath, affinité, `bwrap-shim.sh` et faux proc/sys. |
| Terminal | `ui/terminal/TerminalWindows.kt`, `TerminalLook.kt`, `terminal/TerminalSession.kt` utilisent `LinuxEngine`. Garder Ghostty, les tuiles, clavier et rendu. | `pty.c` et `PtyNative` ouvrent un PTY Android. UML doit créer le PTY invité, transférer les octets, la taille et la fermeture. Tester Ctrl-C, Ctrl-Z, fg/bg, SIGWINCH, UTF-8 et réouverture. Les polices hôte nécessitent une copie contrôlée. |
| Catalogue et applications | `LinuxAppCatalog`, `LinuxApps`, `CliApps`, `AppRemovals`, `Icons`, `DefaultApps`. Garder recherche, drawer, icônes et lancement. | Remplacer le parcours de fichiers desktop et les suppressions Android par une lecture et une transaction invitées. Examiner les options de lancement spécifiques à PRoot avant réemploi. |
| Paquets | `Apt`, `DebupJson`, `InstalledPackages`, `SystemUpdates`, `DebupCenterScreen`, `PackagesScreen`. Les travaux passent par le moteur, le statut dpkg par `readGuestText`. | Conserver la sérialisation des transactions et la confirmation du plan. Séparer le cache de mise à jour par installation. Valider les opérations réelles dans une copie jetable. |
| Agents et voix | `Agents.kt`, `VoiceSession`, `AgentLink`, `WidgetPrompts`. Conserver les commandes, modèles et dialogues. | Adapter les chemins mise, shims, fichiers gérés, logs, images et canaux ACP. Tester OpenCode et Codex avec un profil vide. Aucune copie automatique des identifiants. |
| Fichiers et partage | `ShareInActivity`, `FilesFs`, `FilesScreen`, `EditorScreen`, `PhoneFolders`, `LauncherData`, `PhoneBridge`, `OpenBridge`. | Conserver les autorisations SAF côté Android. Transférer par opérations restreintes aux dossiers autorisés, refuser les traversées et les liens sortants. Un chemin Android ne désigne aucun fichier dans ext4. |
| Services et synchronisation | `SessionBus` passe par le moteur. `ComputerLink`, `DeviceSync`, `AudioBridge`, scripts `omalauncher*.sh` utilisent encore FIFO, SSH, fichiers et signaux locaux. | Lancer D-Bus côté invité, transporter les flux et les réponses d’ouverture. Garder les services réseau entrants désactivés pendant les essais. |
| OWL et thèmes | `WidgetServices`, `Streams`, `WidgetEngine`, `ThemeStore`, `GuestThemeConfig`, `LauncherFont`, `TerminalFont`. Garder compilateur, Android Time, Glass/Frost, style et rendu. | `WidgetEngine` dépose encore les fichiers dans le home, y compris les instructions PRoot. Générer les instructions selon le moteur. Conserver la source de vérité Android des widgets et du style. |
| Sauvegardes | `assets/timemachine` versionne une sélection de configuration dans Git. `WidgetEngine` installe le script. | Tester un export et une restauration dans un profil séparé. Les règles XML Android excluent `debian` mais ne mentionnent pas `uml-probe`. Traiter la politique du disque et des caches avant distribution générale. |
| Graphismes | `wayland/WaylandServer`, `Compositor`, `Client`, `Input`, `Seat`, `Clipboard`, `WindowRenderer`, `cpp/wlbridge.c`, `Gpu`, `GpuDrivers`. Les commentaires PRoot dans le rendu ne justifient aucun changement. | Relais Wayland, stockage partagé, presse-papiers et audio à valider séparément. Garder le rendu logiciel initial. |
| Construction | `scripts/fetch-proot.sh`, `patches/proot`, `app/build.gradle.kts`, workflows APK et CI, `LicensesScreen`. | Avant retrait extraire la version du NDK également lue par Ghostty et la CI. Retirer les vérifications, chargeur, fastpath et dépendances exclusives uniquement à la fin. Maintenir les crédits OmaLauncher et offres de sources applicables. |

## Première utilisation et reprise

1. Garder `Runtime.installLinux → withService → Bootstrap.install`, les
   choix d’agents et les états `LinuxState`. Choisir le moteur avant la
   création des services et conserver ce choix pendant toute la session.
2. Conserver `files/debian`, `rootfs-steps-debian.json` et tous les
   anciens lecteurs. Pour UML isoler les étapes, les préférences et
   les caches. Garder les deux lecteurs de la sonde, en priorité
   `files/uml-probe/debian13.ext4`, puis `debian13/debian13.ext4` dans
   ce même répertoire. Ne pas adopter silencieusement le disque de test.
3. En présence du disque, ne consulter aucun manifeste à l’ouverture.
   Vérifier le superbloc avant le boot, diagnostiquer toute erreur et
   préserver le fichier. L’empreinte initiale évolue après écriture.
   En son absence uniquement, télécharger après choix d’installation.
   Reporter Download et Extract dans les étapes homonymes de Bootstrap.
   La sonde est actuellement le seul appelant de `ensureInstalled`.
4. Garder le manifeste signé, les deux SHA-256, la marge disque, le
   téléchargement partiel, le verrou et la publication atomique du disque
   avec sa version. Le chemin PRoot de suppression après annulation ne
   doit jamais être appelé sur UML. Une mise à jour APK ne doit appeler
   ni téléchargement ni réinstallation pour un système existant.
5. Après démarrage, attendre un dialogue avec le superviseur invité avant
   Configure, Packages et Agents. Reprendre uniquement les étapes non
   achevées. Déclarer Installed et appeler `onLinuxReady` seulement après
   les contrôles d’exécution, du système de fichiers et des services.
6. Une seule recette `scripts/build-debian-rootfs.sh` avec mmdebstrap.
   `build-uml-image.sh` utilise le tar vérifié et omet les adaptations
   spécifiques documentées dans [DEBIAN-ROOTFS.md](DEBIAN-ROOTFS.md).
   Au retrait de PRoot produire ext4 depuis le répertoire commun et
   conserver la procédure de récupération pour les anciennes archives.

## Réseau et diagnostics du guest

Le workflow conserve la configuration exacte dans `uml-build.config`.
Le run [49814908932](https://github.com/Ruraam/DebAI-Launcher/actions/runs/49814908932)
fournit le fichier SHA-256
`a1a458e840651d837a5147b1bc534f97b3468f8d560d022cdce7197775e8540e`.
VECTOR, VIRTIO_UML, VSOCKETS, IPv6, SMP, modules, PID_NS et USER_NS
sont désactivés. TUN, SLIP, SSL (lignes série UML), INET, UNIX98_PTYS
et CGROUPS sont intégrés. Les pilotes TUN et SLIP s’exécutent dans le
guest. Leur présence ne crée aucune passerelle Android. Comparer un
relais sur ligne série à la variante vector avant de choisir un transport.
Au commit amont
`32e5e10b81d8882bdaf77b71e4106a941840c750`, le defconfig ARM64 active
INET et PACKET. Le script amont `tools/um-arm64/harness/build-bionic.sh`
ajoute VECTOR, contrairement à la recette Generic actuelle. Le script
`build-net-bionic.sh` attend `dist/passt-bionic.patch`, absent de cet arbre.
Le document amont `tools/um-arm64/doc/90-networking.md` décrit aussi les
limitations de confinement du port. Ne pas livrer de binaire opaque
sans construction vérifiable, licence et source correspondante.

Pour l’essai séparé avec pilote vector, `umnet` crée les paires Unix
avant de lancer UML et passt. Le transport fd de UML reçoit des trames
par datagrammes. Le relais adapte le cadrage au flux de passt. Désactiver
les redirections entrantes. Prendre le DNS du réseau Android actif avec
les changements VPN et une politique de confidentialité explicite.
Vérifier adresse, route, DNS, certificat HTTPS et perte de réseau.
Le rootfs v1 n’a pas `ip`. Prévoir la configuration de l’interface
dans le guest sans dépendre d’un premier apt update.

Le bouton de diagnostic étendu est volontaire. Le boot ordinaire ne reçoit aucun média Debup. Le bouton récupère Debup 5.0.0 côté Android, contrôle
son condensat et l’expose sur `ubd1r`. Le guest vérifie de nouveau le
paquet, l’extrait dans un espace temporaire et exécute son aide puis
une simulation APT. Aucun paquet installé. Si le média est absent, les
autres tests continuent. L’archive de base ne contient pas Debup.
La recette historique du lanceur épingle encore 4.2.2 pour une nouvelle
installation PRoot et la CI chroot teste 4.2.1. Le Centre existant et
l’installation utilisateur 5.0 restent intacts. Réconcilier ces références
avant de généraliser la configuration invitée.

| Sortie isolée du journal | Portée de la preuve |
|---|---|
| `UML_PTY_RESIZE_OK` | PTY devpts local et changement de dimensions. Le pont interactif Android reste à tester. |
| `UML_TCP_LOOPBACK_OK` | Échange TCP sur 127.0.0.1 dans le guest. |
| `UML_NO_IPV4_DEFAULT_ROUTE` | Pas de route IPv4 par défaut. Les tests DNS et HTTPS sont sautés. |
| `UML_DNS_OK`, `UML_HTTPS_OK` | Résolution de deb.debian.org et requête TLS depuis le guest. |
| `UML_DPKG_AUDIT_OK`, `UML_APT_CHECK_OK` | Audit dpkg sans sortie et contrôle APT simulé. |
| `UML_DEBUP_5_HELP_OK`, `UML_DEBUP_APT_SIMULATION_OK` | Exécution du Bash de Debup et plan local, sans transaction. |

Pour valider la suite sur une copie de test, conserver les journaux
de `apt-get update` avec signatures, installation puis retrait d’un
paquet de test, recherche APT/GitHub, plan, refus et confirmation Debup.
Comparer le statut dpkg et les fichiers avant et après. Tester un
redémarrage sans réseau. Aucun accès de maintenance ne doit dépendre
du guest. Voir [RUNTIME-PACKAGING.md](RUNTIME-PACKAGING.md).

## Frontière Android et guest

La configuration Generic inclut HOSTFS. Selon le
[code amont épinglé](https://github.com/zalexdev/linux-um-arm64/blob/32e5e10b81d8882bdaf77b71e4106a941840c750/fs/hostfs/hostfs_kern.c#L84-L93),
omettre la racine laisse une portée trop large. `linux/UmlKernel.kt`
limite `hostfs=` à un répertoire privé vide, refuse un lien ou un contenu
préexistant, et ne transmet que HOME, TMPDIR et PATH au processus.
Ce réglage de la sonde doit être retesté sur Android. Ne pas traiter
cette option comme une isolation complète. Réserver les essais aux
images de confiance. Avant toute utilisation courante, tester un hôte
isolé et une configuration sans HOSTFS, puis vérifier que les chemins
hors partage et les secrets sont inaccessibles.

Un noyau par disque actif. Un canal privé authentifié, sans port réseau
public, doit transporter des requêtes identifiées, flux stdin/stdout/stderr,
codes de sortie, signaux, fenêtres PTY et annulations indépendantes.
Mesurer les blocages sous charge et le nettoyage des orphelins. Un init
minimal doit récolter les enfants et assurer sync puis arrêt. Évaluer
systemd à part après inventaire de PID 1, cgroups, namespaces, montage
de /run, D-Bus et gestion de la veille. Le boot de /bin/sh ne valide
aucun de ces services.

`wlbridge.c` transmet aujourd’hui des FD avec SCM_RIGHTS et reçoit des
surfaces wl_shm. Un numéro de FD invité n’a pas de signification pour le
noyau hôte. Commencer par un relais conscient du protocole qui recrée
les objets et mémoires localement, transfère les zones endommagées,
respecte commit, release et les limites de taille. Tester resize, échelle,
clavier, pointeur, focus, presse-papiers texte puis images et fermeture
en cours de transfert. L’audio requiert un flux borné avec gestion du
retard. Aucun DMA-BUF, Vulkan ou Ruraam-Xclipse présumé disponible.
Mesurer les copies et la latence avant toute expérimentation GPU.

## Migration réversible et retrait

1. Arrêter les écritures, inventorier paquets manuels, versions, sources
   APT, données Debup, projets, volumes et instantanés TimeMachine.
   Vérifier l’espace pour l’original, la nouvelle image et le retour arrière.
2. Construire une nouvelle image. Réinstaller les paquets compatibles,
   comparer les versions et signaler les absents. Restaurer les fichiers
   sélectionnés, leurs modes, liens et propriétaires via un export cohérent
   depuis le guest. Ne pas recopier le magasin l2s de PRoot, les sockets,
   caches d’exécution, clés SSH ou tokens. Filtrer aussi les historiques
   Git et configurations qui contiennent des secrets. Prévoir un transfert
   d’identifiants séparé, explicite et limité aux éléments autorisés.
3. Comparer les inventaires et empreintes des fichiers sélectionnés.
   Tester deux boots, réseau et paquets, terminal, applications graphiques,
   agents, drawer, partage, audio, widgets et restauration TimeMachine.
   Vérifier également l’absence de régression dans PRoot et la reprise
   après interruption, manque d’espace et mise à jour APK.
4. Durant l’essai, garder PRoot sélectionnable sans supprimer UML. Tester
   le retour en arrêtant UML puis en rouvrant le disque PRoot inchangé.
   Toute divergence de données après la bascule nécessite une réconciliation
   explicite. Ne jamais synchroniser les deux racines à chaud.
5. Autoriser UML par défaut après parité, sécurité, stabilité et mesures
   Generic du protocole [BENCHMARKS.md](BENCHMARKS.md), notamment RSS/PSS
   agrégées, chauffe et autonomie. Tester une mise à jour avec échec et
   rollback. Retirer le code PRoot après validation de la migration et
   de la récupération. Conserver les données historiques jusqu’à décision
   explicite. Zen et Eco restent des expériences ultérieures.
