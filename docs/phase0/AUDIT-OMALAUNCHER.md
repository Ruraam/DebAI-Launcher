# Audit Omalauncher — Phase 0

> Statut global : **AUDITED** (lecture intégrale du code pertinent, comptages
> vérifiés par script). Aucune fonctionnalité décrite ici n'est présentée comme
> testée sur Debian : le fork n'existe pas encore. Les mentions « TESTED »
> n'apparaissent que pour ce qui a réellement été exécuté dans cette phase (§1.3).
>
> Légende : **AUDITED** lu et vérifié dans le source · **PLANNED** adaptation
> conçue, non implémentée · **BLOCKED** obstacle identifié · **PARTIAL**
> partiellement couvert.

## 1. Périmètre, commits, méthode

### 1.1 Références exactes (reproductibilité)

| Dépôt | Branche | Commit audité | Date du commit |
|---|---|---|---|
| `Ruraam/omalauncher` (cible demandée) | `main` | `f63c53227095b58a3174246a8a152aa3c92a61ed` | 2026-12-12 |
| `SimonSchubert/omalauncher` (parent upstream, pour contexte) | `main` | `b7649a2679c897ce67650aa721a14a9a32f068ad` | (API GitHub, 2026-12-15) |
| `Ruraam/debup` | `main` | `5e8d069ab8b5342ef5ba141b69727c9b1266baba` | 2026-12-14 |

