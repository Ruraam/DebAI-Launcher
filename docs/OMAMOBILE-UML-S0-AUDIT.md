# Rapport S0 Omamobile-UML

**Statut** : rapport S0 demandé par `docs/OMAMOBILE-UML-S0-MANDAT.md`, produit comme contre-audit indépendant puis accepté par Rom le 2026-12-23 comme rapport S0. Les réserves R1–R17 et leurs preuves sont issues de l'audit indépendant, reprises ici sans modification ; les décisions de Rom sont en section 6.

**Date** : 2026-12-23, sources lues jusqu'à 18:12 UTC.
**Head audité** : `Ruraam/DebAI-Launcher`, branche `feat/omamobile-uml-s0-audit`, **`ab0dfdb66e134c986c6069d03d0d6de117713b8d`** (un commit au-dessus de `main` `a336218c00a6da53686752c50cd898f126f23eaf`).
**Head du rapport** : **`de9b000b1952f4c3da392ff5575c3dba08b4ab16`** (commit documentaire de ce rapport sur le head audité).
**Sources primaires épinglées** : `omamobile/omamobile` **`f3aeb4b79a40a16c2b2f149f56b83c21af7ddb7c`** ; `zweck/omdroid` **`d5b981b66a53777021030815c1eddec8843e556b`** ; `Ruraam/DebAI-Launcher` branche `feat/debai-direct` **`84bcda1dca5b995bc59f2acf058390f4f96d8fe4`** (config K3-4) ; noyau `zalexdev/linux-um-arm64` **`32e5e10b81d8882bdaf77b71e4106a941840c750`**.
Aucune modification GitHub n'a été faite pendant l'audit : lecture et clones locaux uniquement.

## 0. Objet et méthode

Au moment de l'audit, le head `ab0dfdb6` ne contenait que trois documents : `docs/OMAMOBILE-UML-PROPOSITION.md`, `docs/OMAMOBILE-UML-S0-MANDAT.md` et `docs/OMAMOBILE-UML-S0-CONTRE-AUDIT.md`. Aucun `docs/OMAMOBILE-UML-S0-AUDIT.md` n'existait dans une ref, un PR ou l'historique du dépôt public. Ce rapport a donc été produit directement depuis les sources primaires épinglées ci-dessus, sans reprendre de conclusions antérieures.

