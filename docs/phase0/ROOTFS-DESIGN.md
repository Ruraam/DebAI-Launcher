# Conception du rootfs Debian 13 ARM64 — Phase 0

> Statut : **PLANNED**. Méthode de construction reproductible conçue à
> partir de l'index officiel Debian trixie vérifié et d'une tentative de
> build hôte (§9, **BLOCKED** sur cet hôte). Aucun rootfs Debian n'a encore
> tourné sous PRoot/Android.

## 1. Cible

- Debian **13 « trixie »** stable, architecture **arm64**, dépôt `main`
  officiel uniquement (`https://deb.debian.org/debian trixie`,
  `trixie-updates`, `trixie-security` via `security.debian.org`).
  Pas de `contrib`/`non-free` au socle (décision explicite : le socle
  doit pouvoir être audité entrée par entrée ; `contrib`/`non-free-firmware`
  restent possibles en sources limitées pour des firmware graphiques —
  **non retenus en phase 1**, les blobs GPU viennent déjà de sources
  épinglées hors dépôt, voir AUDIT-OMALAUNCHER §6.2).
- Pas d'environnement de bureau, pas de systemd fonctionnel, pas de
  noyau/firmware/modules (inutiles sous PRoot, comme aujourd'hui).
- Utilisateur unique : root PRoot (`-0`), HOME `/root` — inchangé.
- Langue : `LANG=C.UTF-8` sans locale générée supplémentaire (comme
  l'actuel `etc/locale.conf`), `TZ` injecté par Android à chaque lancement.

## 2. Outil de construction : mmdebstrap (recommandé) plutôt que debootstrap

| Critère | mmdebstrap | debootstrap |
|---|---|---|
| Reproduire le même tarball | Oui (déterminisme intégré, modes `unshare`/`root`/`sudo`, formats tar/dir/squashfs, customisation par hooks) | Partiel (ordre d'installation, timestamps à gérer en plus) |
| Construction cross-arch | Oui (`--architectures=arm64` depuis x86_64, via QEMU pour les scripts) | Foreign + qemu, plus fragile |
| Hooks de personnalisation | `--customize-hook`, `--include`, `--variant=minbase` | `--include` seul, tout le reste en scripts post-hoc |
| Vérification des signatures | Vérifie `InRelease` via le keyring hôte (`signed-by`) | Idem via `--keyring` |
| Dépendance | Disponible sur Debian hôte (présent ici : `/usr/bin/mmdebstrap`), packagé en trixie | Présent aussi |

**Décision** : mmdebstrap, `mode=unshare`, `variant=minbase`,
`architectures=arm64`, sortie `tar` (puis compression, §5). Le mode
`unshare` évalue les maintainer scripts dans un namespace utilisateur —
ce n'est **pas** PRoot/Android, et le document phase 1 devra le dire :
la preuve Android est le premier boot sur appareil (TEST-MATRIX T-01).

Référence de commande (à figer en phase 1 dans `scripts/build-debian-rootfs.sh`
du fork, avec les hooks §7) :

```sh
mmdebstrap --mode=unshare --format=tar --architectures=arm64 \
  --variant=minbase \
  --include="ca-certificates,dbus-daemon,foot,hostname,libxkbcommon-tools,\
pulseaudio,sudo,xkb-data,fonts-dejavu-core,fonts-jetbrains-mono,btop,\
fastfetch,neovim,starship,eza,bat,fd-find,ripgrep,fzf,zoxide,tmux,gum,\
tealdeer,man-db,less,inxi,whois,git,bash-completion,micro,libasound2-plugins,\
curl,jq,locales" \
  trixie ./debian-trixie-arm64.tar https://deb.debian.org/debian
```

(la liste exacte est celle du tableau §6 ; les hooks §7 s'appliquent
**après**, dans le même script de build, pas à la main).

## 3. Sources APT et vérification cryptographique

Dans le rootfs livré, `/etc/apt/sources.list.d/debian.sources` (format
deb822, défaut Debian 13) :

```
Types: deb
URIs: https://deb.debian.org/debian
Suites: trixie trixie-updates
Components: main
Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

Types: deb
URIs: https://security.debian.org/debian-security
Suites: trixie-security
Components: main
Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
```

- Les clés sont celles du paquet `debian-archive-keyring` du socle
  minbase (vérifiées par mmdebstrap au build via le keyring de l'hôte —
  **le build CI doit utiliser un keyring à jour**, et le SHA-256 du
  tarball résultant est épinglé dans l'app, §5).
- Aucun `trusted=yes`, aucun `http://` : APT vérifie `InRelease` à
  chaque `apt-get update`. C'est l'équivalent, en plus fort, du
  `pacman-key --populate` actuel : la confiance ne dépend plus d'un
  téléchargement final, elle est dans l'instantané signé livré.
- Mises à jour du keyring : fournies par les paquets Debian eux-mêmes
  (`debian-archive-keyring` se met à jour via APT). Aucun mécanisme
  maison.

## 4. Contenu du tarball de conception

Le tarball contient le système **avant** les étapes du launcher
(resolv.conf, machine-id, shims launcher, clé Debup) — ces étapes
restent du ressort de `Bootstrap` (§ARCHITECTURE 4.1), car elles
doivent être rejouables/idempotentes sur un rootfs existant. Le tarball
contient :

- socle minbase (`apt`, `dpkg`, `bash`, `coreutils`, `glibc`, …) ;
- la liste de paquets §6 (avec dépendances) ;
- `/etc/apt/apt.conf.d/99-omalauncher-pr`: `APT::Sandbox::User "root";`
  (requis PRoot, §5.6 audit), `DPkg::Lock::Timeout` ? **non** — ne pas
  inventer de timeout qui masquerait un vrai verrou : laisser le défaut ;
- `/usr/sbin/policy-rc.d` (exit 101) : aucun service démarre pendant les
  installs (pas d'init de toute façon) ;
- masquage des services incompatibles : voir §7 ;
- **pas** de `/etc/resolv.conf` utile (écrasé par l'étape launcher),
  **pas** de symlink `resolv.conf→systemd/resolve/stub-resolv.conf`
  (le paquet `systemd-resolved` n'est pas installé) ;
- **pas** de noyau, firmware, modules, `/boot` ;
- permissions/horodatages normalisés par mmdebstrap (reproductibilité).

Hors tarball (ajoutés par le launcher, ManagedFiles/étapes) :
shims `omalauncher`, `phone`, `xdg-open`, `x-www-browser`,
`omarchy-*`, `bwrap` (inchangé), fastpath, entrées `.desktop` curées,
config thèmes, `machine-id`, `resolv.conf`, `hosts`, et **Debup**
(étape dédiée §8).

## 5. Compression, distribution, épinglage

- Format livré : `debian-trixie-arm64.tar.zst` (tar + zstd). L'extracteur
  actuel du launcher utilise `TarArchiveInputStream(GZIP…)` :
  en phase 1, soit livrer en `.tar.gz` pour réutiliser le code tel quel
  (zstd est ~20-30 % plus petit mais exige commons-compress+codec —
  le coût est une dépendance de plus), soit ajouter zstd. **Décision
  phase 0 : `.tar.gz` d'abord** (zéro changement du chemin d'extraction
  éprouvé, y compris son filtre anti-`/boot`), optimiser ensuite si la
  taille l'exige. Tailles estimées §6 : download .deb ~140 Mio,
  tar.gz du système installé probablement ~250-350 Mio — à mesurer au
  premier build CI (ne pas graver de chiffre non mesuré dans l'UI).
- Distribution : URL HTTPS hébergée par le projet (à créer phase 1 ;
  GitHub Releases du fork est le candidat naturel : asset versionné par
  tag, pas « latest »), **SHA-256 épinglé dans le code** comme
  `CLIAMP_SHA256` aujourd'hui (`Bootstrap.kt:72`), avec le même pattern :
  champ constant + vérification avant extraction + erreur explicite en
  cas de mismatch. Le téléchargement resumable existant
  (`Range`/`If-Range`, Bootstrap l.425-463) est réutilisé, mais le
  `If-Range` ne suffit plus : après téléchargement complet, vérifier le
  SHA-256 **avant** de renommer `.part`→cible. Un tarball bondé dans
  l'espace externe (`getExternalFilesDir`, l.402) est accepté seulement
  s'il passe le même SHA-256.
- Espace disque : réutiliser les ordres de grandeur actuels
  (`TARBALL_SPACE` 900 Mio / `SYSTEM_SPACE` 2,1 Gio) en les recalculant
  sur le tarball réel (installé estimé 608 Mio, + caches apt, + agents :
  la marge actuelle reste large ; ne pas la réduire en phase 1).
- Reprise : `.part` + `.version` existants conservés ; un extract
  interrompu laisse un `debian/` incomplet que `journal.reset()` +
  ré-extraction remplacent de zéro (comportement actuel l.465-472),
  **jamais** un mélange de deux versions.

## 6. Liste des paquets et correspondances Arch → Debian (vérifiées)

Source de vérité de cette section : index officiel
`dists/trixie/main/binary-arm64/Packages.gz` téléchargé et parsé le
2026-12-15 (56 Mio décompressés). « Présent » = entrée exacte avec
version relevée. Les tailles sont `Installed-Size` de l'index.

| Paquet Arch actuel (`Bootstrap.kt:59-67`) | Debian 13 arm64 | Version trixie relevée | Note |
|---|---|---|---|
| `foot` | `foot` | 1.21.0-2 | présent |
| `ttf-dejavu` | `fonts-dejavu-core` | 2.37-8 | renommé |
| `btop` | `btop` | 1.3.2-0.1 | présent |
| `fastfetch` | `fastfetch` | 2.40.4+dfsg-1 | présent |
| `ttf-jetbrains-mono` | `fonts-jetbrains-mono` | 2.304+ds-5 | présent (arch `all`) |
| `ttf-nerd-fonts-symbols-mono` | **absent** | — | `fonts-nerd-symbols` : sid seulement. Choix phase 1 : livrer le sous-ensemble déjà embarqué (`nerd_symbols.ttf`) dans le guest via ManagedFiles, **ou** omettre (glyphes nerd manquants sous foot). BLOCKED mineur |
| `neovim` | `neovim` | 0.10.4-8 | présent |
| `starship` | `starship` | 1.22.1-5 | présent |
| `eza` | `eza` | 0.21.0-1+b1 | présent |
| `bat` | `bat` | 0.25.0-2+b2 | présent — vérifier le nom du binaire fourni (`bat` vs `batcat`) au premier boot |
| `fd` | `fd-find` | 10.2.0-1+b5 | renommé, binaire `fdfind` : les scripts/alias assumant `fd` cassent ; décider d'un alias `fd→fdfind` dans le guest **ou** documenter (l'alias est un fichier launcher, pas une falsification) |
| `ripgrep` (`rg`) | `ripgrep` | 14.1.1-1+b4 | présent |
| `fzf` | `fzf` | 0.60.3-1+b2 | présent |
| `zoxide` | `zoxide` | 0.9.7-1+b1 | présent |
| `tmux` | `tmux` | 3.5a-3 | présent |
| `gum` | `gum` | 0.14.4-1+b5 | présent |
| `jq` | `jq` | 1.7.1-6+deb13u4 | présent (requis Debup) |
| `tealdeer` | `tealdeer` | 1.7.2-1+deb13u1 | présent |
| `man-db` | `man-db` | 2.13.1-1 | présent |
| `less` | `less` | 668-1 | présent |
| `dua-cli` | **absent** | — | aucune entrée dans l'index arm64. Choix : omettre en phase 1 ; réévaluer via Debup/Github en phase 3 seulement si un `.deb` arm64 officiel est confirmé |
| `inxi` | `inxi` | 3.3.38-1-1 | présent ; lit `/proc`/`/sys` — revalider (phase 4) |
| `whois` | `whois` | 5.6.3 | présent |
| `git` | `git` | 2.47.3-0+deb13u1 | présent (49 Mio installés : le plus gros de la liste de base hors fonts) |
| `bash-completion` | `bash-completion` | 2.16.0-7 | présent |
| `pulseaudio` | `pulseaudio` | 17.0+dfsg1-2+b1 | requis par `AudioBridge` (module-pipe-sink) |
| `pulseaudio-alsa` | `libasound2-plugins` | 1.2.12-2+b1 | `libasound2-plugins-pulse` fournit le plugin ALSA ; `.asoundrc` inchangé (décision O-11) |
| `micro` | `micro` | 2.0.14-1+b6 | présent (éditeur de repli des shims `omarchy-edit`) |
| `inetutils` (pour `hostname`) | `hostname` | 3.25 | renommé (`inetutils` Debian est un méta-paquet scindé) |
| `sudo` | `sudo` | 1.9.16p2-3+deb13u5 | présent ; sous PRoot sudo est inutile fonctionnellement mais conservé (scripts guest l'appellent : `yay` shim supprimé, mais widgets/agents peuvent l'invoquer ; sans lui, des commandes cassent proprement par `command not found`) |
| — (socle) | `ca-certificates` | 20250419+deb13u1 | requis TLS/APT |
| — (Debup) | `curl` | 8.14.1-2+deb13u7 | requis Debup |
| — (D-Bus session) | `dbus-daemon` | 1.16.2-2 | requis par `SessionBus` |
| — (keymap) | `libxkbcommon-tools` + `xkb-data` | 2.42-1 (data) | `xkbcli` est dans `libxkbcommon-tools` en trixie (vérifié manpages/filelist) |
| — (GPU, phase 4) | `mesa-vulkan-drivers`,`libvulkan1`,`vulkan-tools`,`mesa-utils`,`spirv-tools`,`libxcb-keysyms1` | 25.0.7-2 / 1.4.309 / 1.4.304 / 9.0.0 / 2025.1 / 0.4.1 | présents ; **pas** installés au socle (opt-in comme aujourd'hui) |
| — (agents, optionnel) | `gh` | 2.46.0-3 | présent ; aujourd'hui installé via pacman à la demande (`WidgetPrompts.kt:108`) |

Estimations par clôture de dépendances sur l'index (premier alternative
existante à chaque `Depends:`, `Provides:` non résolus — estimation,
pas mesure) :

| Ensemble | Paquets (clôture) | Installé estimé | Download .deb estimé |
|---|---|---|---|
| Socle minbase + cœur (ca-certificates, curl, jq, dbus-daemon, foot, pulseaudio, xkb…) | ~240 | ~373 Mio | ~94 Mio |
| + liste de base complète ci-dessus | ~302 | ~608 Mio | ~144 Mio |

Ordres de grandeur honnêtes pour le dimensionnement disque initial :
le guest Debian de base occupera **plus** que le tarball Arch minimisé
(`boot/modules/firmware` exclus des deux côtés) mais **moins** que les
2,1 Gio réservés aujourd'hui. À mesurer au premier build et à reporter
dans les chaînes d'installation (espace requis) — phase 1.

**Chromium** : présent en trixie (`chromium`, vérifié), mais **non**
inclus au socle (comme aujourd'hui : il s'installe à la demande).
**VS Code** : aucun paquet Debian officiel ; l'AUR `visual-studio-code-bin`
n'a pas d'équivalent dépôt — uniquement via Debup si Microsoft publie
un `.deb` arm64 (non confirmé ; phase 4).

## 7. Services incompatibles avec PRoot : traitement

Règle : **ne jamais falsifier**. On installe des paquets dont les
scripts tolèrent l'absence de systemd, on neutralise le démarrage des
services (pas d'init de toute façon), et on laisse les échecs
`systemctl` éventuels remonter dans les logs d'installation.

Mécanismes du build (hooks mmdebstrap) :

1. `policy-rc.d` = `exit 101` (aucun service démarré par les maintainer
   scripts pendant le build — pattern déjà utilisé par
   `scripts/mesa/build-aarch64.sh:75` sur son chroot Ubuntu).
2. `DEBIAN_FRONTEND=noninteractive` pendant le build : aucun paquet ne
   pose de question debconf interactive.
3. Après install : retirer/supprimer l'activation des unités des
   paquets socle qui en ont (`pulseaudio` user service, `dbus` système :
   la session bus du launcher est **utilisateur**, lancée à la main —
   le paquet `dbus-daemon` suffit, pas besoin de l'unité système ;
   `ssh` : voir O-14, démarré à la main par ComputerLink).
4. `systemd` lui-même : le socle minbase l'inclut comme bibliothèque/
   dépendance de paquets (`udev` etc.), mais il ne sera **jamais PID 1**.
   Les paquets dont le postinst appelle `systemctl daemon-reload`
   échouent proprement (`Failed to connect to bus`) — à inventorier au
   premier build réel : compter les postinst en échec et les classer
   (bénin = service non démarré ; bloquant = paquet marqué
   half-configured). Objectif phase 1 : zéro bloquant sur la liste §6.
   Ne pas mettre de shim `systemctl` qui répondrait « OK » à la place
   du vrai : ce serait exactement le contournement silencieux interdit
   par la demande. Si un paquet majeur l'exige, on le retire de la
   liste de base avec justification écrite.

Autres incompatibilités PRoot connues à traiter au build :

- **`/run` et `/var/run`** : `/run/user/0` est bindé par le launcher ;
  les paquets écrivant dans `/run/<service>` (sshd `/run/sshd`,
  pulse `/run/pulse`) doivent créer leurs répertoires au runtime
  (ComputerLink crée son `guestDir` ; sshd a besoin de
  `/run/sshd` ou du répertoire de séparation de privilèges — à créer
  dans le script START, O-14).
- **`machine-id`** : fichier vide dans l'image → étape launcher
  (inchangée), sinon D-Bus refuse de démarrer.
- **`ldconfig`** : fonctionne (fichier guest), appelé par les postinst libc.
- **Utilisateurs système** : `adduser`/`useradd` créent des entrées
  dans `/etc/passwd`/`/etc/group` du guest — OK sous PRoot. En revanche
  `chown` vers ces uid est simulé par PRoot (fichiers « root ») :
  `StrictModes` sshd est déjà désactivé pour cette raison
  (`ComputerLink.kt:913-934`).

## 8. Installation vérifiée de Debup dès l'initialisation

Étape bootstrap `debup-1` (phase 1, réseau) :

1. Télécharger depuis la release épinglée (ex. `v4.2.1` au moment de
   l'écriture — la version exacte est une constante du code du fork,
   mise à jour = nouvel id d'étape ou version dans le nom d'étape,
   comme `cliamp-$CLIAMP_VERSION`) :
   `debup_<ver>_all.deb` **et** `SHA256SUMS` de la même release.
2. Vérifier le SHA-256 du `.deb` contre `SHA256SUMS` (règle stricte de
   `installer.sh`, pas le mode « warning » du CLI — D-02).
3. `apt-get install -y ./debup_<ver>_all.deb` dans le guest (résout
   `bash/curl/jq` déjà présents).
4. Vérifier `command -v dbp && dbp help` (code retour 0).
5. Le `postinst` amont crée `/etc/debup/sources.list` avec
   `debup|Ruraam/debup` tracké (auto-update via `dbp upgrade`).

Échec à n'importe quelle sous-étape = étape en échec journalisée,
**pas** de fallback vers une copie du script embarquée (ce serait une
divergence). L'utilisateur peut relancer l'installation Linux depuis
les settings (mécanisme `retryLinux` existant).

Mise à jour ultérieure de Debup : par `dbp upgrade` (auto-tracké) ou
par `apt-get upgrade debup` si la voie dépôt APT (D-08) est validée.
Le fork ne reedéploie jamais Debup par copie de fichiers.

## 9. Tentative de build hôte de cette phase (transparence)

Le 2026-12-15, sur l'hôte x86_64 de travail :

- `mmdebstrap --mode=unshare --format=tar --architectures=arm64
  --variant=minbase --include=<liste §6>` : **interrompu** (timeout du
  build après le déballage d'environ 184 paquets arm64 sous émulation
  QEMU utilisateur — les maintainer scripts arm64 émulés sont très
  lents sur cet hôte). Aucun tarball produit (`rootfs.tar` vide).
- Statut : **BLOCKED (hôte)**, pas un échec de la conception. Le build
  de référence doit tourner en CI sur arm64 natif (ou x86_64 avec QEMU
  largement dimensionnée) — c'est un critère d'entrée de la phase 1.
- Ce qui est **prouvé** à ce stade : tous les noms de paquets de la
  liste §6 existent dans l'index officiel trixie arm64 avec les versions
  relevées ; la clôture de dépendances se résout sans paquet manquant
  (estimation §6) ; mmdebstrap valide déjà `foot`, `pulseaudio`, `git`…
  jusqu'à l'interruption (aucune erreur de résolution relevée dans la
  sortie avant le timeout).

## 10. Reprise après interruption et mises à jour sans perte

- Download : pattern `.part` + reprise `Range` existant, + SHA-256 final.
- Extract : ré-extraction complète sur dossier effacé (journal reset),
  jamais d'overlay sur un guest à moitié extrait.
- Étapes : journal idempotent existant ; un kill pendant `apt` →
  reprise dpkg au boot suivant (§ARCHITECTURE 4.1), pas de retry aveugle
  du même script.
- Mises à jour guest : APT/dpkg natifs (signatures vérifiées à chaque
  fois), Debup pour le suivi GitHub, mise pour les agents — aucun
  n'écrase les données bindées hors rootfs.
- `remove()` : suppression de `files/debian` uniquement, journal et
  manifests guest oubliés, données launcher préservées (symétrie avec
  l'existant `arch`).

