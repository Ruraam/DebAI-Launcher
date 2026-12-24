# Audit de faisabilité — infrastructure graphique DebAI sans Waypipe

Demande de Rom, 2026-12-21 22:18 CET : Waypipe ne sera pas la
fondation graphique de DebAI Direct/Launcher ; il reste preuve de
faisabilité et référence de benchmark. Objectif : meilleures
performances graphiques sous UML ARM64, sans root, sans PRoot, sans
VNC/X11, sans hyperviseur matériel. Communication directe Debian UML
↔ compositeur Android, copies/latence/CPU minimaux, 60 img/s natif
puis étude 120 Hz, GPU Ruraam-Xclipse ensuite.

## Avis technique en une phrase

L'orientation est la bonne et elle est faisable par étapes, à
condition de ne pas commencer par le virtio-gpu cross-domain complet
de ChromeOS : la fondation réaliste est un transport paravirtualisé
maison sur `CONFIG_VIRTIO_UML` + backend vhost-user dans l'app, avec
buffers en mémoire partagée réelle, puis zéro-copie d'allocation et
GPU dans un second temps.

## Ce qui est établi

- `CONFIG_VIRTIO_UML` existe en amont (2019) : pilote virtio sur
  sockets vhost-user. Le protocole vhost-user transmet au backend
  les régions de mémoire de l'invité par descripteurs (SCM_RIGHTS) ;
  le backend les mappe et lit/écrit les vraies pages invitées, sans
  copie par l'intermédiaire. Les virtqueues vivent dans cette
  mémoire partagée, notifications par eventfd.
- Le cross-domain ChromeOS exige côté invité `CONFIG_DRM_VIRTIO_GPU`
  et Sommelier, côté hôte un renderer type rutabaga/crosvm qui
  convertit les buffers partagés en fd pour le compositeur hôte.
  C'est une pile complète, pensée pour crosvm, pas pour Bionic.
- Ruraam-Xclipse (RADV Vulkan 1.4 + Zink, validé S24+ sous PRoot,
  wl_shm, pas de DMA-BUF exercé) ne tourne pas tel quel dans
  l'invité UML, faute de périphérique DRM Xclipse côté invité. Son
  rôle est côté hôte : composition/upscale Vulkan, puis backend
  type Venus exécutant les commandes de l'invité.
- Waypipe/TCP mesuré : 57,14 Mio/s, ~5 % de surface abîmée à
  60 img/s en 1440×3120. Référence à battre, pas fondation.
- tmpfs/hostfs ne sont pas une mémoire partagée entre noyaux :
  hostfs copie par le système de fichiers hôte, tmpfs est local à
  l'invité. Seules les régions vhost-user (ou un mmap hostfs
  cohérent prouvé, non établi) donnent un partage réel.

## Comparaison des pistes

| Piste | Copies pixels | Complexité | Verdict |
|---|---|---|---|
| Waypipe TCP/passt | ≥2 + sérialisation | faible | référence benchmark |
| Waypipe vsock | ≥2 | moyenne | gain transport, pas fondation |
| VirtIO UML + backend maison, slots partagés | 1 (RAM) puis 0 | moyenne | **fondation recommandée** |
| Virtio-gpu cross-domain + Sommelier | 0 | très élevée | horizon, pas première étape |
| Pilote paravirtualisé UML dédié | 0 | élevée | seulement si virtio_uml insuffisant |
| DMA-BUF/AHardwareBuffer hôte | 0 côté composition | élevée | phase GPU |

## Architecture proposée : transport graphique DebAI (mutualisé)

- **Noyau** : branche expérimentale distincte de K3-4 (référence
  stable inchangée), ajout borné `CONFIG_VIRTIO_UML` (+ options
  virtio nécessaires), qualification type K5 avec Go/No-Go de Rom.
  Aucun autre changement noyau dans le même lot.
