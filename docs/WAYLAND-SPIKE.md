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

Méthode : 10 MiB dans chaque sens, chronométrés, sur le S24+.

Canal superviseur (`UmlBackend`), APK de mesure :

```
bench down: bytes=10485760 exit=0 ms=842 rate=11,88 MiB/s
bench up:   bytes=10485760 exit=0 ms=89945 rate=0,11 MiB/s
```

TCP local via passt (client invité → serveur Android sur 127.0.0.1) :

```
received=10485760 ms=175 rate=57.14 MiB/s
```

Une image pleine 1440×3120 en 32 bits fait 17,14 MiB, soit 1 028 MiB/s à
60 images/s. À 11,88 MiB/s le canal superviseur plafonne à ~0,7 image/s ; à
57,14 MiB/s le TCP local en tient ~3,3. En 1080p (8,29 MiB), ~1,4 et ~6,9
images/s. Le canal superviseur est donc **insuffisant** pour du plein écran
60 Hz ; le TCP local est retenu pour le graphique, avec authentification.

Alternatives inventoriées : vsock et virtio-serial ne sont **pas** dans la
config K3 (`CONFIG_VSOCKETS`, `CONFIG_VIRTIO_UML`, `CONFIG_VIRTIO_CONSOLE`
désactivés) et exigeraient un changement de noyau arbitré par Rom ; le pipe
relayé n'a pas été retenu faute de preuve de débit supérieur.

## S1

Implémentation : le compositeur `WaylandServer` existant est instancié par
Direct (aucune duplication), une `SurfaceView` dédiée attache le
`WindowRenderer` de la fenêtre, `linuxWindowInput` et `KeyboardBridge`
réutilisent l'entrée existante. Le transport graphique est un TCP local
authentifié : `waypipe client` écoute côté Android, l'app ouvre une écoute
127.0.0.1 éphémère avec un jeton aléatoire de 256 bits, le relais invité se
connecte à 10.0.2.2, présente le jeton, puis relie `/tmp/waypipe.sock` à
`waypipe server -- foot`. Un pair sans jeton est rejeté et journalisé.
Aucune écoute Wi-Fi ou 5G.

Résultat matériel : à compléter sur l'APK de la branche.

## Protocole S2 (accepté)

- 1440×3120, 60 Hz, 60 s, au moins 600 images, 5 runs, protocole écrit avant
  les mesures.
- Seuils figés : latence transport médiane < 50 ms ; p99 < 100 ms ; CPU au
  repos < 5 % d'un cœur ; CPU hôte sous charge < 50 % ; RAM supplémentaire
  totale < 300 Mio ; arrêt propre avec fenêtre ouverte < 10 s.
- La latence réelle entrée → affichage reste **NON MESURÉE** sans
  instrumentation adaptée ; elle ne sera pas confondue avec la latence du
  transport.
- Mesures en plus : débit graphique en usage normal, débit en défilement
  continu, images perdues, blocages, accumulation de buffers, taille APK
  avant/après, occupation disque avant/après, paquets ajoutés et leur taille.
- CPU/RAM : côté Android, waypipe + processus UML ; côté invité, `/proc/stat`
  et `free`, rapportés séparément, jamais additionnés.
- Si le natif est insuffisant, comparaison 1080p sans modifier les seuils ni
  masquer les résultats natifs.
- Méthode de latence transport : un client Wayland de test horodate des
  allers-retours `wl_display.sync` (RTT) sur au moins 600 échantillons ; RTT,
  RTT/2 et médiane/p99 sont rapportés avec cette méthode.

## Hors périmètre

GPU, ULPM/LPK, bureau complet, audio, presse-papiers, glisser-déposer,
catalogue : rien n'est implémenté ici.
