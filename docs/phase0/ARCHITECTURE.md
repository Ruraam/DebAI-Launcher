# Architecture cible — DebAI-Launcher (fork Omalauncher + Debian PRoot + Debup)

> Statut : **PLANNED** (conception phase 0). Rien dans ce document n'est
> implémenté ni testé sur appareil. Références = commit Omalauncher
> `f63c532…`, Debup `5e8d069…` (voir AUDIT-OMALAUNCHER §1.1).

## 1. Principes directeurs

1. **Diff minimal, pas de réécriture.** On remplace le *contenu* du guest
   (rootfs + gestionnaire de paquets + quelques constantes) et on conserve
   tout le reste : Compose, OWL, thèmes, terminal intégré, compositeur
   Wayland Kotlin+JNI, fenêtres-tâches Recents, bridges, GPU (avec son
   filet software), les 4 mécanismes de mise à jour de l'app.
2. **Pas de conversion d'un rootfs Arch existant.** Nouveau dossier
   `files/debian`, nouveau journal, nouvelle étape ids. L'installation
   Arch reste intacte sur les appareils qui l'ont ; l'utilisateur qui
   installe Debian le fait en connaissance (écran d'offre distinct).
3. **APT/dpkg sont l'infrastructure, Debup est la couche d'accès.**
   Jamais de second « dpkg maison » : les lectures rapides passent par
   apt/dpkg ou des APIs lecture-seule, toutes les mutations passent par
   APT (directement ou via Debup, qui fait déjà APT `--simulate` +
   `--no-remove` partout).
4. **Debup upstream, épinglé, non divergé.** Installation dans le rootfs
   depuis la release publiée vérifiée SHA-256 (pas de copie du script
   dans le dépôt du fork, pas de fork de Debup).
5. **Aucun contournement silencieux.** Pas de shim `systemctl` mensonger,
   pas de « tout est à jour » sur cache mort, pas de checksum ignoré.
   Quand quelque chose ne peut pas marcher sous PRoot, on le dit dans
   l'UI et dans les logs, et le repli (software rendering, absence de
   paquet) est explicite.
6. **Aucun changement purement esthétique** en phases 1-5 (renommage =
   phase 6, séparée, pour garder les bisect lisibles).

## 2. Vue cible (schéma fonctionnel)

```
Android (app, inchangée sauf §5)
┌────────────────────────────────────────────────────────────────┐
│ Compose launcher · OWL widgets · thèmes Omarchy · terminal    │
│ intégré (libghostty-vt) · Files · Voice · Store widgets       │
│                                                                │
│ Runtime ──┬─ WaylandServer (Kotlin) ◄── JNI wlbridge (C)       │
│           │    socket /run/user/0/wayland-0 (bind XDG)         │
│           ├─ WindowManager → 1 tâche Android / fenêtre Linux   │
│           ├─ Bridges : Phone (fichiers req/done), Open (FIFO), │
│           │            Audio (Pulse pipe-sink → AudioTrack),   │
│           │            SessionBus (dbus-daemon supervisé),     │
│           │            ComputerLink (sshd omalink), ProcShim   │
│           ├─ Bootstrap (étapes journalisées, nouveau dossier)  │
│           ├─ DebianPackages (nouveau, remplace Pacman/Aur)     │
│           ├─ SystemUpdates (même rôle, APT/Debup)              │
│           ├─ Gpu (inchangé, constantes adaptées)               │
│           └─ Agents (mise, inchangé) · LinuxAppCatalog (.desktop)│
└──────────────────────────────┬─────────────────────────────────┘
                               │ PRoot (libproot.so épinglé,
                               │ patches 0002/0003/0004/0007,
                               │ --link2symlink -0 --kill-on-exit)
┌──────────────────────────────▼─────────────────────────────────┐
│ Guest Debian 13 trixie arm64 (files/debian/)                   │
│  socle minbase signé APT · bash · foot · pulseaudio · dbus     │
│  Debup (dbp) épinglé ──► APT (installs) · GitHub Releases (.deb)│
│  mise (agents IA, inchangé) · shims launcher (/usr/local/bin)   │
│  données launcher bindées : omarchy, widgets, style, thèmes…   │
└────────────────────────────────────────────────────────────────┘
```

