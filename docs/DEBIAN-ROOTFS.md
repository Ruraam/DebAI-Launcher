# Fabrication du rootfs Debian — mode d'emploi

> Implémenté en Phase 1 : `scripts/build-debian-rootfs.sh`,
> `.github/workflows/build-rootfs.yml`, `.github/workflows/publish-rootfs.yml`.
> Conception et justifications : `docs/phase0/ROOTFS-DESIGN.md`.

## Construire

Sur une machine Debian/Ubuntu disposant de `mmdebstrap` (CI :
`ubuntu-24.04-arm`, **runner ARM64 natif** — pas d'émulation QEMU des
maintainer scripts) :

```sh
ROOTFS_VERSION=1.0.0 ./scripts/build-debian-rootfs.sh
# -> dist/debian-trixie-arm64.tar.gz (+ .sha256, .manifest.txt, .sizes.txt)
#    (+ dist/debian-trixie-arm64.ext4.gz et .sha256, uml.manifest)
```

Variables : `OUT_DIR`, `WORK_DIR`, `MIRROR`, `SUITE` (défauts dans le script).
`KEEP_WORK=1` conserve le répertoire déballé pour inspection.

Le script :

1. installe la suite `trixie` `arm64` (`main` officiel HTTPS, signatures
   du dépôt vérifiées par mmdebstrap) en variante `minbase`, plus la
   liste explicite de paquets du script (tableau vérifié dans
   `ROOTFS-DESIGN.md` §6 ; renommages vs la liste Arch :
   `ttf-dejavu`→`fonts-dejavu-core`,
   `ttf-jetbrains-mono`→`fonts-jetbrains-mono`, `fd`→`fd-find`,
   `inetutils`→`hostname`, `pulseaudio-alsa`→`libasound2-plugins` ;
   absents de trixie donc non inclus : `dua-cli`,
   `ttf-nerd-fonts-symbols-mono`) ;
   le mode `unshare` de mmdebstrap écrit comme l'utilisateur mappé du
   namespace, donc le scratch `mktemp` (0700) est passé en 0755 ;
2. écrit la configuration guest : sources deb822 HTTPS signées,
   `APT::Sandbox::User "root"` (**dérogation PRoot justifiée** : l'utilisateur
   `_apt` ne peut pas exister sous PRoot — les signatures restent
   intégralement vérifiées), `policy-rc.d` neutre (aucun service ne
   démarre, il n'y a pas d'init) ;
3. nettoie le state de build (listes APT, caches, logs, verrous dpkg),
   vide `resolv.conf` (écrit par le launcher depuis le DNS Android) et
   `machine-id` (rempli à la première installation, D-Bus l'exige) ;
4. génère le manifeste (`package version architecture`, trié), calcule
   le SHA-256, emballe en tar.gz à métadonnées normalisées
   (`--sort=name`, mtimes `SOURCE_DATE_EPOCH`, owners 0:0) et écrit les
   tailles réelle : `dist/debian-trixie-arm64.sizes.txt`
   (compressée, décompressée, nombre de paquets, durée de build) ;
5. crée aussi une image disque ext4 (`dist/debian-trixie-arm64.ext4.gz`,
   `mke2fs -d` sur une extraction isolée du tar vérifié) pour le runtime UML
   ARM64, avec son `.sha256`.

**Reproductibilité** : les métadonnées tar sont normalisées, mais les
bases dpkg générées peuvent encore différer entre deux builds. Le
script ne prétend donc **pas** à une reproduction bit à bit tant
qu'elle n'a pas été démontrée : la garantie apportée aux appareils est
le SHA-256 épinglé dans le code pour une release donnée
(`ROOTFS_SHA256` dans `Bootstrap.kt`), pas l'égalité entre builds.

## Valider (CI)

`build-rootfs.yml` (manuel ou sur changement du script de build) :

- build sur `ubuntu-24.04-arm` ;
- vérification intégrité (SHA-256), architecture ELF ARM64 des binaires,
  présence des exécutables indispensables (`bash`, `dpkg`, `apt-get`,
  `foot`, `pulseaudio`, `dbus-daemon`, `xkbcli`) ;
- aucun résidu Arch/pacman dans `dpkg/status` ni la config APT ;
- en chroot ARM natif : `dpkg --audit`, `apt-get update`, identification
  Debian 13, versions de `foot`/`pulseaudio` ;
- installation Debup upstream épinglée (v4.2.1, SHA-256 vérifié) puis
  `dbp help`, `dbp stats`, `dbp search` — **en chroot, pas sous PRoot** :
  c'est un proxy, la preuve PRoot/appareil reste le critère T-06 ;
- artefact uploadé (30 jours), **aucune publication automatique**.

## Publier (contrôlé)

`publish-rootfs.yml` (déclenchement manuel uniquement) prend le **run_id**
d'un run build vert et la version utilisée, télécharge l'artefact de ce
run, revérifie son SHA-256, et crée la release GitHub
`rootfs-v<version>` avec exactement ces octets (+ `.sha256`, manifeste,
tailles). Une version déjà publiée ne peut pas être écrasée.

Procédure pour une nouvelle version du rootfs :

1. lancer `Build and validate Debian rootfs` (version `X.Y.Z`) ;
2. relever le SHA-256 dans l'artefact / les logs du job build ;
3. mettre à jour `ROOTFS_URL` (tag) et `ROOTFS_SHA256` dans
   `Bootstrap.kt`, commiter ;
4. lancer `Publish validated rootfs release` avec le run_id et `X.Y.Z`.

## Côté appareil (résumé, détail dans Bootstrap.kt/ARCHITECTURE)

L'app télécharge l'asset de la release en HTTPS (reprise `Range`/`If-Range`
existante), vérifie le SHA-256 épinglé **avant** extraction, refuse toute
autre archive, extrait avec garde anti-traversée (aucun membre ne peut
sortir de `files/debian/`), puis joue les étapes journalisées
`deb-etc-1` → `deb-packages-1` (`apt-get` + liste Debian) → `deb-debup-1`
(Debup upstream vérifié SHA-256) → keymap/cliamp. Un tarball bondé dans
le stockage externe de l'app est accepté **seulement** s'il passe le même
SHA-256.