- **Backend vhost-user dans l'app** (natif, mutualisé Direct/
  Launcher) : socket Unix privée du répertoire de l'app (pas de
  TCP, pas de jeton réseau), mappe les régions invitées, expose des
  emplacements d'images (slots) et des files de messages en mémoire
  partagée, notifications eventfd. Validation stricte de tout
  offset/taille venant de l'invité ; aucun pointeur hôte exposé.
- **Agent invité** (remplaçant de waypipe, pas un bureau) : proxy
  Wayland minimal côté Debian, reçoit les surfaces wl_shm des
  applications, publie les régions modifiées dans les slots
  partagés, gère libération des buffers (release), synchronisation
  et isolation par surface/application.
- **Étape copies** : d'abord 1 copie à bande passante RAM (agent →
  slot partagé), compositeur Android lisant directement le slot.
  C'est déjà un changement d'ordre de grandeur vs 57 Mio/s.
- **Zéro-copie ensuite** : allocation des buffers directement dans
  la mémoire partagée (allocateur wl_shm dédié / shim memfd borné /
  blob virtio-gpu selon résultats), puis import AHardwareBuffer
  côté hôte pour composition GPU sans upload.
- **GPU ensuite** : composition/upscale Vulkan via Ruraam-Xclipse
  côté hôte, puis étude Venus (commandes Vulkan invité exécutées
  par RADV hôte). Aucune promesse avant mesure.

## Contraintes et risques

- Sécurité : le backend mappe la RAM invité entière ; il vit dans
  le processus de l'app, déjà de confiance, mais tout ce qui vient
  de l'invité est non fiable : bornes, tailles, cycles de vie,
  libération double, surfaces orphelines. L'isolation entre
  applications invitées repose sur l'agent et le compositeur, pas
  sur le transport.
- Android/Bionic : sockets Unix, SCM_RIGHTS, eventfd, memfd
  (API 30+) et ASharedMemory sont disponibles ; AHardwareBuffer
  est l'API publique pour les buffers GPU. SECCOMP invité inchangé ;
  le backend hôte ne doit pas élargir la surface d'appel système
  exposée à l'invité.
- Compatibilité : les applications Wayland wl_shm standard doivent
  fonctionner sans modification ; linux-dmabuf invité seulement
  quand le chemin GPU existera.
- Énergie : mesure par batterystats/thermal sur protocole figé,
  comparée à Waypipe à charge égale ; pas d'estimation présentée
  comme mesure.

## Feuille de route proposée (chaque phase mesurée, Go/No-Go Rom)

- **G0 Audit** : config réelle du noyau K3-4 (virtio, vsock, DRM),
  inventaire des mécanismes disponibles, coût d'activation
  `CONFIG_VIRTIO_UML` en diff de config. Rapport avant code.
- **G1 Transport minimal** : branche noyau expérimentale, backend
  vhost-user minimal dans l'app, dispositif virtio simple, débit et
  latence bruts de l'anneau partagé mesurés sur S24+ contre
  57,14 Mio/s.
- **G2 Prototype images** : agent invité + slots partagés, une
  application réelle (foot puis app graphique), régions modifiées,
  cycle de vie Android complet, mesures débit/latence/CPU/RAM/
  copies/énergie contre Waypipe même protocole.
- **G3 Zéro-copie d'allocation** : buffers alloués en mémoire
  partagée, import AHardwareBuffer hôte, 60 img/s natif visé et
  mesuré, étude 120 Hz.
- **G4 GPU** : composition Vulkan Ruraam-Xclipse, étude Venus.
- **G5 Retrait Waypipe** : seulement après validation G2/G3,
  suppression des dépendances des deux variantes, Waypipe conservé
  comme référence de benchmark documentée.

Aucune réécriture complète avant G1/G2 mesurés. K3-4 reste la
référence stable ; le graphique reste éteint par défaut ; gardes
PRoot et compilation des deux variantes à chaque modification
partagée.
