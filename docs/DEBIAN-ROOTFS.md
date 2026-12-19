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

## Canal expérimental UML

Le script `scripts/build-uml-image.sh` transforme une copie de l’archive
vérifiée. Gzip permet une lecture en flux avec le JDK Android, sans
bibliothèque native ni extraction dans le Linux actif. La sonde réserve
la place du téléchargement restant, du disque brut et de 16 Mio de marge.
Un fichier partiel nommé par le condensat compressé permet la reprise
HTTP Range. Un retour 200 reprend depuis zéro. Le disque n’apparaît
qu’après vérification des deux empreintes et du superbloc. La sonde
synchronise et ferme les deux fichiers avant de renommer atomiquement
`uml-probe/debian13.pending` en `uml-probe/debian13`. Le disque et sa
version apparaissent ensemble. Un refus de renommage interrompt
l’installation. Le gzip reste disponible pour la prochaine tentative.

Le verrou `debian13.lock` est commun au démarrage, à l’import et au
téléchargement. Une ancienne image `uml-probe/debian13.ext4` garde la
priorité et bloque toute installation, comme la présence du répertoire
actif. La sonde contrôle ces chemins avant la préparation et juste avant
la publication. Seuls les deux fichiers de travail du répertoire
`debian13.pending` sont recréés lors d’une nouvelle tentative. Un ancien
`uml-probe/debian13.install` reste intact. Une version isolée laissée
par une publication ratée ne rend aucun disque amorçable.

Une publication UML utilise un numéro entier croissant sans trou et un
tag distinct `uml-rootfs-vN` en préversion. Le manifeste ASCII terminé
par LF contient, séparés par des espaces, le profil `uml1-arm64-trixie`,
N, la taille et le SHA-256 du gzip, puis la taille et le SHA-256 du disque.
Le profil 1 vise le noyau UML ARM64 de référence avec ext4, devtmpfs,
ubd0 et /bin/sh comme init. La signature détachée `uml.manifest.sig`
est une signature ECDSA P-256 DER sur SHA-256. La clé publique est
épinglée dans UmlDisk.kt. La clé privée dédiée reste hors du dépôt,
de la CI et des images. Ne jamais utiliser la clé APK à cette fin.
Vérifier le manifeste et les deux condensats sur les octets publiés.
Le contrôle des versions lit le numéro de l’installation initiale,
car un disque utilisé change dès le premier démarrage.

Pour agrandir un disque à terme, arrêter le guest et travailler sur une
copie hors ligne, avec assez de place pour conserver l’original. Tester
e2fsck, l’extension du fichier puis resize2fs sur cette copie dans un
guest de maintenance. Valider le démarrage et le retour arrière avant
toute activation. Cette opération reste hors de la sonde actuelle.

Après validation du ZIP CI, extraire l’artefact dans un dossier de
publication distinct. Exécuter `scripts/sign-uml-manifest.sh DOSSIER N CLÉ`.
Ce script vérifie la clé épinglée, le gzip, le disque et ext4, remplace
dans la copie du manifeste la version de construction par le numéro UML
entier et refuse une seconde signature. Publier le gzip, son SHA-256, la
liste des paquets, `uml.manifest` et `uml.manifest.sig` ensemble.
