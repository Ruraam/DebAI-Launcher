# Spike Wayland DebAI Direct

Transport Wayland natif vers le compositeur Kotlin existant, sans PRoot, X11,
XWayland ni VNC. Le plan de Muse règle les étapes ; ce fichier garde les faits
mesurés.

## Provenance Waypipe

- Source : `https://gitlab.freedesktop.org/mstoeckl/waypipe.git`
- Version : 0.11.3, commit épinglé
  `243ac16067dda3b93455a26f7ecaff59d60bdc83`
- Recette : `scripts/fetch-waypipe.sh` (aucun binaire commité).
- Cibles : `aarch64-linux-android` (API 29, NDK) et
  `aarch64-unknown-linux-gnu` (invité Debian).
- Sorties : `app/src/main/jniLibs/arm64-v8a/libwaypipe.so` et
  `app/src/main/assets/waypipe/waypipe`, toutes deux ignorées par git.
- Options : aucune feature optionnelle (compression, dmabuf, vidéo) pour la
  première preuve.
- Dépendances Rust de cette configuration : `clap` 4.5.21, `getrandom`
  0.2.15, `log` 0.4.22, `nix` 0.30.1 (avec `libc` 0.2.177, `bitflags`,
  `cfg-if`, `memoffset`).
- Licences : waypipe GPL-3.0-or-later (des parties MIT selon le fichier) ;
  clap, getrandom, log et nix MIT ou Apache-2.0 ; libc MIT ou Apache-2.0.

Mesuré : la version Android tourne sur le S24+ (`waypipe 0.11.3`), la version
glibc tourne dans l'invité UML. Tailles strippées : 1 460 016 et
1 512 280 octets.

## Transport

Waypipe sérialise le contenu des fds (pools `wl_shm`, dmabufs) dans son flux :
il n'y a **pas** de passage de fds (`SCM_RIGHTS`) à travers la frontière UML.
Les fds restent locaux : app↔compositeur côté Android, app Wayland↔waypipe
côté invité.

- Candidat retenu pour la preuve : flux d'octets bidirectionnel fourni par
  l'app (`UmlBackend` exec/pty), avec un relais minimal de chaque côté.
- Le canal UML est privé de l'app : LocalSocket dans son répertoire de
  données, puis socket Unix invité dans `/run/user/0`.
- **Pas de TCP localhost** : une écoute localhost ne serait pas une isolation
  entre applications Android.
- Hostfs n'est pas un transport : test réel, un listener Unix côté Android
  dans hostfs, connexion depuis l'invité → `Connection refused`.

### Sécurité, relevé sur le S24+

- `/data/user/0/dev.debailauncher.direct` : `drwx------ u0_a566 u0_a566`.
- `supervisor.sock` : `srwx------ u0_a566 u0_a566`.
- `adb shell` (uid 2000) sur le répertoire ou la socket :
  `Permission denied`.
- 15 sockets ouvertes par le processus Direct, 124 sockets TCP sur le
  téléphone, intersection : **aucune**. L'app n'ouvre aucune écoute TCP.

## SHM, copies, compression

- `wl_shm` : miroir de chaque buffer des deux côtés, seules les régions
  abîmées sont envoyées.
- Copies utilisateur par image, sans compression : au moins 2 (lecture/miroir
  par waypipe, écriture dans le miroir opposé), plus la lecture du
  compositeur.
- Compression : désactivée dans cette première preuve ; l'activer demande
  `bindgen` et les bibliothèques lz4/zstd cross-compilées pour Android. Coût
  CPU non mesuré.
- dmabuf/vidéo indisponibles sur UML (pas de GPU) : SHM uniquement.

## Disque

Agrandissement hors ligne 1 GiB → 2 GiB validé sur le S24+ par `UmlGrowth`
(après un premier refus dû à un hostfs non vide). Résultat dans l'invité :
`blockdev --getsize64 /dev/ubda` = 2 147 483 648 ; `df -h /` = 2,0 G,
791M utilisés, 1,1G libres ; `/root/checklist-file` toujours `hello-direct`.
Sauvegarde gardée par le mécanisme dans le répertoire du disque.

## Débit du transport

Méthode : 10 MiB dans chaque sens sur le canal superviseur, chronométrés,
sorties brutes dans le rapport de session. Résultat à compléter après
installation de l'APK de mesure.

## S1

À faire : foot via Waypipe vers le compositeur existant, puis application
graphique légère, rotations, arrière-plan/retour, écran éteint/rallumé,
fermeture/réouverture, arrêt propre fenêtre ouverte, reprise après arrêt non
propre (graphique désactivé par défaut), deux clients si possible.

## Hors périmètre

GPU, ULPM/LPK, bureau complet, audio, presse-papiers, glisser-déposer,
catalogue : rien n'est implémenté ici.