Il répond en substance aux 8 questions du mandat : rootfs et paquets Omamobile, dépendances réelles du shell, exigences de systemd confrontées à K3-4, chaîne cage+X (aujourd'hui écartée par décision de Rom, section 6), matrice des apps, ponts hôte-invité, cycle de vie du launcher, et plan S1 avec critères d'arrêt. La section 4 compare au MANDAT et à la PROPOSITION, faute de rapport S0 antérieur à comparer une à une.

## 1. Verdict pour le spike S1 (Arch + systemd dans UML)

**GO avec réserves.** Aucune preuve ne montre que systemd exige une refonte du noyau K3-4 : les exigences dures de systemd sont couvertes par la config épinglée. En revanche, le runtime UML qualifié ne démarre **pas** systemd aujourd'hui, la taille de page est un risque réel pour Arch ARM, et le plafond RAM actuel est 4 Gio, pas 6.

## 2. Réserves numérotées

### S1

**[R1] systemd n'est pas le mode de démarrage qualifié actuel.**
Preuve : `UmlKernel.kt:43` construit `init=/bin/sh` ; `UmlDiagnostics.kt:43-45` monte proc/devtmpfs/sysfs puis lance `/usr/lib/debai/uml-init` ; `guest/uml/init.sh:1-58` ne démarre aucun systemd. S1 doit modifier le chemin de démarrage (par exemple `exec /usr/lib/systemd/systemd` après les montages), ce n'est pas un simple changement d'image.

**[R2] Exigences dures de systemd : couvertes, avec les écarts nommés dessous.**
Preuve : systemd `README:102-112` (DEVTMPFS, CGROUPS, INOTIFY_USER, SIGNALFD, TIMERFD, EPOLL, UNIX, SYSFS, PROC_FS, FHANDLE) ; `arm64_defconfig:24-25` (DEVTMPFS), `:40` (CGROUPS), `:75-77` (NET/UNIX/INET) ; `init/Kconfig:1744-1746` (FHANDLE défaut y), `:1862-1884` (EPOLL/SIGNALFD/TIMERFD défaut y) ; `fs/notify/inotify/Kconfig:2-5` (INOTIFY_USER défaut y) ; `scripts/uml-kernel-variant.sh:13-16` (NAMESPACES, USER_NS, NET_NS, SECCOMP, MEMCG, CGROUP_PIDS) ; workflow `uml-kernel-variant.yml:120` (IPV6). Le critère d'arrêt « systemd exige une refonte noyau » n'est pas atteint.

**[R3] Écarts noyau réels, à ne pas présenter comme triviaux :**
- **PSI absent** → `systemd-oomd` inutilisable : `init/Kconfig:720-722` (aucun défaut, donc n), non activé par K2/K3/K4.
- **FANOTIFY absent** → veille udev `OPTIONS+="watch"` indisponible : `fs/notify/fanotify/Kconfig:1-6` (défaut n).
- **AUDIT absent** → support d'audit systemd désactivé : `init/Kconfig:536-538` (bool, défaut n).
- **CFS_BANDWIDTH absent** → `CPUQuota=` indisponible : `init/Kconfig:1161-1165` (défaut n), alors que systemd `README:161-162` l'exige pour CPUQuota.
- **CGROUP_BPF non activé** → fonctions BPF de cgroup indisponibles : `init/Kconfig:1352-1355` (dépend de `BPF_SYSCALL`, non activé par la variante).
- `CONFIG_COMPACTION` désactivé (`arm64_defconfig:28`) : sous pression mémoire, allocations d'ordre élevé plus fragiles.
Aucun n'empêche S1 de démarrer, mais chacun doit être dit, et les unités Omamobile qui en dépendent doivent être désactivées explicitement.

**[R4] `CONFIG_SYSFS_DEPRECATED=y` du defconfig est une fausse alerte, à ne pas compter comme écart.**
Preuve : `arm64_defconfig:48` le demande, mais le symbole n'existe plus dans l'arbre épinglé (`drivers/base/Kconfig` n'en contient aucune définition) : `olddefconfig` le jette. La mise en garde de systemd `README:114-115` vise les vieux noyaux, pas K3-4.

**[R5] Taille de page 16 K contre userspace Arch ARM 4 K : risque non mesuré.**
Preuve : `arm64_defconfig:1-15` force `CONFIG_PAGE_SIZE_16KB=y` pour couvrir toute la flotte, tout en disant que 4 K reste disponible pour une build qui connaît son hôte. Mesure dans cette session sur le S24+ : `getconf PAGE_SIZE` → **4096**. Arch Linux ARM construit ses paquets pour 4 K ; leur exécution sur un noyau invité 16 K n'est prouvée nulle part. S1 doit tester un jeu de binaires critiques (systemd, pacman, glibc, bash, quickshell), ou Rom décide une variante 4 K. À noter comme positif : l'image Debian ext4 4 K boote déjà sur K3-4 (`DEBAI-DIRECT.md:331`), donc le montage ext4 4 K sur page 16 K n'est pas le problème ; c'est l'ELF/userspace.

**[R6] Plafond RAM : le mandat demande 4–6 Gio, le runtime qualifié plafonne à 4096 Mio.**
Preuve : `UmlRuntime.kt:9-10` (`UML_MEMORY_CHOICES = 256…4096`, défaut 256), `UmlKernel.kt:24` (`require(memoryMib in UML_MEMORY_CHOICES)`), `DirectPolicy.kt:6-7` (choix Direct 2048/4096 seulement). 6144 est rejeté en l'état. Mesure de l'hôte dans cette session : `free -m` → 11 203 Mio au total, 5 643 déjà utilisés, 927 libres + cache. Un invité de 4 Gio est déjà une part majeure de la mémoire disponible ; aucune mesure de RSS/drain n'existe.

**[R7] Taille d'image : méthode reproductible trouvée, mais aucun nombre mesuré dans les sources S0.**
Preuve : `rootfs/build-inside:298-305` calcule `used=$(du -sx --block-size=1M "$T")`, `size = used*12/10 + 768`, arrondi à 64 Mio, puis `truncate`/`mkfs.ext4 -m 1`. C'est la bonne méthode à exiger en S1. Le seul chiffre publié est « a few GB » (`docs/RELEASES.md:381`), et le seul comparable mesuré est Omdroid : 920 Mo zstd / ~3,4 Go extraits pour Arch+Omarchy sans apps téléphone (`docs/omarchy/ARCHITECTURE.md:88`). Aucun « X Go » ne doit être annoncé avant la build.

**[R8] Temps de démarrage : aucune mesure.**
Preuve : `DEBAI-DIRECT.md:331` prouve un boot jusqu'au shell mais ne le chronomètre pas ; la seule mesure publiée est l'arrêt propre, 1,5–2 s (`DEBAI-DIRECT.md:336`). « Boot à froid contre invité chaud » doit être mesuré en S1 avec une méthode écrite (départ `startForegroundService` → `basic.target`/prompt, plusieurs tours), pas estimé.

**[R9] L'image Omamobile démarre sddm et deux gestionnaires réseau, ce qui ne passe pas tel quel en UML.**
Preuve : `rootfs/build-inside:222` active `NetworkManager.service`, `systemd-networkd.service`, `sshd.service`, `sddm.service`. Sans DRM/seat, sddm ne peut pas afficher son greeter ; et NetworkManager + networkd se disputent `eth0` de l'UML. S1 doit masquer sddm (ou viser `multi-user.target`) et choisir un seul gestionnaire réseau.

### S2, chaîne cage + X

**[R10] Le transport X11 à travers la frontière UML n'est pas prouvé, et hostfs ne peut pas le porter.**
Preuve : dans `fs/hostfs/hostfs_kern.c`, `S_IFSOCK` est traité par `init_special_inode` sans file_operations de socket (`:536-540`), `hostfs_open` n'ouvre que fichiers et dossiers (`:296-350`), et les fops ne exposent ni `connect` ni passage de fd (`:383-397`). Or le protocole hôte-invité existant est un flux texte acquitté par trames de 1536 octets (`DirectBoot.kt:164-169`), pas un canal de fds. Cage sur backend X11 présente justement via X Present en fd-passing (`omdroid/rootfs/overlay/etc/phoshdroid/start.sh:6-7`). Il faut donc nommer et prouver le transport : TCP X11 (copies, pas de fd), canal `port`/fd d'UML, ou proxy invité. Le S0 ne peut pas dire « cage+X » comme si c'était acquis.

**[R11] La chaîne cage+X a des coûts prouvés par Omdroid que la PROPOSITION ne mentionne pas.**
- Presse-papiers non natif : sélections X sans propriétaire (`owner=0x0`) alors que le presse-papiers Wayland marche (`docs/omarchy/r11-completeness.md:17`, `:98`) ; pont construit, texte seulement, plafond ~1 Mio, pas d'images (`r11:106`, `docs/omarchy/r12-clipboard.md:1-8`).
- Tactile : nécessite une aquamarine patchée (`README:226-229`).
- Rotation/pli : le root X change et le shell redémarre, clignotement de 2–3 s (`README:220`).
- Pas de SHM SysV : X Present + pixman (`README:200-201`), donc rendu CPU.
Aucune de ces limites n'est mesurée dans UML.

**[R12] Licences : le serveur X embarqué est GPL-3.0, l'APK DebAI est MIT.**
Preuve : `omdroid/README:644` (Termux:X11, GPL-3.0), `:655-660` (cage/wlroots MIT), `:653` (PRoot GPL-2.0) ; `DebAI-Launcher/LICENSE:1` (MIT). Intégrer Termux:X11 dans l'APK fait de la combinaison distribuée une œuvre GPL-3.0 de fait ; ce n'est pas un détail de notice. Décision à prendre avant S2, pas après.

**[R13] Dépendances matérielles du shell exact : à classer plugin par plugin, pas « fonctionne tel quel ».**
Preuve : `packages/omamobile-shell/PKGBUILD:10-20` (bluez, pipewire, squeekboard, qt6, portal) ; `plugins/omamobile.bar/Bar.qml:8` (UPower) ; `QuickSettings.qml:7-8` (PipeWire, UPower), `:668` (NetworkManager), `:1090` et `:1100-1102` (systemctl user, iio-sensor-proxy), `:1119` (GeoClue), `:1208` (fprintd), `:1292` (logind brightness) ; `omamobile.home/locate.sh:25` (agent GeoClue) ; `omamobile.mobilenetwork/MobileNetworkModel.js:87` (service modem) ; `omamobile.keyboard/Keyboard.qml:170` et `QuickSettings.qml:1269` (squeekboard D-Bus) ; `omamobile.voice/VoiceModel.js:447,480` (voxtype.service) ; `omamobile.home/MediaWidget.qml:4` (MPRIS) ; `bin/omamobile-doubletap:68-81` et `bin/omamobile-longpress-menu:94-107` (`/dev/input`) ; `install:34-77` (une dizaine d'unités user). Classification attendue : fonctionne en invité (bar/QS dégradés, launcher, back, access, update), pont hôte nécessaire (batterie, réseau, GPS, presse-papiers, notifications), à désactiver honnêtement (fingerprint, NFC, modem, doubletap/longpress, sleep, brightness/rotation). Aucun plugin ne bloque Quickshell au démarrage, mais plusieurs ne font rien d'utile.

**[R14] Audio/micro : pas de pont UML, malgré un pilote son invité présent.**
Preuve : `arm64_defconfig:61-62` met `SOUND=m`/`UML_SOUND=m` ; avec `CONFIG_MODULES=n`, Kconfig transpose m en y (`scripts/kconfig/symbol.c:849-852`), donc le pilote est intégré. Mais le pont Android existant `AudioBridge` prend un `Proot` (`AudioBridge.kt:22`) et n'est construit que pour PRoot (`Runtime.kt:140`) : il transporte un FIFO Pulse dans le runtime PRoot, mécanisme absent côté UML. Voxtype/micro reste donc non disponible sans nouveau pont.

**[R15] Apps intégrées : preuves inégales, plusieurs « natives » non prouvées par paquet.**
- Prouvé par PKGBUILD : galerie Loupe et réglages (`omamobile-apps/PKGBUILD:25-26`), cartes GNOME Maps + GeoClue (`:18-19`), contacts/téléphone (`:23`), messages (`:24`), voix Voxtype (`rootfs/packages.base:32`), caméra omacam/libcamera (`packages.omamobile:37-39`, `omacam/PKGBUILD:36-38`), NFC neard (`packages.omamobile:33`).
- Non prouvé depuis ce dépôt : navigateur, fichiers, terminal, éditeur, calculatrice, horloge, météo, mises à jour reposent sur la liste de paquets d'Omarchy, qui est **dans le paquet omarchy 4.5.0-3**, pas dans le dépôt (`packages.pinned:27-28`). Il faut les vérifier sur le MANIFEST de l'image construite ou `pacman -Fl`, pas les déclarer « Oui, natives ».
- Sans matériel en UML : omacam/libcamera (pas de capteur), fprintd/libfprint, neard, ModemManager. Téléphone/Messages fonctionnent sans modem (contacts, journal, brouillons) mais `omatel-agent` dépend de systemd et feedbackd (`omatel/PKGBUILD:29`).

### S3, cycle de vie launcher

**[R16] Le runtime actuel est à la demande, pas résident ; le service n'est pas relancé par Android.**
Preuve : `UmlRuntime.kt:15` (`umlSelectedAfterRestart = onDemand && cleanStop`), `:36` (`onDemand`), `:74-76` (démarrage à la demande) ; `DirectService.kt:34,47` (`START_NOT_STICKY`). Aucun wake lock ni gestion du phantom process killer dans les sources examinées. Un launcher HOME exige résidence, gel/reprise, watchdog et écran de secours : rien de tout cela n'est mesuré ou implémenté dans le runtime actuel. Le drain écran éteint n'est mesuré nulle part.

**[R17] Le disque et la RAM actuels ne sont pas dimensionnés pour Omamobile.**
Preuve : disque Debian par défaut 1024 Mio (`DEBAI-DIRECT.md:126,131`) ; les choix de croissance vont de 2 à 64 Gio (`UmlGrowth.kt:15`), donc le disque peut suivre. La RAM, elle, plafonne à 4 Gio (R6). Aucune mesure d'occupation de l'invité Omamobile n'existe.

## 3. Tableau systemd × K3-4 (synthèse)

| Exigence systemd | K3-4 | Preuve | Écart |
|---|---|---|---|
| DEVTMPFS | oui | `arm64_defconfig:24-25` | — |
| CGROUPS | oui | `:40-46`, variante `:13-16` | — |
| INOTIFY_USER, EPOLL, SIGNALFD, TIMERFD | oui (défauts) | `init/Kconfig:1862-1884`, `fs/notify/inotify/Kconfig:2-5` | — |
| UNIX, NET | oui | `arm64_defconfig:75-77` | — |
| FHANDLE | oui (défaut) | `init/Kconfig:1744-1746` | — |
| NET_NS, USER_NS | oui | `uml-kernel-variant.sh:13-16` | — |
| IPV6 | oui | workflow `:120` | — |
| SECCOMP/FILTER | oui | `uml-kernel-variant.sh:13-16` | — |
| AUTOFS_FS | oui (m→y) | `arm64_defconfig:82` + `symbol.c:849-852` | — |
| TMPFS_XATTR / ACL | oui (sélectionné) | `fs/Kconfig:180-186`, `arm64_defconfig:22-23` | — |
| CPUWeight | oui | `arm64_defconfig:45`, `init/Kconfig:1155-1159` | — |
| CPUQuota | **non** | `init/Kconfig:1161-1165` | CFS_BANDWIDTH |
| systemd-oomd | **non** | `init/Kconfig:720-722` | PSI |
| udev watch | **non** | `fs/notify/fanotify/Kconfig:1-6` | FANOTIFY |
| audit | **non** | `init/Kconfig:536-538` | AUDIT |
| cgroup BPF | **non** | `init/Kconfig:1352-1355` | BPF_SYSCALL |

## 4. Divergences avec le rapport S0

**Aucune divergence calculable** : aucun rapport S0 antérieur n'était sur la branche au head `ab0dfdb6`. Ce qui est prouvable, en revanche, diverge du MANDAT ou de la PROPOSITION :

1. **MANDAT/PROPOSITION : transport debai-wl.** La PROPOSITION décrit d'abord Hyprland → agent debai-wl ; son addendum et le MANDAT l'excluent. Le S0 doit suivre l'addendum. Preuve : `OMAMOBILE-UML-PROPOSITION.md` section architecture contre section « Addendum 2026-12-23 » ; `OMAMOBILE-UML-S0-MANDAT.md` gardes absolues.
2. **RAM 4–6 Gio.** Faux au-dessus de 4 Gio dans le runtime actuel : `DirectPolicy.kt:6-7`, `UmlKernel.kt:24`.
3. **S1 « Arch + systemd ».** Le runtime existant démarre `init=/bin/sh` : `UmlKernel.kt:43`.
4. **« Exactement Omamobile ».** Le shell exact tire des piles matérielles (bluez, pipewire, libcamera via omamobile-apps, neard, fprintd) qui n'ont pas d'équivalent UML ; l'« exact » ne peut être que le shell/Omarchy, pas la pile appareil.
5. **Matrice apps « Oui, natives ».** Non prouvée paquet par paquet pour les apps venant d'Omarchy (R15).
6. **Hyprland imbriqué « prouvé ».** Prouvé par Omdroid sous PRoot avec aquamarine patchée et sans systemd (`omdroid/AGENTS.md:3`, `README:27`, `:226-229`), pas dans UML avec systemd.
7. **Rendu logiciel.** Aucun FPS ne doit être annoncé : Omdroid ne mesure qu'un débit de capture (3,6 images/s via screencopy, `README:189`), pas la présentation ; aucune mesure UML n'existe.

## 5. Ce qui ferait changer le verdict

- Un binaire Arch ARM critique qui ne se charge pas sur 16 K de page (R5) : S1 passerait à NO-GO tant que la décision 4 K/16 K n'est pas prise.
- Un besoin réel de plus de 4 Gio pour Arch+systemd seul (R6) : S1 resterait possible mais le produit complet serait contraint.
- Un refus de systemd au démarrage pour une option non listée : alors seulement le critère « refonte noyau » serait atteint.
- La preuve d'un transport X11 avec passage de fds, ou son absence : c'était la porte de S2 dans la voie cage+X, désormais écartée (section 6).

## 6. Décisions de Rom (2026-12-23)

- **Termux:X11 abandonné, définitivement. Pas de serveur X embarqué.** La chaîne cage+X (R10–R12) n'est donc pas la voie produit. R12 garde sa valeur de constat sur la licence du serveur X, mais son objet disparaît pour le produit ; R10 et R11 restent la trace de ce qui a été écarté.
- **S2** : si un spike a lieu avant debai-wl, ce sera **wayvnc dans l'invité + client VNC natif dans l'APK**, jetable et mesuré. Sinon S2 attend **debai-wl validé par DebAI Direct**. Aucun des deux n'est autorisé aujourd'hui.
- **S1** reste **Arch + systemd dans UML, rien d'autre**. Premier critère d'arrêt : **R5**, le test des binaires Arch ARM critiques sur page invitée 16 K.
- **Aucun code, aucun build, aucune installation avant le Go S1 explicite de Rom.** Les sessions PRoot/OpenCode, le disque Debian et DebAI Direct/G2 restent intacts.
