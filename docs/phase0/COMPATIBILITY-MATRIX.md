# Matrice de compatibilité — systèmes, distributions, composants

> Phase 0. Statuts : **AUDITED** (vérifié dans le code ou l'index),
> **PLANNED** (conçu, non testé), **PARTIAL** (fonctionne en principe,
> un point reste à prouver), **BLOCKED** (obstacle connu).

## 1. Plateformes Android

| Axe | Valeurs | Statut | Détail / source |
|---|---|---|---|
| ABI | `arm64-v8a` uniquement | AUDITED | `app/build.gradle.kts:31` (`abiFilters`), rootfs aarch64. Pas de build x86_64/arm32 dans le fork |
| Android min | 10 (API 29) | AUDITED | `minSdk = 29` (l.27) ; `compileSdk/targetSdk 37` |
| Android cible | 17 (API 37, minor 1) | AUDITED | l.20-28. API 37 = Android 17 : permission `ACCESS_LOCAL_NETWORK` déjà déclarée avec commentaire Android 17+ (Manifest l.10-13) |
| Architecture hôte de build | JDK 17, SDK+NDK 30.0.16248370 épinglé | AUDITED | `scripts/fetch-proot.sh:25`, `app/build.gradle.kts:13-14` |
| Appareils sans `/sdcard` bindable | Dégradé propre | AUDITED | `PhoneStorage.supported()` (`Proot.kt:84`) : sans bind stockage, `omalauncher folders` etc. restent fonctionnels via dossiers choisis |

## 2. Distributions guest

| Distribution | État actuel (amont) | Cible fork | Statut |
|---|---|---|---|
| Arch Linux ARM (ALARM aarch64, tarball « latest » HTTP) | Fonctionne (produit) | **Abandonnée** dans le fork (pas de conversion ; un appareil avec Arch installé garde son guest tant qu'il n'installe pas Debian — mais une **nouvelle installation** dans le fork ne propose que Debian) | AUDITED |
| Debian 13 trixie arm64 `main` | N'existe pas | **Cible unique** : socle §ROOTFS-DESIGN §6, sources signées HTTPS | PLANNED |
| Debian 13 `contrib`/`non-free`/`non-free-firmware` | — | Exclus du socle de conception ; ajout éventuel documenté, jamais implicite | PLANNED (non retenu) |
| Ubuntu (base du build Mesa uniquement) | Utilisée hors guest (`build-aarch64.sh`) | Inchangée hors guest | AUDITED |
| Autres (RPM, Alpine…) | — | **Hors périmètre** : Debup lui-même vise APT (AUDIT-DEBUP §1) | — |

## 3. Composants par compatibilité de distribution

| Composant | Fichier(s) | Indépendant ? | Preuve / réserve |
|---|---|---|---|
| PRoot + patches + fastpath | `patches/proot/*`, `fetch-proot.sh` | Oui | À re-bench sous Debian (fastpath) |
| Compositeur Wayland Kotlin + wlbridge | `wayland/*`, `cpp/wlbridge.c` | Oui | Clients Debian = `wl_shm` standard |
| Fenêtres-tâches Recents | `ui/WindowManager.kt`, `Runtime` | Oui | Alias manifest par agent inchangés |
| Terminal intégré (libghostty-vt) | `terminal/*`, `cpp/pty.c`, `vt.c` | Oui | Dépend de `Proot.ptyCommand` seulement |
| `foot` guest | paquet | **Non** (paquet) | Debian `foot` 1.21.0-2 présent (AUDITED index) ; rendu fontconfig à valider |
| PhoneBridge / OpenBridge / AudioBridge / SessionBus | `linux/{Phone,Open,Audio}Bridge.kt`, `SessionBus.kt` | Oui | Audio dépend du paquet `pulseaudio` Debian (présent) |
| ComputerLink (sshd) | `linux/ComputerLink.kt` | Partiellement | `openssh-server` Debian présent ; `/run/sshd` + `useradd` à valider → PARTIAL |
| ProcShim / leurres `/sys` | `linux/ProcShim.kt`, `Proot.kt` | Oui (mécanisme) | Outils Debian lisant d'autres fichiers : PARTIAL, validation phase 4 |
| Widgets OWL + store | `owl/*`, `app/.../widgets/*` | Oui hors `requires` | `requires { pacman: }` : adaptation phase 2 (§6 ARCHITECTURE) |
| Thèmes Omarchy (guest) | `theme/GuestThemeConfig.kt` | Oui à 90 % | `dpkg.log` vs `pacman.log` (O-15) |
| Agents IA via mise | `linux/Agents.kt` | Oui | mise = binaire glibc autonome ; dépendances natives des agents à revalider un par un en phase 3 |
| GPU Mali PanVK / Adreno Turnip | `linux/Gpu*.kt`, bundle Mesa | **Non** | Blobs glibc épinglés, probe existante = filet ; lavapipe/chemins Debian à adapter → PLANNED à risque |
| Debup | paquet `all`, CLI Bash | Oui (conception) | Tests hôte PASS ; sous PRoot : PLANNED (D-09) |
| AUR/yay/makepkg | `assets/aur/*` | Arch-only | **Supprimé** dans le fork (pas d'équivalent) |

## 4. Android ↔ guest : protocoles

| Canal | Mécanisme | Dépendance distribution |
|---|---|---|
| Wayland | socket Unix, 10 globaux, `wl_shm` only | Client doit supporter `wl_shm` (tous les clients GTK/Qt/foot/Debian le font) |
| `omalauncher` (PhoneBridge) | fichiers req/ack/done NUL-séparés | Aucune (script `sh` posé en `/usr/local/bin`) |
| `xdg-open` et shims | FIFO `open.fifo` | Aucune — mais doit **court-circuiter** `xdg-utils` Debian (PATH `/usr/local/bin` d'abord, déjà le cas) |
| Audio | FIFO pipe-sink PulseAudio → AudioTrack | Paquet `pulseaudio` présent ; `module-pipe-sink` standard |
| D-Bus session | `dbus-daemon` supervisé | Paquet `dbus-daemon` présent |
| SSH ComputerLink | sshd `setpriv` utilisateur `omalink` | `openssh-server` + `setpriv` (util-linux, socle) |
| Fichiers | binds PRoot + `GuestFs` (anti-traversal) | Aucune |

## 5. Applications Linux types (cibles de validation phase 4)

| Application | Voie d'installation cible | Statut conception |
|---|---|---|
| `foot` (terminal par défaut si pas d'intégré) | socle Debian | PLANNED |
| GTK3/GTK4 (Calculatrice, Text Editor…) | APT Debian ou Debup GitHub `.deb` | PLANNED |
| Qt6 (ex. KeePassXC) | APT ou Debup | PLANNED |
| Chromium | APT Debian (`chromium` trixie présent) — flags root à revalider (O-13) | PARTIAL |
| VS Code | **Aucun `.deb` Debian officiel** ; AUR `visual-studio-code-bin` perdu ; Debup seulement si release arm64 confirmée | BLOCKED (à confirmer en phase 4) |
| Agents IA (21 déclarés) | mise (inchangé) | PARTIAL (à revalider un à un) |
| CLI de base (git, neovim, tmux, micro…) | socle Debian | PLANNED |

## 6. Ce qui est explicitement hors compatibilité assumée

- Paquets AUR-only (perte fonctionnelle assumée, O-10).
- Widgets du store amont dont les `requires { pacman: }` nomment des
  paquets sans équivalent Debian ni dans la table de traduction (§7 ARCHITECTURE).
- `dua-cli` et `ttf-nerd-fonts-symbols-mono` au socle (absents de trixie,
  §ROOTFS §6) tant qu'une décision phase 1/3 ne les couvre pas.
- X11/XWayland guest (déjà absent amont).
- GPU sur Adreno <600 ou modèle illisible : non proposé (comportement amont conservé).