Clone de travail (hors dépôt d'origine, jamais modifié) :
`references/omalauncher` (420 Mio, 1 198 fichiers) et `references/debup`,
dans le workspace indépendant `DebAI-Launcher/`. Le fork Ruraam d'Omalauncher
**diverge déjà** de SimonSchubert (HEAD différent) : l'audit porte sur le fork
Ruraam, conformément à la demande. Toute divergence future avec l'amont devra
être arbitrée explicitement (voir `ROADMAP.md`, phase 0, gate G0).

Tous les chemins ci-dessous sont relatifs à `references/omalauncher/`
(racine du dépôt, commit `f63c532…`), sauf mention contraire. Les numéros de
ligne ont été relevés dans ce commit.

### 1.2 Méthode

- Lecture intégrale des fichiers du sous-système `linux/` (28 fichiers Kotlin),
  `Runtime.kt`, `wayland/` (14 fichiers), `cpp/wlbridge.c`, `upgrade/`,
  `storage/`, `net/Http.kt`, des écrans `LinuxScreen`/`PackagesScreen`,
  `scripts/fetch-proot.sh`, `scripts/mesa/build-aarch64.sh`, `patches/proot/`,
  `app/build.gradle.kts`, `AndroidManifest.xml`, `LICENSE`, `THIRD_PARTY.md`.
- Comptages par script sur `app/src/main` (voir §10 pour l'inventaire chiffré
  des références Arch).
- Aucun remplacement global n'est proposé : chaque recommandation cite le
  fichier et la ligne.

### 1.3 Ce qui a été réellement exécuté dans cette phase

| Vérification | Résultat | Portée |
|---|---|---|
| Clones des deux dépôts aux commits ci-dessus | OK (`git rev-parse HEAD` = commits API) | Reproductibilité de l'audit |
| Tests Debup upstream (7 scripts `tests/*.sh`) | 7/7 PASS | Hôte x86_64, `curl` mocké — **pas** une preuve PRoot/ARM (voir AUDIT-DEBUP) |
| Index Debian trixie `main/binary-arm64/Packages.gz` (56 Mio décompressés) | noms/versions/tailles relevés | La conception du rootfs (§ROOTFS-DESIGN) repose sur des noms vérifiés, pas supposés |
| Build mmdebstrap trixie arm64 sur hôte | voir `ROOTFS-DESIGN.md` §9 | Hôte uniquement, ne prouve rien sous PRoot/Android |

Non exécuté (donc **PLANNED**, jamais « validé ») : build Gradle de
l'application, démarrage PRoot Debian, rendu Wayland, GPU, `dpkg` sous PRoot.
L'hôte de cette phase est un Debian x86_64 sans SDK Android ni appareil.

## 2. Vue d'ensemble de l'architecture

Application Android (package `dev.omalauncher`, `applicationId` idem) :
launcher d'écran d'accueil au look Omarchy, avec un Linux Arch ARM optionnel
sous PRoot dont le launcher est lui-même le compositeur Wayland. Chaque
fenêtre Linux est une tâche Android (`LinuxWindowActivity`, cartes Recents).

Deux modules Gradle (`settings.gradle.kts:30-31`) : `:app` (Android) et
`:owl` (langage de widgets, JVM pur). Deux *flavors* de distribution `foss`
(défaut) et `play` (`app/build.gradle.kts:42-49`) ; le code ne branche jamais
sur le flavor, il teste `context.declares(permission)`
(`docs/ARCHITECTURE.md:303-330` du dépôt audité).

Répartition (fichiers, hors `.git`, screenshots `fastlane/`/`store/`) :
389 `.kt`, 180 `.xml`, 56 `.owl`, 37 `.sh`, 15 `.c`. Le code applicatif fait
~2,1 Mio de Kotlin/Compose + 96 Kio de C (`app/`, `owl/`). Les 211 Mio de
`fastlane/`+`store/` sont des captures marketing : **à exclure du fork
fonctionnel** ou à traiter en phase 6 (identité).

Points d'entrée :

- `App` (Application), objet singleton `Runtime`
  (`app/src/main/kotlin/dev/omalauncher/Runtime.kt:101-741`) qui câble tous
  les services : `proot`, `wm` (WindowManager), `server` (WaylandServer),
  `bootstrap`, `pacman`, `agents`, `gpu`, `updates`, bridges…
- Activités déclarées au manifest : `MainActivity` (HOME), `LinuxWindowActivity`,
  `TerminalWindow`, `BtopWindow`, une activité-alias par agent IA
  (`ClaudeWindow`, `OpencodeWindow`, … 21 au total, un par agent), `FilesActivity`,
  `VoiceActivity`, `EditorActivity`, `SettingsActivity`, `OwlAppActivity`,
  `ShareInActivity`/`ShareToLinux`, `PickActivity`, `SpeakNowActivity`,
  `PinShortcutActivity` ; services `LinuxService` (foreground),
  `OmarchyWallpaperService`, `MediaListener`.
- `LinuxService` : foreground service spécialisé qui garde le guest en vie ;
  `Runtime.setService` tolère son refus (`Runtime.kt:402-405`, Android 12+).

**Indépendant de la distribution** : tout le Compose, OWL, thèmes Android,
terminal intégré (libghostty-vt), Wayland Kotlin + JNI, fenêtre/tâche,
`PhoneBridge`/`OpenBridge`/`AudioBridge` (cf. §5), `GuestFs`, `ProcShim`
(à revalider), les 4 mécanismes de mise à jour de l'app (§8).
**Vinculé à Arch** : téléchargement/extraction du rootfs, `Bootstrap`
(étapes), `Pacman`+`Aur`+`Mirrors`, `SystemUpdates`, installation des
paquets de base et des agents via `mise`+pacman, flags root Chromium/VS Code,
`requires { pacman: [...] }` dans OWL, le bundle Mesa zink (historiquement
construit pour Arch, voir §6), les chaînes traduites.

## 3. Build

Fichier : `app/build.gradle.kts`, `gradle/libs.versions.toml`,
`scripts/fetch-proot.sh`, `scripts/fetch-ghostty-vt.sh`,
`scripts/fetch-sherpa.sh`.

- AGP 9.5.3, Kotlin 2.5.0, Compose Multiplatform 1.13.0, `compileSdk 37`
  (minorApiLevel 1), `minSdk 29` (Android 10), `targetSdk 37`,
  `versionName 1.20.0` / `versionCode 56`, ABI unique `arm64-v8a`
  (`app/build.gradle.kts:18-32`).
- Dépendances : compose, commons-compress 1.28.0 (extraction tar),
  androidsvg, zxing, projet `:owl`, AAR sherpa-onnx **gitignoré, construit
  par script** (`app/libs/`, vérifié par hash du script,
  `app/build.gradle.kts:138-148`), Play app-update (flavor play uniquement).
- PRoot **n'est pas dans le dépôt** : `scripts/fetch-proot.sh` télécharge et
  vérifie (SHA-256 épinglés) Termux proot 5.1.107.105, talloc 2.5.0,
  libandroid-shmem 0.7, applique `patches/proot/*.patch`, compile avec le NDK
  épinglé `30.0.16248370` et dépose les `.so` dans
  `app/src/main/jniLibs/arm64-v8a/` (gitignoré). Le build Gradle refuse des
  bibliothèques périmées par rapport aux patches (`app/build.gradle.kts:108-125`).
  Conséquence documentée dans `AGENTS.md` amont : sans ce fetch, l'APK
  s'installe mais **toute commande Linux échoue (exit −1)**.
- `useLegacyPackaging = true` sur les jniLibs (`:55-61`) : Android extrait
  les `.so` dans `nativeLibraryDir`, seul endroit exécutable pour une app
  targetAPI 29+ — c'est de là que `libproot.so` est lancé.
- Native CMake (`app/src/main/cpp/CMakeLists.txt`) : `wlbridge` (sockets,
  shm, compositing), `scene3d`/`mesh3d`/`pixels`/`procstat` (accélérations
  avec repli Kotlin), `terminal` (pty.c + vt.c sur libghostty-vt, repli
  `noterminal.c` = pas de terminal intégré), `aap` (AirPods L2CAP).
- CI `.github/workflows/ci.yml` (à reprendre telle quelle au fork) :
  `:owl:test :app:testFossDebugUnitTest :app:lintFossDebug lintPlayDebug`,
  C sanitizers (`scripts/sanitize-c.sh`).

**Adaptation Debian : aucune sur cette couche.** PRoot, le NDK et les fetch
scripts sont indépendants de la distribution guest. Seul le *contenu* du
rootfs change. Risque : faible. Test de non-régression : build foss debug +
`scripts/dev.sh exec` sur appareil (phase 1).

## 4. Android : manifest, permissions, contraintes plateforme

`app/src/main/AndroidManifest.xml` (permissions l.7-32, application l.84+) :

- Permissions main : INTERNET, ACCESS_LOCAL_NETWORK (Android 17+),
  ACCESS_NETWORK_STATE, FOREGROUND_SERVICE + SPECIAL_USE,
  POST_NOTIFICATIONS, RECORD_AUDIO, ACCESS_COARSE_LOCATION, READ_CALENDAR,
  READ_CONTACTS, CALL_PHONE, BLUETOOTH_CONNECT/BLUETOOTH (≤ API 30),
  REQUEST_DELETE_PACKAGES. Flavor foss ajoute le journal d'appels
  (`app/src/foss/AndroidManifest.xml`) ; la liste `play` est mécaniquement
  vérifiée (`app/play-permissions.txt`, tâche `CheckPlayPermissions`).
- `android:usesCleartextTraffic="true"` (l.84) — nécessaire aujourd'hui au
  téléchargement HTTP du rootfs Arch (§5.1) et aux miroirs `http://` de
  pacman ; **à retirer en phase 1** si le rootfs Debian est servi en HTTPS
  (recommandé, voir SECURITY.md S-01).
- `extractNativeLibs="true"`, `fullBackupContent`/`dataExtractionRules`
  excluent `arch/`, `tmp/`, `xdg/`, `sys/`, `proc/`, `keymap.xkb`,
  `rootfs-steps.json`, `setup-agents`, `updates.json`, `omarchy/`
  (`res/xml/backup_rules.xml`, `data_extraction_rules.xml`) : le rootfs
  n'est **jamais** sauvegardé par Android Auto Backup ; restaurer =
  réinstaller. Ce comportement doit être conservé tel quel pour `debian/`
  (renommage du dossier, §5.1, O-02).

Contraintes plateforme relevées dans le code (toutes à conserver) :

- **SELinux** : `/proc/stat`, `uptime`, `loadavg`, `version`, `vmstat` sont
  illisibles pour une app sur beaucoup d'appareils → `ProcShim`
  (`linux/ProcShim.kt:10-20,28-39`) bind des leurres générés.
- **Seccomp/ptrace** : PRoot fonctionne par ptrace+seccomp ; les patches
  0002/0003/0007 (`patches/proot/`) supposent `PTRACE_O_TRACESECCOMP`,
  `PTRACE_O_EXITKILL`, épinglage CPU du traceur. Aucun rapport avec la
  distribution, mais tout changement de vendor kernel peut casser le fork-check
  (§5.2).
- **Phantom process killer / OOM Android** : un PRoot SIGKILLé laissait ses
  tracees tourner débranchés (boucle `wait4` à 100 % CPU) — patch 0007 +
  `Proot.killAll()` (`Proot.kt:236-245`) qui scanne `/proc` par exe/argv0.
- **minSdk 29** : pas de `Process.setAppZygote…`, pas d'API 30+ ; le
  bind-mount `/sdcard` est optionnel selon `PhoneStorage.supported()`.
- Une seule ABI `arm64-v8a` : le fork reste **ARM64 uniquement** (cohérent
  avec la demande).

## 5. Le guest Linux : PRoot, rootfs, bootstrap

### 5.1 Téléchargement, vérification, extraction — **le point le plus critique**

Fichier : `linux/Bootstrap.kt`.

| Élément | Lignes | Comportement actuel |
|---|---|---|
| URL rootfs | 36-37 | `http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz` — **HTTP clair**, « latest » **non épinglé** |
| Dossier racine | `Proot.kt:21` | `filesDir/arch` (nommé « arch ») |
| Espace requis | `Bootstrap.kt:43-45` | 900 Mio tarball + 2,1 Gio système, vérifié avant download/extract |
| Reprise | 400-463 | Range + If-Range (ETag/Last-Modified) sur fichier `.part` + `.version` dans `cacheDir` ; tarball externe pré-posé accepté (`getExternalFilesDir`, l.402 — le « skip 830 MB » du README) |
| Vérification d'intégrité | 425-463, 465-504 | **Aucune.** Seule la longueur est contrôlée (`total <= 0 || length == total`, l.462). Pas de SHA-256, pas de signature. Le tarball est extrait tel quel. |
| Extraction | 465-511 | `TarArchiveInputStream(GZIP…)`, filtre `boot/`, `usr/lib/firmware/`, `usr/lib/modules/`, `dev/` (l.506-511) ; hard links copiés (Android refuse), modes forcés `mode & 0x1ff \| 0x180` (l.498) ; aucun contrôle anti-traversal explicite au-delà du préfixe `./` retiré (l.480) |
| Garde « ne pas écraser » | 368-388 (`installRootfs`), 201-222 (`run`) | `check(!journal.setupComplete)` ; sans `setup-agents` et sans setup complet, un rootfs résiduel est **supprimé** (l.208) ; `remove()` (l.260-279) supprime `files/arch` + journal + manifests, **préserve** les données launcher hors rootfs |

**Constat transverse** : l'absence de vérification du tarball est aujourd'hui
compensée par le fait que pacman vérifie ensuite ses paquets par signature.
Pour Debian, l'équivalent est fourni par APT/dpkg (signatures du dépôt,
`Release.gpg`/`InRelease`) — **mais seulement si le rootfs livré est construit
avec un `sources.list` pointant sur les dépôts officiels signés** et que
l'extraction initiale fait confiance à l'instantané téléchargé. Il faut donc,
en phase 1, épingler le SHA-256 du tarball Debian dans le code (ou livrer le
rootfs dans l'APK / un asset signé) et vérifier **avant** extraction, puis
laisser APT vérifier les mises à jour. Voir `ROOTFS-DESIGN.md` §5 et
`SECURITY.md` S-01/S-02. Risque : **élevé** (c'est le vecteur d'installation
initiale). Test : tarball corrompu/modifié → refus explicite, aucun
`debian/` à moitié extrait, reprise possible.

> Aucune migration d'un rootfs Arch existant n'est envisagée (demande
> explicite : « aucun écrasement des environnements Arch déjà installés »).
> Le nouveau dossier (`files/debian`, O-02) et un journal distinct
> garantissent la coexistence ; l'utilisateur choisit, l'app ne convertit pas.

### 5.2 Lancement PRoot : commande, binds, environnement

Fichier : `linux/Proot.kt` (295 lignes, lu intégralement).

Commande construite `command()` (l.181-227) :

```
libproot.so [--kill-on-exit] --link2symlink -0 -r <rootfs>
  [-b <procShim.host>:/proc/<f>]…          (fichiers /proc masqués, §5.4)
  -b /dev -b /proc -b <files/sys>:/sys -b /sys/devices/system/cpu
  [-b /system/fonts/NotoSansCJK…:/usr/share/fonts/android/…]   (si présente)
  [-b <host>:<guest>]…  (binds fixes + binds données + bind stockage)
  -w /root /usr/bin/env -i HOME=/root USER=root LANG=C.UTF-8 TZ=… TERM=xterm-256color
    PATH=/usr/local/sbin:/usr/local/bin:/usr/bin:/usr/sbin:/root/.local/bin:/root/.local/share/mise/shims
    MISE_NPM_PACKAGE_MANAGER=npm DISABLE_AUTOUPDATER=1 OPENCODE_DISABLE_AUTOUPDATE=1
    GROK_DISABLE_AUTOUPDATER=1 BROWSER=xdg-open EDITOR=omarchy-edit VISUAL=omarchy-edit
    XDG_RUNTIME_DIR=/run/user/0 DBUS_SESSION_BUS_ADDRESS=unix:path=/run/user/0/bus
    WAYLAND_DISPLAY=wayland-0 XDG_SESSION_TYPE=wayland GDK_BACKEND=wayland
    QT_QPA_PLATFORM=wayland MOZ_ENABLE_WAYLAND=1 SDL_VIDEODRIVER=wayland
    <graphicsEnv> [LD_PRELOAD=/usr/local/lib/libfastpath.so]
    /bin/sh -c <script>
```

Environnement du **processus PRoot** (l.260-275) : `PROOT_LOADER`,
`PROOT_TMP_DIR=<files/tmp>`, `LD_LIBRARY_PATH=nativeLibraryDir`,
`PROOT_L2S_DIR=<rootfs>/var/lib/proot/l2s` (canonicalisé), et si le pinning
CPU est désactivé `PROOT_HOME_CPU=off`, `PROOT_FASTPATH=off`.

Binds (l.66-86) : `/tmp`→`files/tmp`, `/dev/shm`→`files/tmp`,
`/run/user/0`→`files/xdg`, puis les **données launcher hors rootfs**
(`Storage/LauncherData.kt:18-29`) : `~/.local/share/omarchy`,
`~/.config/omalauncher/{widgets,style,home}`, `~/.config/omarchy/{themes,backgrounds}`,
et optionnellement `/sdcard` (`PhoneStorage`, dossier choisi par l'utilisateur,
jamais tout le stockage). `prepare()` (l.120-149) crée les points de montage,
purge `/tmp` (déplacement + suppression async), supprime le `db.lck` pacman
et les entrées pacman inachevées, le leurre `bwrap` vide et le shim résiduel.
`guestFile()`/`hostFile()`/`guestPath()` (l.89-117) traduisent les chemins
guest↔host en refusant toute sortie du guest visible (anti-traversal).

**Distribution-indépendant** à 95 % : binds, env Wayland/D-Bus, `-0`
(faux root uid 0), `--link2symlink`, `--kill-on-exit`. Points à adapter :

- `PATH` inclut `/usr/sbin` (bien pour Debian : `sshd`, `dpkg` sont là) et
  les shims `mise` — à conserver (mise reste l'installeur des agents, §5.5).
- `prepare()`/`releasePacman()` (l.132, 151-154) : remplacer la reprise
  pacman par la reprise dpkg (verrou `/var/lib/dpkg/lock*` — sous PRoot le
  verrou est tenu par le processus, pas par le fichier ; supprimer un
  `lock` résiduel est sûr, nettoyer les entrées `var/lib/dpkg/info/*.list`
  orphelines ne l'est pas sans `dpkg --configure -a`). Voir O-07.
- Le leurre `/sys` (l.36, 143) et `ProcShim` sont indépendants de la
  distribution mais **à revalider sous Debian** : des outils Debian
  (`btop`, `inxi`, `fastfetch`) lisent d'autres fichiers `/proc`/`/sys`
  que leurs équivalents Arch. Planifié phase 4.
- `USER=root`, `HOME=/root` : le guest **est** root au sens PRoot (-0).
  Toute la chaîne Debup/APT est pensée pour cet utilisateur (§AUDIT-DEBUP).
  Risque inversé classique : sous PRoot « root » ne voit pas les fichiers
  de l'app Android hors binds — `GuestFs` l'applique déjà.

Processus : `process()` (l.255-275) refuse si `stopped` ; `killAll()`
(l.236-245) tue PRoot **et** ses tracees (exe = `libproot-loader.so`) ;
`--kill-on-exit` tue les enfants sauf pour `launchApp` (apps dont le
lanceur ne fait que démarrer le vrai programme : VS Code `code`).

Patches PRoot (`patches/proot/`, build `scripts/fetch-proot.sh:20-25,46-49`) :

| Patch | Rôle | Lien Debian |
|---|---|---|
| `0002-pin-syscall-heavy-tracees` | Épingle traceur+tracees sur le gros cœur (stat 250 µs → 30 µs) ; masque l'affinité au guest | Aucun — à conserver tel quel |
| `0003-fast-lane…` + `fastpath/fastpath.c` | `LD_PRELOAD` répond stat/access/readlink/open(fstat…) sans arrêt ptrace, pour chemins intra-rootfs ; état partagé via fichier `.fastpath` | **Point de vigilance** : la fastpath suppose des chemins glibc/Linux standards ; Debian = glibc aussi. À re-bench sous Debian (les gains « pacman -Qk 4,4× » du README bench deviendront « dpkg -l »). Risque moyen, pas bloquant |
| `0004-link2symlink-shared-directory` | Stocke les fichiers derrière hardlinks dans `PROOT_L2S_DIR` par n° d'inode | Critique pour dpkg/APT (qui utilisent des hardlinks pour les alternatives) et npm/pnpm — conserver, tester `update-alternatives` sous PRoot |
| `0007-kill-tracees-when-proot-is-killed` | `PTRACE_O_EXITKILL` | Conserver |

### 5.3 Bootstrap : étapes d'initialisation et de migration

Fichier : `linux/Bootstrap.kt:155-184` (liste ordonnée, journalisée dans
`files/rootfs-steps.json` via `upgrade/StepJournal.kt:12-49` ; un nouvel id
= rejoué sur les installs existantes, c'est **le** mécanisme de migration).

| Id (ligne) | Réseau | Effet actuel (Arch) | Équivalent Debian (phase 1) |
|---|---|---|---|
| `rootfs` (157) | oui | download+extract §5.1 | tarball Debian épinglé §5.1 + extraction |
| `etc-2` / `configure()` (158, 513-531) | non | `resolv.conf` (via LinuxDns), `hosts`, `locale.conf` (`LANG=C.UTF-8`), `pacman.d/mirrorlist` (Mirrors), `pacman.conf` : retire `DownloadUser/CheckSpace`, ajoute `DisableSandbox DisableDownloadTimeout NoExtract=firmware/modules` | `resolv.conf`/`hosts`/`locale.conf` inchangés ; **pas** de mirrorlist pacman : `sources.list.d/` Debian officiel HTTPS (voir ROOTFS-DESIGN §4) ; **pas** de `DisableSandbox` pacman, mais `APT::Sandbox::User "root"` + `DPkg::Options` adaptés PRoot (voir §5.6) |
| `forks-1`/`checkForks` (159, 597-612) | non | `echo forks \| cat` sous timeout 30 s ; échoue proprement sur kernels 4.14 freezer cassés (#105) | **Inchangé** — test déjà distribution-indépendant |
| `machine-id-1` (162, 537-540) | non | Remplit `/etc/machine-id` vide (D-Bus le refuse) | Inchangé (Debian `dbus`/`systemd` le remplirait au boot, qui n'existe pas) |
| `keyring-1` (163-165) | non | `pacman-key --init && --populate archlinuxarm` | Supprimé : clés Debian livrées dans le rootfs (`/etc/apt/trusted.gpg.d/`, `debian-archive-keyring`) et vérifiées par `apt update` |
| `no-kernel-1` (167-169) | non | `pacman -Rdd linux-aarch64 linux-firmware*` (l'image ALARM contient noyau+firmware ~1 Gio inutilisables) | Sans objet : le rootfs Debian de conception (§ROOTFS-DESIGN) n'inclut ni noyau ni firmware |
| `packages-2` (170-180) | oui | `pacmanInstall(PACKAGES, refresh=true)` avec rotation miroir sur échec download (l.173-177) | `apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends <liste Debian>` (table §7) + vérification `dpkg --audit` |
| `opencode-npm-options-1` (181, 542-548) | non | Retire `allow_builds` du config mise global OpenCode | Inchangé (concerne mise, pas la distribution) |
| `keymap-1`/`compileKeymap` (182, 550-557) | non | `xkbcli compile-keymap --layout us` (Arch : `/usr/lib/xkbcommon/xkbcli-compile-keymap` en repli) → `files/keymap.xkb` | Debian : `/usr/bin/xkbcli` du paquet `libxkbcommon-tools` (vérifié trixie) ; le repli Arch devient inutile mais inoffensif s'il est gardé conditionnel |
| `cliamp-<ver>` (183, 563-590) | oui | Binaire cliamp arm64 GitHub, SHA-256 épinglé, streamé+hashé | Inchangé en principe (binaire glibc autonome) ; à re-vérifier sous glibc Debian 2.41 (forward-compat OK en principe) + `dpkg-deb` n'est pas un `.deb`, l'install manuelle reste |

`setup()` (l.281-297) enchaîne les étapes non faites, puis installe les
agents choisis (`installAgents`, l.341-355, failures non bloquantes par
agent), puis `journal.completeSetup()`. `update()` (l.299-308) : les étapes
offline en attente tournent **avant** le démarrage de Linux, les réseau en
arrière-plan (`runBacklog`, l.314-339, sous `pacman.lock`). Annulation
possible tant que setup incomplet (`cancel()` l.240-245 → `remove()`).

**Reprise après installation interrompue** : download resumable (§5.1),
étapes idempotentes journalisées, `remove()` propre. Pour Debian, le point
sensible est dpkg interrompu : `apt-get install -f` / `dpkg --configure -a`
au démarrage suivant si `dpkg --audit` non vide — à concevoir en phase 1
(O-07), car un maintainer script tué à mi-chemin laisse le même état
qu'un pacman tué (cf. `Pacman.dropUnfinished`, `Pacman.kt:168-182`).

### 5.4 Services guest démarrés par le launcher (pas de systemd)

Le guest n'a pas d'init : le launcher lance/supervise les démons.

- **Session bus D-Bus** : `linux/SessionBus.kt:36-53` supervise
  `dbus-daemon --session --address=unix:path=/run/user/0/bus --nofork`
  avec backoff exponentiel (1 s → 60 s). Dépend de `dbus-daemon` Debian
  (vérifié trixie 1.16.2). Sans systemd, pas de *activation* système —
  inchangé.
- **PulseAudio** : `linux/AudioBridge.kt:85-101` supervise
  `pulseaudio -n -F /tmp/pulse.pa --disable-shm=yes` ; config générée
  (l.28-34) `module-native-protocol-unix` + `module-pipe-sink` vers FIFO
  `/run/user/0/audio.fifo` copiée dans un `AudioTrack` Android 48 kHz.
  Même approche sous Debian (pulseaudio 17.0 trixie vérifié). **Pas de
  PipeWire** dans la conception : ce serait un changement de comportement.
- **sshd du ComputerLink** : `linux/ComputerLink.kt:955-964` (script START) :
  crée l'utilisateur système `omalink` (`useradd -r`), génère la clé hôte,
  lance `setpriv --reuid=omalink … sshd -D -e -f <config>` restreint aux
  réseaux locaux/VPN (config l.914-953). Sous Debian : `openssh-server`
  (10.0p1 trixie, vérifié), `sshd` en `/usr/sbin/sshd` (déjà dans `PATH`,
  `Proot.kt:204`), séparation de privilèges exigeant un répertoire
  `/run/sshd` — à créer au bind `/run/user/0` ou dans le rootfs (O-14).
  Le message d'erreur « pacman -S openssh » (l.959) devient « dbp install
  openssh-server » au passage (chaîne visible agent).
- **Wayland** lui-même (§6) et les **bridges FIFO** (§5.7).

Aucun appel `systemctl` dans le code guest hors commentaires
(`SessionBus.kt:11-17` explique justement l'absence de login systemd).
Le rootfs Debian doit donc être construit **sans dépendance fonctionnelle
à systemd** : paquets dont les maintainer scripts appellent `systemctl`
en `postinst` échoueront ou dégraderont sous PRoot — voir §5.6 et
`ROOTFS-DESIGN.md` §7 (policy-rc.d, masquage des services, `invoke-rc.d`).

### 5.5 Paquets de base, agents IA, mise

**Paquets de base** : `Bootstrap.kt:59-67` (`PACKAGES`, 30 noms Arch).
Équivalences Debian 13 **vérifiées dans l'index officiel trixie arm64**
(détail dans `ROOTFS-DESIGN.md` §6) — résumé des écarts :

- `ttf-dejavu` → `fonts-dejavu-core` ; `ttf-jetbrains-mono` →
  `fonts-jetbrains-mono` ; `bat`→`bat` (trixie a renommé le binaire ;
  vérifier que `bat` et non `batcat` est bien fourni), `fd` → `fd-find`
  (binaire `fdfind`), `inetutils` → `hostname` (le paquet `inetutils`
  n'existe pas tel quel en Debian), `pulseaudio-alsa` →
  `libasound2-plugins` (+ `.asoundrc` à écrire ? aujourd'hui rien ne
  configure ALSA→Pulse côté guest : les apps ALSA directes sont muettes,
  comportement à conserver ou à corriger explicitement — O-11).
- `ttf-nerd-fonts-symbols-mono` : **absent de trixie** (`fonts-nerd-symbols`
  n'existe qu'en sid). Le rendu terminal utilise fontconfig en repli ;
  le launcher embarque déjà un sous-ensemble `nerd_symbols.ttf`
  (`res/font/`, THIRD_PARTY) pour son UI. Décision phase 1 : soit livrer ce
  fichier dans le guest via ManagedFiles (comme les icônes), soit omettre
  le paquet (glyphes manquants dans foot). Marqué BLOCKED mineur, pas
  bloquant pour le boot.
- `dua-cli` : **absent de trixie arm64** (aucune entrée dans l'index).
  Alternatives : omission (perte fonctionnelle mineure, à assumer) ou
  installation via Debup depuis GitHub si une release `.deb` arm64 existe
  (à vérifier en phase 3, ne pas supposer).
- `starship`, `gum`, `eza`, `fastfetch`, `btop`, `foot`, `tealdeer`,
  `inxi`, `micro`, `neovim`… existent tous en trixie arm64 (versions
  relevées dans ROOTFS-DESIGN). `gh` (github-cli, utilisé par les prompts
  agents, `WidgetPrompts.kt:108`) existe sous le nom `gh`.

**Agents IA** : `linux/Agents.kt` (363 lignes). 21 agents déclarés
(l.63-137), installés **via `mise`** (`curl https://mise.run | sh` puis
`mise use -g <pkg>`, l.278-284 ; `pkg` = specs mise : `npm:…`, `github:…`,
`http:…[manifest…]`, ou nom nu), sauf Hermes (installeur propre l.82-99).
`AgentStore` (l.228-363) : détection par présence des shims
`~/.local/share/mise/shims` (l.233-243), verrou mutex dédié (l.296),
`mise prune`/cleanup (l.153-162), scripts `OwnInstaller` pour Hermes,
config Codex système (`/etc/codex/config.toml`, l.334-343 : désactive le
daemon et le sandbox — le sandbox Codex ne peut pas fonctionner sous
PRoot, cf. commentaire l.326-332), entrées `.desktop` générées
(l.318-323). `agentInvocation()` (l.202-226) adapte la syntaxe de prompt
par agent (plan mode, `--yolo`, stdin pour Amp…).

**Verdict** : mise est **agnostique de la distribution** (binaire autonome
glibc, installe des outils dans `~/.local`). Sous Debian, la seule
différence est la disponibilité de `glibc`/`libstdc++` (couvertes par le
socle) et des dépendances natives des agents (nodejs pour npm :
`mise use -g node@lts` quand `agent.node`, l.282 — inchangé). **Aucune
réécriture nécessaire** ; seuls les tests `AgentsTest` et les scripts de
`SystemUpdates` (qui appellent `mise outdated/upgrade`) doivent être
revalidés. Risque : moyen-faible. Le seul couplage Arch est rhétorique
(commentaires « as Omarchy does ») et le `PATH` de `Proot.kt:204-208`
(commentaire npm+hardlinks).

### 5.6 pacman sous PRoot : pourquoi et ce que dpkg change

Le code touche pacman par : `Pacman.kt` (183 l. : search `pacman -Ss`,
install `pacman -Syu --needed`, remove `-Rns`, liste des installés en
lisant `var/lib/pacman/local/*/desc` directement, `core` = PACKAGES+base),
`install.sh` AUR (`assets/aur/install.sh:11` `pacman -Syu`), `yay` shim,
`SystemUpdates.CHECK_SCRIPT` (l.153-168 : copie privée des bases sync dans
`/tmp` + `pacman -Qu`), `Bootstrap.configure` (`DisableSandbox`,
`DownloadUser` retiré — pacman perd ses privilèges et Landlock sous PRoot,
commentaire l.522-523).

Sous Debian/APT, les équivalences structurelles **diffèrent** :

- Pas de « partial upgrade » à interdire de la même façon : `apt-get
  install` ne casse pas le système si les listes sont anciennes, mais
  installer depuis des listes incohérentes échoue proprement. La règle
  « toujours -Sy » devient « `apt-get update` avant transaction, ou listes
  de moins de X » — à décider (Debup fait déjà `apt update` dans
  `check_updates`, voir AUDIT-DEBUP).
- **Sandbox APT** (`_apt` user + seccomp) : exactement le problème que
  `DisableSandbox` résolvait côté pacman. Équivalent Debian :
  `APT::Sandbox::User "root";` dans `apt.conf.d/` du guest. Sans ça,
  `apt-get update/install` échoue sous PRoot (cannot drop privileges).
  Le script mesa le fait déjà pour son chroot Ubuntu
  (`scripts/mesa/build-aarch64.sh:73-74`) — preuve de concept interne.
- **Maintainer scripts** : c'est **le** risque n°1 de la migration.
  Beaucoup de paquets Debian appellent `systemctl`/`invoke-rc.d`/
  `service` en postinst, ou créent des utilisateurs (`adduser`/`useradd`
  système), ou utilisent debconf. Sous PRoot : pas de systemd, mais
  `adduser` fonctionne (fichiers), `systemctl` échoue (pas de PID 1
  systemd) → postinst en échec → paquet « half-configured », `apt` bloqué
  jusqu'à `dpkg --configure -a`. Mitigations de conception (ROOTFS §7) :
  `policy-rc.d` exit 101, `DEBIAN_FRONTEND=noninteractive`, masquer
  `systemctl` par un shim qui réussit en no-op ? **Non** — ne pas
  falsifier silencieusement (demande explicite) : préférer des paquets
  dont les scripts tolèrent l'absence de systemd (vrai pour la majorité
  en trixie : ils testent `/run/systemd/system`), et documenter/script
  de rattrapage `dpkg --configure -a` après install interrompue.
- **Hardlinks/fakeroot** : pacman/AUR avaient besoin du shim fakeroot
  (`assets/aur/fakeroot`) car makepkg refuse root et parle SysV IPC.
  dpkg n'a pas ce problème (il tourne en root et PRoot -0 lui suffit).
  En revanche `dpkg-deb --build --root-owner-group` (utilisé par l'installeur
  Debup option 3) doit fonctionner sous PRoot — à tester.
- **Vérification** : pacman vérifie les signatures PGP des dépôts ;
  APT vérifie `InRelease`/`Release.gpg` idem. Aucune perte.
- Lecture des installés : `/var/lib/dpkg/status` (fichier unique parsable)
  remplace le scan de répertoires `local/*/desc` — plus simple, mais le
  format change (« explicit » = champ `Status: install ok installed` ;
  « installé comme dépendance » n'a pas d'équivalent `REASON` : APT
  tracks via `apt-mark showmanual`). Le concept `core` (paquets non
  supprimables dans l'UI, `Pacman.kt:38`, `PackagesScreen.kt:85,125`)
  doit être redéfini : base Debian + PACKAGES Debian + `debup` lui-même.

### 5.7 Communication Android ↔ guest

Tous indépendants de la distribution, à conserver tels quels :

- **Wayland** : socket Unix `/run/user/0/wayland-0` (bind XDG), serveur
  Kotlin §6. Le guest n'a qu'à parler le protocole.
- **PhoneBridge** (`linux/PhoneBridge.kt:56-346`) : fichiers `.req/.ack/.done`
  NUL-séparés dans le runtime dir, observés par `FileObserver` ; commandes
  `location calendar battery share version notify airpods folders ls get put
  pick link devices` (l.312) répondues en JSON ou `usage:/denied:/error:`
  mappés en exit codes 2/3/1 par le script guest `assets/omalauncher.sh`
  (installé en `/usr/local/bin/omalauncher` + alias `phone`). Ne demande
  jamais de permission. Aucun couplage Arch.
- **OpenBridge** (`linux/OpenBridge.kt:33-133`) : FIFO `open.fifo` ;
  shims `xdg-open`, `x-www-browser`, `omarchy-files`, `omarchy-voice`,
  `omarchy-edit` écrits en `/usr/local/bin` (ManagedFiles, Owned).
  `xdg-open` Debian du paquet `xdg-utils` serait **court-circuité** par
  `/usr/local/bin` en tête de PATH — comportement voulu, à conserver
  (sinon les logins OAuth des agents ne rouvrent pas le navigateur Android).
- **AudioBridge** : §5.4.
- **GuestFs** (`linux/GuestFs.kt`) : résolution/normalisation des chemins
  guest depuis l'hôte (suivi de liens intra-guest, refus des sorties) —
  utilisée par PhoneBridge `share/get`, Files, etc. Indépendante.
- **ComputerLink/DeviceSync** (`ComputerLink.kt` 966 l., `DeviceSync.kt`
  325 l.) : SSH + NSD/mDNS + sync de widgets entre appareils. Seul le
  démarrage sshd a un couplage distribution (§5.4).
- **Terminal** : deux voies — `foot` guest (paquet Debian `foot`, §7) lancé
  comme app Wayland, ou terminal intégré Android (pty + libghostty-vt,
  `terminal/`, `cpp/pty.c`/`vt.c`) qui exécute dans le guest via
  `Proot.ptyCommand` (`Proot.kt:277-280`). La voie intégrée est
  indépendante de la distribution ; la voie foot dépend de la présence du
  paquet et de son rendu fontconfig.

### 5.8 Découverte des applications Linux (`.desktop`)

- `linux/LinuxApps.kt:23-51` : scan de `~/.local/share/applications` (user,
  prioritaire) puis `/usr/share/applications`, dédup par nom de fichier
  (règle XDG), parse minimal : `[Desktop Entry]`, `Type=Application`, rejet
  `NoDisplay/Hidden`, strip des codes `%f %u…` (l.20,49), champs `Name`,
  `Exec`, `Terminal`, `StartupWMClass`, `Icon`.
- `linux/LinuxAppCatalog.kt:38-80` : rafraîchissement sur `refreshApps()`,
  résolution d'icônes `resolveLinuxIcon` (hicolor 256→48, pixmaps, svg —
  `LinuxApps.kt:55-70`), décodage+masque asynchrones.
- `linux/DefaultApps.kt:26-55` : entrées curées/override (Terminal=foot
  mais `Terminal=false` pour passer par le terminal intégré, Files,
  Editor=micro, Voice, Cliamp) + masquages (`avahi-discover`, `nvim`…)
  et flags root Chromium/VS Code (`--no-sandbox`, fichiers
  `chromium-flags.conf`/`code-flags.conf`, l.44-48 — **spécifiques Arch/AUR** :
  le wrapper Debian de Chromium lit aussi un flags file mais son chemin et
  son contenu par défaut diffèrent ; à revalider en phase 4, risque moyen).
- Lancement : `Runtime.launch()` (`Runtime.kt:633-645`) route vers
  Files/Editor/Voice/terminal intégré, dédup single-instance par
  `app_id`/`StartupWMClass`/titre, sinon `proot.run("exec …", keepChildren=true)`.

**Verdict** : le mécanisme est **déjà standard XDG** — Debian s'y branche
sans changement de structure. Seuls points d'attention : (1) les entrées
Debian utilisent souvent `Exec=… %U` avec des wrappers (`/usr/bin/chromium`
lit bien les flags), (2) le parse ne gère ni `TryExec`, ni `OnlyShowIn/
NotShowIn`, ni les locales `Name[fr]` — inchangé, hors périmètre, mais à
noter car les `.desktop` Debian sont plus riches en ces clés (elles seront
simplement ignorées, comme aujourd'hui).

### 5.9 Thèmes Omarchy côté guest

`theme/GuestThemeConfig.kt` (251 l.) : rend `~/.local/state/omarchy/current/theme`
(modèle Omarchy), copie les thèmes Claude/Pi, sème (Managed.Seeded)
`.bashrc`, config foot/btop/fastfetch/starship/tmux, couleurs GTK
(`gtk-3.0/4.0 settings.ini+gtk.css`, l.99-111), script shim
`/usr/local/bin/btop` (l.181-194, suppose `/usr/bin/btop` — vrai en Debian),
`BASHRC` (l.206-212) qui source `$OMARCHY_PATH/default/bash/rc` : ce fichier
fait partie du dépôt Omarchy téléchargé par `ThemeStore` (pins
`OMARCHY_REF`/`BACKGROUNDS_REF`, `ThemeStore.kt:471-473`), **pas** du
rootfs. `guestFastfetch` (l.242-251) réécrit la config fastfetch Omarchy
en retirant les commandes `omarchy-*` absentes du guest et en utilisant
`/var/log/pacman.log` pour la date d'installation (l.234-235) — sous Debian,
devient `/var/log/dpkg.log` (O-15, cosmétique).

**Verdict** : indépendant de la distribution à 90 %. Le seul couplage fort
est documentaire : `BASHRC` suppose bash + le dépôt Omarchy bindé
(`LauncherData.omarchyDir`, bind `Proot.kt:68`) — vérifié compatible Debian
(bash est dans minbase).

## 6. Wayland, rendu, GPU

### 6.1 Compositeur Wayland Kotlin + JNI (distribution-indépendant)

- Serveur : `wayland/WaylandServer.kt:36-48` expose **10 globaux** :
  `wl_compositor(4)`, `wl_subcompositor`, `wl_shm(1)`, `wl_output(3)`,
  `wl_seat(5)`, `wl_data_device_manager(3)`, `xdg_wm_base(3)`,
  `zxdg_decoration_manager_v1`, `zwp_text_input_manager_v3`,
  `org_kde_kwin_server_decoration_manager`. Implémentations :
  `Compositor.kt` (515 l. : surfaces, shm pools/buffers, damage),
  `XdgShell.kt` (374 l.), `Seat.kt`/`Input.kt`/`Keys.kt`/`Keymap.kt`,
  `Clipboard.kt` (340 l.), `TextInput.kt`, `Client.kt` (320 l. : boucle
  de lecture, fd passing), `Wire.kt` (139 l. : parsing du protocole).
- JNI : `cpp/wlbridge.c` (15 Kio) — `listen/accept/recv/send` sur socket
  Unix avec `SCM_RIGHTS`, `mmap` des shm, garde SIGBUS, **pixel stores**
  par surface et compositing dans la `ANativeWindow` de la fenêtre
  (`storeCopy`/`windowBlit`, swizzle ARGB→RGBA). `WaylandServer` plafonne
  à 256 clients (l.16, 85-88).
- Rendu : `WindowRenderer.kt` (252 l.) par fenêtre, thread dédié, vsync,
  copie des seuls rectangles endommagés, buffers en rotation
  (`BufferDamage.kt`). Fenêtres cachées sans frame callbacks.
- Fenêtrage Android : `ui/WindowManager.kt` (handles préfixés par session
  pour éviter les collisions Recents après restart, l.42-48),
  `Runtime.openWindowTask` (`Runtime.kt:260-278`) lance une activité
  `FLAG_ACTIVITY_NEW_DOCUMENT|MULTIPLE_TASK` par fenêtre — alias manifest
  par agent pour l'icône/label Recents corrects, `TerminalWindow`/
  `BtopWindow` spécialisés.
- Clavier : keymap compilée par le guest (§5.3), `xkbcommon` côté client
  via les paquets guest ; texte via `zwp_text_input_v3`.

**Aucun couplage Arch dans ce code.** L'exigence Debian est uniquement côté
clients : les applis GTK/Qt/foot Debian doivent parler `wl_shm` (elles le
font toutes nativement) et `xdg_wm_base`. Les apps X11-under-XWayland sont
hors périmètre (pas de XWayland dans le guest actuel non plus).

### 6.2 GPU : le seul vrai couplage bas-niveau

Fichiers : `linux/Gpu.kt` (161 l.), `linux/GpuDrivers.kt` (283 l.),
`scripts/mesa/` (0001/0002 patches + `build-aarch64.sh`),
`app/src/main/assets/mesa-zink/mesa-zink.tar.xz` (3,87 Mio, Mesa 26.2.4
patché), tests `GpuTest.kt`.

Mécanisme actuel (opt-in, settings › Linux, `Gpu.kt:86-103`) :

- Détection : `/dev/mali0` présent → Mali ; `/dev/kgsl-3d0` + modèle
  Adreno ≥600 (`/sys/class/kgsl/kgsl-3d0/gpu_model`) → Turnip
  (`GpuDrivers.kt:80-101`, `Gpu.kt:28-32`).
- Pilote Vulkan : blob épinglé téléchargé et hash-vérifié au runtime —
  PanVK-kbase 26.3.1 (`.so` brut GitHub) pour Mali, ou **paquet Arch**
  `vulkan-freedreno` (Turnip KGSL, lfdevs/mesa-for-android-container)
  dont seul le membre `usr/lib/libvulkan_freedreno.so` est extrait
  (`GpuDrivers.kt:158-174, 254-267`). Installé sous `/usr/local/lib64/`
  + manifeste ICD sous `/usr/local/share/vulkan/icd.d/` (non possédé par
  pacman). `pacmanInstall(mesa, vulkan-icd-loader, vulkan-tools,
  mesa-utils[, spirv-tools, xcb-util-keysyms])` d'abord (l.104, 163, 181-183).
- OpenGL : **zink** forcé via un Mesa patché livré en bundle
  (`/usr/local/omalauncher-mesa`, hors du linker par défaut) +
  `MESA_LOADER_DRIVER_OVERRIDE=zink` (`GpuDrivers.kt:44-49,126-141,185-207`).
  Le patch 0001 empêche Mesa d'abandonner zink quand l'init Wayland DRM
  échoue (le compositeur n'offre que `wl_shm`) ; le patch 0002 corrige
  zink acquire-swapchain. Le bundle est **construit pour aarch64 glibc**
  par `scripts/mesa/build-aarch64.sh` sous QEMU sur une base Ubuntu 24.04
  arm64 (apt dans le script, l.81-82 — c'est un script de build hôte, pas guest).
- Garde-fou : `probeScript` (l.209-222) lance `vulkaninfo` (doit trouver
  `DRIVER_ID_MESA_PANVK`/`TURNIP`) et `eglinfo` (renderer zink) ; en cas
  d'échec, le manifest ICD est retiré et le guest retombe en software
  (`SOFTWARE_ENV` : `LIBGL_ALWAYS_SOFTWARE=1` + lavapipe seul,
  `GpuDrivers.kt:74-78`). Recheck après chaque mise à jour système et
  à chaque changement de fingerprint Android (`Gpu.kt:50-84`).
- Les frames restent des buffers `wl_shm` (`MESA_VK_WSI_DEBUG=sw`) dans
  les deux modes : **le compositeur ne change pas**.

**Adaptation Debian** (détail §ARCHITECTURE) :

1. `mesa`, `vulkan-icd-loader`, `vulkan-tools`, `mesa-utils` → Debian
   `mesa-vulkan-drivers` (25.0.7 trixie), `libvulkan1`, `vulkan-tools`,
   `mesa-utils` (9.0.0), `spirv-tools`, `libxcb-keysyms1` — tous vérifiés
   dans l'index trixie arm64. Le bundle zink Mesa 26.2.4 (glibc 2.39 à la
   construction) doit tourner sur glibc 2.41 Debian (compatibilité
   ascendante glibc) ; **à prouver par la probe**, qui est précisément le
   filet existant. Si la probe échoue sur Debian, le repli software garde
   le système utilisable — pas de régression silencieuse.
2. Lavapipe : Arch `vulkan-swrast` → Debian `mesa-vulkan-drivers` fournit
   `lvp_icd.json` mais le **chemin change** (multiarch
   `/usr/lib/aarch64-linux-gnu/libvulkan_lvp.so`, manifeste
   `/usr/share/vulkan/icd.d/lvp_icd.x86_64.json`→ nom selon arch).
   `LAVAPIPE_ICD` (`GpuDrivers.kt:66`) est une constante à rendre
   résolue au runtime (glob dans le guest) plutôt qu'un littéral Arch.
3. Le blob Turnip (`.so` extrait d'un `.pkg.tar.xz`) est un artefact
   glibc brut : extraction et installation inchangées ; ses dépendances
   (`libSPIRV-Tools.so`, `libxcb-keysyms.so.1`) existent en Debian sous
   les mêmes sonames (à confirmer par `ldd` en phase 4 — ne pas supposer).
4. Alternative écartée pour l'instant : reconstruire le bundle Mesa
   contre trixie. Le bundle actuel est épinglé par SHA-256 des deux côtés
   (tar + libEGL) ; le changer exige de rebuilder et re-épingler — phase 4
   seulement si la probe échoue. Risque : **élevé** (c'est le point le plus
   fragile de la migration, et le filet software existe).

## 7. Widgets OWL et dépendances paquets

- Langage : module `:owl` (`owl/src/main/kotlin/dev/omalauncher/widgets/lang/`,
  `Compiler.LEVEL = 32`, `Compiler.kt:16`). Compilation, schéma, nœuds,
  builtins, store (`market/`) : **indépendants de la distribution**.
- Dépendances : `requires { pacman: ["jq", …] }` validé contre
  `MANAGERS = mapOf("pacman" to Regex("[a-z0-9@_+][a-z0-9@._+-]*"))`
  (`Schema.kt:225`, `Compiler.kt:848-853`). `WidgetEngine.kt:1009-1042`
  collecte les paquets manquants (via `DependencyCheck.script` =
  `pacman -T`, `widgets/DependencyCheck.kt:11-18`) et les installe par
  `pacmanInstall` sous `pacman.lock`. Les prompts des agents sur le téléphone
  disent aux widgets d'installer via pacman (`WidgetPrompts.kt:10`,
  `WidgetEngine.kt:1130-1131`).
- Widgets embarqués : `assets/widgets/*.owl` (dont `20-fetch.owl` qui
  affiche le texte « arch linux arm adds a terminal, agents and pacman »),
  exemples `assets/widgets/examples/*.owl` (95-updates.owl lance un check
  pacman manuel).

**Adaptation** : ajouter `"deb"` (ou renommer conceptuellement) à `MANAGERS`
implique un **bump de `Compiler.LEVEL`** (règle du dépôt : toute addition
dépendable bump la level si elle est déjà livrée) + mise à jour de
`SINCE`/`docs/versions.md`/docs embarquées, et le support de l'ancien
`pacman:` dans les widgets existants (installés depuis le store Amont !)
— les widgets du store SimonSchubert déclarent `pacman:` avec des noms
Arch (`ttf-…`, `fd`, `bat`…). Sous Debian, ces noms ne résoudront pas tous.
Stratégie à décider en phase 2 (voir ARCHITECTURE §6) : table de traduction
Arch→Debian pour les `requires` connus + `deb:` pour les nouveaux widgets,
sans casser les anciens (qui afficheront « paquet introuvable » plutôt
qu'un crash). Risque : moyen, **c'est le point de compatibilité widget le
plus visible**.

## 8. Mises à jour : les 4 mécanismes + mises à jour système

Documenté dans `docs/ARCHITECTURE.md:213-274` du dépôt, vérifié dans le code :

1. **Rootfs steps** (`Bootstrap` + `StepJournal`, §5.3) : nouvel id = rejoué.
2. **ManagedFiles** (`upgrade/ManagedFiles.kt:52-134`) : fichiers `Owned`
   (toujours réécrits : shims AUR, `omalauncher`, `xdg-open`…) ou `Seeded`
   (défauts éditables : `.desktop` curées, thèmes…) avec hash dans
   `files/managed.json` (guest) / `launcher-managed.json` (app). Sync à
   chaque démarrage si Linux installé (`Runtime.kt:162-180` liste les
   fournisseurs).
3. **Versioned** (`upgrade/Versioned.kt`) : JSON préfixé `{"v":N,"data":…}`
   avec migrations par pas ; utilisé par `StepJournal`, manifests,
   `updates.json` (`SystemUpdates` v1, `SystemUpdates.kt:143-144`).
4. **OWL `Compiler.LEVEL`** (§7).

Mises à jour **système guest** (`linux/SystemUpdates.kt`, 180 l.) :
`check()` toutes les 6 h + retry 15 min, via `CHECK_SCRIPT` sur **copie
privée** des bases pacman dans `/tmp` (`pacman -Sy --dbpath …` + `-Qu`) et
`mise outdated --json` ; `updateAll()` = `pacman -Syyu` + `mise upgrade`
(l.175-178), jamais automatique. Point d'UI : pastille sur le gear des
settings (`ui/settings/SettingsScreen.kt:267`), écran d'updates.

**Adaptation Debian** :

- Étapes/journal/managed/versioned : inchangés (c'est *le* chemin de
  migration d'un rootfs Debian existant vers les suivantes versions).
- `CHECK_SCRIPT` : sous Debian la copie privée n'a pas de sens de la même
  façon — `apt-get update` écrit les listes partagées. Équivalent sûr :
  `apt-get update` + `apt list --upgradable` (lecture seule après refresh),
  ou `apt-get --simulate dist-upgrade` en parsing. La contrainte à préserver
  est « le check ne verrouille pas le système et ne peut pas laisser un
  upgrade partiel » : `apt-get update` seul satisfait cette contrainte
  (il ne touche pas dpkg). Voir O-09.
- `updateAll` : `debup upgrade` unifie déjà APT + GitHub trackés + peut
  inclure mise ; mais le contrat actuel est « pacman puis mise, un job,
  échec de l'un n'empêche pas le cleanup de l'autre » (l.176-178).
  Décision phase 3 : soit garder deux jobs séparés (apt via Debup/`apt-get`,
  mise via l'existant), soit déléguer à `dbp upgrade` + bloc mise séparé.
  Ne pas fusionner aveuglément : `dbp upgrade` fait un `dist-upgrade`
  avec refus de suppressions (voir AUDIT-DEBUP §4) — comportement à
  comparer explicitement à `pacman -Syu`.

**Sauvegarde/restauration** : Android Auto Backup exclut le rootfs (§4) ;
`Bootstrap.remove()` préserve les données launcher bindées (thèmes, widgets,
style) — le fork doit conserver exactement cette propriété avec `files/debian`.

## 9. Références Arch : inventaire complet et classification

Comptage scripté sur `app/src/main` (kotlin+xml+sh+owl+md), commit `f63c532` :

| Motif | Lignes | Où |
|---|---|---|
| `pacman` (toutes formes) | 271 | dont ~150 dans les 17 locales `values-*/strings_linux.xml` (mêmes clés traduites) ; cœur code : `Pacman.kt`, `Shell.kt:18-24`, `Bootstrap.kt`, `SystemUpdates.kt`, `WidgetEngine.kt:1009-1042`, `DependencyCheck.kt`, `ComputerLink.kt:959` |
| `archlinux` (URL, noms) | 39 | `Bootstrap.kt:36-37,164`, `Mirrors.kt:9-30`, `Pacman.kt:38`, `Aur.kt:12`, strings `packages_intro` ×17 locales |
| `yay` / AUR / makepkg | 74 | `assets/aur/*` (yay 34 l., install.sh 16 l., fakeroot 9 l.), `Pacman.managed()` l.131-140, `Aur.kt`, strings |
| `mise` | 72 | `Agents.kt`, `SystemUpdates`, `Proot.kt:204-208`, strings `agents_intro` |
| chemins `var/lib/pacman`, `etc/pacman*` | 5 | `Mirrors.kt:32,34`, `Proot.kt:153`, `Bootstrap.kt:524`, `Pacman.kt:40`, exemple widget 95 |
| `systemd` | 3 mentions | commentaires seulement (`SessionBus`, `WidgetEngine`) — **aucun couplage fonctionnel** |
| `termux` | ~8 | provenance PRoot (`fetch-proot.sh`, licences) — **à conserver** (c'est la source, pas une dépendance runtime) |

Fichiers purement Arch à **supprimer en phase 2** (après équivalent Debup) :
`linux/Mirrors.kt` (127 l. + test), `linux/Aur.kt` (50 l.),
`assets/aur/yay|install.sh|fakeroot`, entrées `managed()` AUR de
`Pacman.kt` (ancien), étapes `keyring-1`/`no-kernel-1`, constantes
`ROOTFS_URL`/`TARBALL` ALARM, `dropUnfinished` pacman (remplacé par reprise
dpkg), `CLEAN_PACMAN_CACHE`, `pacmanInstall()`.

Fichiers à **adapter** (pas supprimer) : `Bootstrap.kt`, `Proot.kt`
(chemin du dossier + `releasePacman`), `Shell.kt` (`pacmanInstall`→`aptInstall`
ou délégation Debup), `Pacman.kt`→ nouveau `DebianPackages.kt` (même rôle,
API adaptée à dpkg/APT/Debup), `SystemUpdates.kt`, `Gpu.kt`/`GpuDrivers.kt`
(constantes chemins/noms), `DefaultApps.kt` (flags Chromium Debian),
`GuestThemeConfig.kt` (dpkg.log), UI `PackagesScreen`/`LinuxScreen` +
strings (toutes locales, via `scripts/add-string.py`), OWL `MANAGERS` +
docs embarquées.

## 10. Problèmes numérotés (O-xx) — résumé actionnable

Chaque item : fichier/lignes, comportement, adaptation, risque, dépendances,
tests de non-régression. Le détail des tests est dans `TEST-MATRIX.md`.

| ID | Fichier:lignes | Problème | Adaptation | Risque |
|---|---|---|---|---|
| O-01 | `Bootstrap.kt:36-37,400-463` | Rootfs téléchargé en HTTP « latest », sans vérification SHA/signature | Tarball Debian épinglé (SHA-256 dans le code) servi en HTTPS ; vérif avant extract ; APT vérifie ensuite les updates | **Élevé** |
| O-02 | `Proot.kt:21`, `Bootstrap.kt:208,260-279`, `backup_rules.xml` | Dossier `files/arch` nommé Arch ; coexistence Arch/Debian | Nouveau `files/debian` + journal `rootfs-steps-debian.json` distincts ; règles backup mises à jour ; jamais de conversion auto | Moyen |
| O-03 | `Bootstrap.kt:59-67` | Liste de paquets Arch ; 2 absents de trixie (`dua-cli`, nerd-fonts-symbols), plusieurs renommés | Table de correspondance vérifiée (ROOTFS §6) ; nerd-fonts : livrer le sous-ensemble embarqué dans le guest ou omettre ; dua-cli : omettre ou Debup GitHub si `.deb` arm64 confirmé | Moyen |
| O-04 | `Bootstrap.kt:513-531` | `configure()` écrit mirrorlist+pacman.conf, `DisableSandbox` | Nouveau `configure()` : sources Debian HTTPS signées, `APT::Sandbox::User "root"`, `Acquire::AllowInsecureRepositories=false` (défaut), locales limitées (`locales` + génération `C.UTF-8` ? — glibc Debian : générer `en_US.UTF-8` coûte ~15 Mio installés ; le guest actuel tourne en `LANG=C.UTF-8` sans locale générée, comportement à reproduire explicitement) | **Élevé** (dpkg/apt sous PRoot, §5.6) |
| O-05 | `Bootstrap.kt:162-169` | `pacman-key`, suppression noyau ALARM | Supprimés ; clés Debian du rootfs ; aucun noyau livré | Faible |
| O-06 | `Bootstrap.kt:550-557` | `xkbcli` chemins Arch en repli | Utiliser `/usr/bin/xkbcli` Debian (`libxkbcommon-tools`) ; garder le repli en test d'existence | Faible |
| O-07 | `Proot.kt:151-154`, `Pacman.kt:168-182` | Reprise après kill pendant transaction pacman | Reprise dpkg : `dpkg --audit` au boot du guest, `apt-get install -f`/`dpkg --configure -a` si nécessaire, jamais de suppression aveugle d'entrées | **Élevé** |
| O-08 | `Pacman.kt` entier, `Shell.kt:18-24` | Recherche/install/suppression/liste via pacman+base locale | Nouveau service Debian : `apt-cache search/show`, `apt-get install/remove`, installés via `/var/lib/dpkg/status` + `apt-mark showmanual` pour le concept « core » ; install GitHub via Debup (phase 3) | **Élevé** |
| O-09 | `SystemUpdates.kt:153-178` | Check sur copie privée pacman ; update = `-Syyu`+mise | Check = `apt-get update` + `apt list --upgradable` (ou simulation) ; update = à arbitrer vs `dbp upgrade` (phase 3) | Moyen |
| O-10 | `assets/aur/*`, `Pacman.kt:125-140` | AUR/yay/makepkg/fakeroot pour le store | Suppression pure et simple (pas d'équivalent Debup pour « construire depuis les sources ») ; remplacé par Debup GitHub `.deb` + APT | Moyen (perte fonctionnelle assumée : paquets AUR-only perdus) |
| O-11 | `Bootstrap.kt:63` (`pulseaudio-alsa`) | ALSA→Pulse non configuré aujourd'hui non plus | Équivalent : `libasound2-plugins` installé ; `.asoundrc` par défaut **à décider** (ne pas changer le comportement sans le dire) | Faible |
| O-12 | `GpuDrivers.kt:66,104,163,182` | Noms paquets Arch, chemin lavapipe Arch | Noms Debian vérifiés ; `LAVAPIPE_ICD` résolu au runtime ; bundle zink inchangé si probe OK | **Élevé** |
| O-13 | `DefaultApps.kt:44-48` | Flags `--no-sandbox` Chromium/VS Code format Arch/AUR | Chromium **existe** en trixie (vérifié packages.debian.org) mais son mécanisme de flags Debian diffère de celui d'Arch — à revalider ; VS Code n'a pas de `.deb` officiel Debian arm64 dans les dépôts : via Debup GitHub seulement si une release arm64 est confirmée en phase 4 | Moyen |
| O-14 | `ComputerLink.kt:955-964` | sshd : `useradd` Arch, message pacman | `useradd` Debian-compatible (options déjà compatibles), créer `/run/sshd` ou équivalent, message « dbp install openssh-server » | Moyen |
| O-15 | `GuestThemeConfig.kt:234-235,242-251` | Date d'installation depuis `/var/log/pacman.log` | Basculer sur `/var/log/dpkg.log` | Faible |
| O-16 | `Schema.kt:225`, `WidgetEngine.kt:1009-1042` | `requires { pacman: }` seul manager OWL | Ajout `deb:` + table de traduction des noms Arch courants + bump `Compiler.LEVEL` (décision phase 2) | Moyen |
| O-17 | `ThemeStore`/`Mirrors` (strings) | Textes UI « Arch/pacman/AUR » ×17 langues | Réécriture via `scripts/add-string.py` (règle du dépôt : toutes locales ou rien) | Faible (volume) |
| O-18 | `Proot.kt:204-208` | `PATH` + env `MISE_NPM_…`, `*_DISABLE_AUTOUPDATER` | Inchangés (mise-agnostiques) ; documenter pourquoi ils restent | Faible |
| O-19 | `scripts/mesa/build-aarch64.sh` | Build hôte Ubuntu 24.04 épinglé Mesa 26.2.4 | Inchangé en phase 4 tant que la probe passe sous Debian ; rebuilder contre trixie seulement si échec prouvé | Moyen |

## 11. Ce qu'il ne faut surtout pas casser (invariants)

1. Les données launcher hors rootfs survivent à l'installation/suppression
   de Linux (`LauncherData`, binds `Proot.kt:66-74`).
2. Une fenêtre Linux = une tâche Android avec sa carte Recents
   (`WindowManager`, `Runtime.openWindowTask`).
3. Le repli software GPU est automatique et visible (pas de fenêtre noire).
4. `omalauncher` (PhoneBridge) ne demande jamais de permission.
5. Les 4 mécanismes de mise à jour (§8) restent l'unique voie de migration ;
   pas de suppression d'ancien lecteur (`Versioned`).
6. Le build `play` ne gagne aucune permission (`checkPlayPermissions`).
7. `scripts/fetch-proot.sh` + patches + épinglage NDK inchangés.