## 3. Ce qui reste exactement pareil (fichiers à ne pas toucher, sauf preuve contraire)

- `app/src/main/cpp/*` (wlbridge, scene3d, mesh3d, pixels, procstat, pty,
  vt, aap) et `CMakeLists.txt`.
- `wayland/*` au complet, `ui/WindowManager.kt`, `LinuxWindowActivity.kt`,
  le routage fenêtres de `Runtime.kt` (l.250-278, 601-734).
- `terminal/*`, `ui/terminal/*`, le terminal intégré et son repli foot.
- `widgets/*` et module `owl/` hors adaptation `requires` (§6).
- `theme/*` (sauf deux chaînes guest, O-15), `ui/home/*`, `ui/files/*`,
  `voice/*`, `apps/*`, `net/*` (sauf cleartext §5).
- `upgrade/*` (ManagedFiles, Versioned, StepJournal) — mécanismes inchangés,
  seuls les *fournisseurs* de fichiers changent (§5).
- `patches/proot/*`, `scripts/fetch-proot.sh`, `scripts/fetch-ghostty-vt.sh`,
  `scripts/fetch-sherpa.sh`, versions Gradle/NDK.
- `storage/LauncherData.kt`, `linux/GuestFs.kt`, `linux/LinuxDns.kt`,
  `linux/PhoneBridge.kt`, `linux/OpenBridge.kt`, `linux/AudioBridge.kt`,
  `linux/SessionBus.kt`, `linux/ProcShim.kt` (revalidation seulement),
  `linux/ProcessTree.kt`, `linux/Icons.kt`.

## 4. Ce qui change (par phase de la feuille de route)

### 4.1 Phase 1 — rootfs Debian bootable

Nouveau `linux/DebianRootfs.kt` (ou extension de `Bootstrap`) :

- Dossier `files/debian`, journal `files/rootfs-steps-debian.json`,
  manifests inchangés (`managed.json`) mais `forgetAll()` au remove du
  seul rootfs Debian.
- Étapes (ids nouveaux préfixés `deb-` pour ne jamais réutiliser un id
  Arch) : `deb-rootfs-1` (download HTTPS épinglé + SHA-256 + extract avec
  les mêmes filtres que l'actuel : pas de `/boot`, firmware, modules —
  le tarball de conception n'en contient de toute façon pas),
  `deb-etc-1` (resolv/hosts/locale/sources APT/signées/sandbox apt),
  `deb-forks-1` (même checkForks), `deb-machine-id-1` (même code),
  `deb-packages-1` (`apt-get update` puis install de la liste Debian,
  `--no-install-recommends`, `DEBIAN_FRONTEND=noninteractive`),
  `deb-debup-1` (download release Debup épinglée + SHA-256 obligatoire +
  `apt-get install ./debup_…_all.deb` + vérif `command -v dbp`),
  `deb-keymap-1` (`xkbcli` Debian), `deb-cliamp-…` (inchangé, binaire autonome),
  `deb-opencode-npm-options-1` (même code que l'actuel).
- Reprise dpkg (O-07) : au démarrage du guest, si `dpkg --audit` remonte
  quelque chose, l'étape de reprise lance `apt-get install -f -y` puis
  `dpkg --configure -a` — journalisée, visible dans les logs settings.
  Jamais de suppression de fichiers dpkg à la main.
- Suppression des étapes `keyring-1`, `no-kernel-1`, `etc-2` (partie pacman),
  `Mirrors` (rotation auto sur downloadFailed → devient : message d'erreur
  explicite + bouton retry ; `apt` a ses propres miroirs/multi-miroirs
  via `deb.debian.org` CDN).

Critère de sortie phase 1 : premier boot PRoot Debian sur appareil réel,
`dbp help` répond dans le terminal intégré, une app graphique `foot`
s'ouvre en fenêtre Wayland, `xdg-open`/PhoneBridge/audio fonctionnent.

### 4.2 Phase 2 — gestion de paquets Debian (remplace Pacman/AUR)

Nouveau `linux/DebianPackages.kt` reprenant le rôle de `Pacman.kt` :

| Fonction (aujourd'hui `Pacman`) | Cible Debian |
|---|---|
| `search(q)` : `pacman -Ss` + AUR RPC | `apt-cache search --names-only`/`search` + (phase 3) Debup GitHub ; tri inchangé (exact > préfixe > contient), plafond 100 |
| `installed()` : scan `local/*/desc`, filtre dépendances par `%REASON%` | Parse `/var/lib/dpkg/status` filtré `Status: install ok installed` ; « explicite » via `apt-mark showmanual` ; `core` redéfini (socle + `debup`) |
| `install(pkg)` | APT : `apt-get install -y --no-install-recommends <pkg>` (avec simulation préalable ? Debup le fait pour ses chemins ; pour l'écran Paquets on suit la même discipline : simuler, refuser les suppressions) — voir décision §4.3 |
| AUR install (`/usr/local/lib/aur/install.sh`, yay) | **Supprimé.** Aucun équivalent : pas de build depuis les sources dans le fork |
| `remove(name)` : `pacman -Rns` | `apt-get remove -y <pkg>` (pas `purge` par défaut : les configs utilisateur restent, comme `-Rns` les retirait… **décision à trancher et documenter** : `remove` ou `purge` ? Debup `remove` purge (AUDIT-DEBUP §1). Pour l'écran Paquets, garder `remove` DPkg standard et laisser Debup purger ses apps trackées) |
| `managed()` (shims AUR) | `Managed` pour Debup ? **Non** : Debup vient du `.deb` installé, le `postinst` crée `/etc/debup/sources.list`. Aucun fichier géré par le launcher pour Debup lui-même |
| `dropUnfinished()` | Remplacé par la reprise dpkg (phase 1) |

`Shell.kt:pacmanInstall` → `aptInstall(packages)` produisant la même forme
de script (`apt-get update` conditionnel + install + nettoyage cache
`rm -rf /var/cache/apt/archives/*.deb` à la place de `CLEAN_PACMAN_CACHE`).
`CLEAN_PACMAN_CACHE` et les appels directs `pacman …` de
`WidgetEngine. DependencyCheck` sont migrés dans la même passe.

UI : `PackagesScreen` inchangée en structure (recherche + liste + états
`JobState`), seuls `runtime.pacman`→`runtime.debianPackages`, les actions
install/remove et les chaînes changent. L'écran reste « installé par
défaut quand la requête est vide » (comportement actuel l.53-57).

### 4.3 Phase 3 — intégration Debup

- **Arbitrage central** (à figer en début de phase 3 après tests D-08/D-09) :
  - `SystemUpdates.updateAll` garde son contrat « un job, échecs isolés » :
    `apt-get --no-remove dist-upgrade` (ou `dbp upgrade` pour la partie
    APT+GitHub) **puis** bloc mise séparé. Ne pas chaîner en un seul
    `dbp upgrade && mise upgrade` qui perdrait le cleanup mise en cas
    d'échec Debup (le script actuel fait `ok=$?; prune; cleanup; [ $ok ]`).
  - L'installation d'un `.deb` GitHub depuis l'écran Paquets passe par
    `dbp install owner/repo@tag` (jamais par un téléchargement Kotlin
    maison) : seule Debup peut garantir la chaîne §6 de AUDIT-DEBUP.
  - `check()` des mises à jour : `apt-get update` + `apt list --upgradable`
    (compte APT) + `dbp update` **en lecture** ? Debup `update` refait déjà
    `apt update` + GitHub : l'appeler directement mais parser seulement
    son code retour/compte serait fragile (pas de JSON, D-07). Préférable :
    compteur APT en Kotlin (comme ci-dessus) + compteur GitHub via
    lecture de `/etc/debup/sources.list` + APIs GitHub en Kotlin lecture
    seule (même pattern que `Aur.search`), la **mutation** restant déléguée
    à `dbp upgrade`. Toute divergence d'affichage est acceptable (le check
    est informatif) ; toute divergence de mutation ne l'est pas.
- Token GitHub : non géré par l'app (l'utilisateur peut le poser dans le
  terminal via `dbp token`). Le Store phase 5 n'affiche jamais le token.
- Auto-mise à jour de Debup pendant `dbp upgrade` : test dédié obligatoire
  (D-09). Si le `.deb` se remplace pendant l'exécution de son propre
  script, vérifier qu'il n'y a ni boucle ni état cassé ; Bash garde
  l'inode ouvert, dpkg remplace le fichier — le risque est une lecture
  future incohérente des helpers sourcés (`search.sh` etc. sont sourcés
  au démarrage, debup l.41-61 : l'ancien inode reste valide).

### 4.4 Phase 4 — graphique et GPU

- Wayland : inchangé. QA sur apps Debian GTK4/GTK3/Qt6/foot/Chromium.
- GPU : constantes Debian dans `GpuDrivers` (noms de paquets, chemin
  lavapipe résolu au runtime). Le bundle Mesa zink et les deux blobs
  (PanVK brut, Turnip extrait de `.pkg.tar.xz`) sont réutilisés tels
  quels **tant que `probeScript` passe** ; en cas d'échec prouvé sur
  Debian, première action = lire l'échec (ldd/sonames), deuxième =
  rebuilder le bundle contre trixie (script existant, épinglage à
  mettre à jour en connaissance de cause), jamais = désactiver le filet
  software ou forcer le GPU sans probe.
- `DefaultApps` : flags Chromium Debian à revalider (O-13) ; entrées
  curées inchangées en principe (XDG).

### 4.5 Phase 5 — Debup Store (UI)

Nouvel écran (structure calquée sur `PackagesScreen`) :

- Recherche unifiée : résultats APT (lecture Kotlin), GitHub (API Kotlin
  lecture + catalogue `curated_db.txt` embarqué lu dans le guest),
  GitHub Releases `.deb` arm64/all uniquement (même filtre arch que Debup).
- Fiche paquet : métadonnées repo/release, asset choisi, version,
  taille, présence de checksum publié (affichée !), scripts maintainer
  **via `dbp inspect`** (seule source sûre : c'est Debup qui télécharge
  et valide) — ou explicitement marquée « inspection dans le terminal »
  si on ne veut pas lancer d'inspect depuis l'UI en phase 5.0.
- Actions : Installer / Mettre à jour / Désinstaller / Épingler, toutes
  déléguées à `dbp` avec journal `JobState` existant ; confirmation UI
  avant mutation (jamais de prompt CLI scrapé).
- Sources trackées = lecture de `/etc/debup/sources.list` (format amont).

### 4.6 Phase 6 — identité (séparée, une seule fois)

`applicationId`, `namespace`, nom d'app, icônes, `rootProject.name`,
`settings.gradle.kts`, manifeste, deep-links (`omarchy://`, `simonschubert.github.io`
dans `MainActivity`), `ThemeStore` URLs, licences écran (liens source
proot/mesa pointent vers `SimonSchubert/omalauncher` — à repointer vers le
fork **avec les sources correspondantes**, obligation GPL §LICENSE-MATRIX).
**Aucune de ces retouches en phases 1-5** pour garder des diffs bisectables ;
le seul changement d'identité toléré avant est le dossier guest
(`files/debian`) qui est fonctionnel, pas cosmétique.

## 5. Domaines transverses

### 5.1 Réseau / DNS / TLS

- DNS guest inchangé (`LinuxDns` : suit le réseau par défaut Android,
  marker anti-écrasement). En Debian, `resolv.conf` est traditionnellement
  un symlink vers un stub systemd-resolved — **notre rootfs n'aura pas ce
  symlink** : fichier régulier écrit par le launcher, comme aujourd'hui
  (`Bootstrap.configure` l.515-518 + `LinuxDns`). À écrire tel quel dans
  le tarball de conception (pas de paquet `resolvconf`/`systemd-resolved`
  installé, ou symlink cassé remplacé à la première étape).
- TLS : le rootfs doit livrer `ca-certificates` à jour ; APT en HTTPS
  vers `deb.debian.org` (vérification par signature du dépôt, pas
  seulement TLS). `usesCleartextTraffic=true` du manifest devient
  inutile pour le rootfs : le retirer en phase 1 **seulement après**
  avoir prouvé qu'aucun autre flux n'en dépend (les miroirs pacman
  `http://` disparaissent ; les appels `http://` ailleurs ? aucun relevé
  hors `Bootstrap.kt:36` et `Mirrors.kt:85`).
- `httpGet`/`openHttp` (`net/Http.kt`) inchangés.

### 5.2 Utilisateurs, permissions, persistance

- Guest = root PRoot (`/root`), utilisateurs système créés par les
  paquets (sshd `sshd`, pulse `pulse`, `builder` AUR supprimé).
  `useradd`/`adduser` fonctionnent (fichiers), `login`/PAM ne servent
  à rien sous PRoot (pas de session) — les paquets qui exigent PAM au
  postinst sont à éviter/documenter (ex. `openssh-server` : `UsePAM no`
  est déjà dans la config ComputerLink l.933).
- Persistance : tout ce qui est dans `files/debian` persiste ; binds
  launcher hors rootfs persistent à travers les reinstalls du guest
  (thèmes, widgets, style — propriété actuelle conservée).
  `/tmp` guest est purgé à chaque démarrage (`prepare()`), caches APT
  nettoyés après installs (comme le cache pacman aujourd'hui).
- Locales : guest en `LANG=C.UTF-8` sans locale générée (comme aujourd'hui
  `etc/locale.conf`). Le paquet `locales` n'est **pas** requis au boot ;
  il le serait pour `en_US.UTF-8`. Décision de conception (§ROOTFS) :
  ne pas générer de locale au-delà de C.UTF-8 par défaut.

### 5.3 Android : versions, SELinux, seccomp

Inchangés (minSdk 29, PRoot, ProcShim, fastpath). La seule nouveauté
plateforme est **dpkg sous PRoot** : dpkg utilise `fork/exec`, des
verrous `fcntl`, `mmap`, des hardlinks (alternatives), `chown` (ignoré
par PRoot -0 ? PRoot simule les uid — les `chown root:` des paquets
deviennent des écritures de fichiers), et les maintainer scripts
peuvent appeler `mount`, `systemctl`, `ldconfig`, `update-alternatives`,
`fc-cache`… `ldconfig` sous PRoot : fonctionne (écrit `/etc/ld.so.cache`
dans le guest). `update-alternatives` : manipule des symlinks — OK
avec `--link2symlink` (à tester, c'est un marqueur : `libasound`/`gcc`
alternatives). Tout cela est **PLANNED/testable phase 1**, pas acquis.

## 6. OWL / widgets : décision `requires`

Option retenue pour la conception (à valider en phase 2) :

- Ajouter le manager **`deb`** à `MANAGERS` (`Schema.kt:225`) avec la même
  regex de nom Debian (`^[a-z0-9][a-z0-9+.-]*$`, sans `@` ni `_` initial
  au-delà de ce qu'APT accepte — aligner sur la regex Debup
  `package_validation.sh:140`).
- Bump `Compiler.LEVEL` 32→33 (le niveau actuel est livré, 1.20.0) +
  entrée `SINCE` + `docs/versions.md` + pages `docs/` embarquées
  (règles `AGENTS.md` amont, à appliquer au fork).
- **Conserver `pacman:`** dans `MANAGERS` pour ne pas invalider les
  widgets du store : `DependencyCheck` traduit les noms Arch connus
  vers Debian via une table (`fd`→`fd-find`, `ttf-dejavu`→`fonts-dejavu-core`,
  `ttf-jetbrains-mono`→`fonts-jetbrains-mono`, `bat`→`bat`,
  `pulseaudio-alsa`→`libasound2-plugins`, `inetutils`→`hostname`,
  `gh` inchangé…) ; un nom sans traduction produit une erreur claire
  (« paquet Debian introuvable : X ») au lieu d'un `pacman` absent.
- `WidgetEngine` installe via le nouveau `aptInstall` (phase 2), sous le
  même verrou que les installs manuels (aujourd'hui `pacman.lock`).

## 7. Ce que l'architecture cible ne fait pas

- Pas de conversion Arch→Debian, pas de dual-boot guest (un seul guest
  actif à la fois ; l'installeur Debian refuse de s'appliquer sur un
  rootfs Arch existant et inversement).
- Pas d'environnement de bureau guest : pas de `gnome-session`,
  pas de XWayland, pas de compositeur tiers. Le compositeur reste celui du launcher.
- Pas de systemd comme PID 1, pas de `systemctl` falsifié.
- Pas de fork de Debup, pas de copie de `installer.sh` dans le fork
  (le téléchargement épinglé se fait depuis `Bootstrap`/`DebianRootfs`).
- Pas de changement esthétique avant la phase 6.

