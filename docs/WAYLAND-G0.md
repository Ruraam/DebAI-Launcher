# G0 - Audit de la fondation graphique VirtIO UML

Cadre : G0 seulement, aucun code produit, aucun changement de noyau installé.
K3-4 reste la référence stable. Faits relevés dans l'arbre noyau
`linux-um-arm64` au commit `32e5e10b81d8882bdaf77b71e4106a941840c750`
(Linux 7.2.0-rc4) et dans `BKernel-UML/configs/K3.config`.

## 1. Config réelle et diff minimal

État K3-4 (extraits) :

| Option | K3-4 | Effet |
|---|---|---|
| `CONFIG_VIRTIO_UML` | non | pas de transport virtio vhost-user |
| `CONFIG_VIRTIO` / `VIRTIO_MENU` | non / oui | le menu existe, le cœur non |
| `CONFIG_VSOCKETS` | non | pas de vsock |
| `CONFIG_VIRTIO_CONSOLE` | non | pas de virtio-serial |
| `CONFIG_MEMFD_CREATE` | oui | memfd disponible |
| `CONFIG_DMABUF_HEAPS` | non | pas de heap dma-buf |
| `CONFIG_NO_DMA` | oui | `HAS_DMA` absent |
| `CONFIG_NO_IOMEM` | oui (défaut) | `HAS_IOMEM` absent |
| `CONFIG_DRM` | absent | pas de sous-système DRM |
| `CONFIG_UML_DMA_EMULATION` | non | à activer pour `HAS_DMA` |
| `CONFIG_UML_IOMEM_EMULATION` | non | à activer pour `HAS_IOMEM` |

`CONFIG_VIRTIO_UML` ne dépend que de `VIRTIO` (arch/um/drivers/Kconfig:161,
`select VIRTIO`). Diff minimal mesuré par `olddefconfig` sur une copie de
K3.config : **3 symboles** `=y` (`VIRTIO_UML`, `VIRTIO_ANCHOR`, `VIRTIO`).

Pour aller jusqu'à `DRM` + `DRM_VIRTIO_GPU` + `UDMABUF`, il faut en plus
`UML_DMA_EMULATION` (`HAS_DMA`) et `UML_IOMEM_EMULATION` (`HAS_IOMEM`), car
`drivers/gpu/drm/Kconfig:10` exige `HAS_DMA` et la source DRM est dans le bloc
`if HAS_IOMEM` de `drivers/video/Kconfig`. `olddefconfig` active alors
**46 symboles**, dont :

```
VIRTIO_UML, VIRTIO, VIRTIO_ANCHOR, VIRTIO_DMA_SHARED_BUFFER
UML_DMA_EMULATION, UML_IOMEM_EMULATION, HAS_DMA, HAS_IOMEM, INDIRECT_IOMEM
DRM, DRM_KMS_HELPER, DRM_GEM_SHMEM_HELPER, DRM_CLIENT_SELECTION,
DRM_VIRTIO_GPU, DRM_VIRTIO_GPU_KMS, DRM_BRIDGE, DRM_PANEL,
DRM_PANEL_BRIDGE, DRM_PANEL_ORIENTATION_QUIRKS
DMA_SHARED_BUFFER, UDMABUF, SYNC_FILE, KCMP, IRQ_DOMAIN, GENERIC_PCI_IOMAP
I2C, I2C_BOARDINFO, I2C_HELPER_AUTO, I2C_HID, I3C_OR_I2C, HWMON
VIDEO, HDMI, USB_SUPPORT, USB_ARCH_HAS_HCD
NET_VENDOR_BROADCOM/CADENCE/MELLANOX/MICREL/SEEQ/STMICRO
MOUSE_PS2_SMBUS, MOUSE_PS2_SYNAPTICS_SMBUS, SSB_POSSIBLE, BCMA_POSSIBLE
```

Taille noyau : **estimation, pas une mesure**. La surface ajoutée est le
transport virtio (petit), le cœur DRM/KMS/GEM shmem et virtio-gpu. Le binaire
UML K3-4 fait 9 169 320 octets ; l'ordre de grandeur attendu est **+1 à
2 Mio** strippés. La mesure exacte se fera en G1 par un build de la branche
expérimentale, pas sur K3-4.

Risques connus :

- `HAS_DMA`/`HAS_IOMEM` activent des sous-systèmes entiers (USB, I2C, HWMON,
  HDMI) même sans matériel ; c'est de la surface d'attaque et du poids.
- Le transport `virtio_uml` ne gère pas le protocole vhost-user GPU
  (`VHOST_USER_GPU_*` absent de `arch/um/drivers/vhost_user.h`, qui ne liste
  que MQ, REPLY_ACK, SLAVE_REQ, CONFIG et INBAND_NOTIFICATIONS).
- `DRM_VIRTIO_GPU` sur UML n'est pas une combinaison testée en amont.
- La mémoire partagée vhost-user exclut la zone noyau réservée
  (`uml_reserved`), voir `vhost_user_set_mem_table()` : un buffer dans `.bss`
  ou la pile peut être invisible du backend.

## 2. Réutilisation d'abord

| Composant | Rôle | Licence | Taille | Android/Bionic | Décision |
|---|---|---|---|---|---|
| `arch/um/drivers/virtio_uml.c` | transport virtio/vhost-user | GPL-2.0+ (noyau) | ~1 000 lignes | oui, dans notre noyau | **réutilisé** |
| `libvhost-user` (QEMU) | côté backend vhost-user | LGPL-2.1+ | ~6 000 lignes C | POSIX standard, portage Bionic à faire | candidat pour le protocole backend |
| `vhost-user-gpu` (QEMU) + virglrenderer | backend virtio-gpu | GPL-2.0 / MIT | gros | non testé Android | **écarté** pour G1 (GPL et GPU) |
| `rutabaga_gfx` (crosvm) | GPU virtio, contextes, ressources | BSD-3-Clause | Rust, gros | crosvm tourne sur Android | à évaluer pour la phase GPU |
| `gfxstream` (Android emulator) | rendu hôte virtio-gpu | Apache-2.0 | très gros | oui | à évaluer pour la phase GPU |
| `Sommelier` (ChromeOS) | proxy Wayland/X11 | BSD-3-Clause | ~15 000 lignes C | non, dépend de Mesa/XCB | **référence de conception**, pas dépendance |
| `wlroots` | compositeur invité éventuel | MIT | moyen | oui | option de l'architecture « compositeur invité » |
| `libwayland` | protocole et marshalage | MIT | petit | oui | réutilisé côté invité |
| compositeur Kotlin existant | serveur Wayland Android | MIT (projet) | 2 837 lignes | oui | **réutilisé sans duplication** |
| `Waypipe` 0.11.3 | proxy de référence | GPL-3.0+ | 1,5 Mo | bionic vérifié | **benchmark seulement**, pas dans le produit (licence GPL) |
| `AHardwareBuffer`/gralloc/Surface | présentation Android | plateforme | - | oui | réutilisé |

Ce qui serait écrit maison, avec justification :

- un périphérique virtio minimal et son pilote invité, parce qu'aucun
  périphérique vhost-user existant ne transporte des messages Wayland avec
  descripteurs vers notre compositeur Android sans passer par un GPU ou un
  compositeur invité complet ;
- un agent Debian de proxy Wayland, parce que les proxys existants sont soit
  liés à ChromeOS (Sommelier), soit GPL (waypipe), soit des compositeurs
  complets (wlroots) ;
- un backend natif Android minimal, réutilisant `libvhost-user` si son portage
  Bionic est simple, sinon une implémentation réduite du protocole.

## 3. Périphérique et pilote invité

Deux familles :

1. **virtio-gpu standard** (périphérique et pilote DRM existants) : l'invité
   obtient une carte DRM, un compositeur invité rend dedans, l'hôte affiche.
   Réutilise beaucoup, mais impose un compositeur invité, du rendu logiciel ou
   GPU, et le protocole vhost-user GPU n'est pas implémenté par `virtio_uml`.
   C'est la bonne base pour la phase « bureau complet », pas pour G1.
2. **périphérique virtio minimal dédié au transport Wayland** (recommandé pour
   G1) : deux files (contrôle, mémoire), mémoire invitée déjà partagée par le
   mem table vhost-user, pas de GPU.

Définition proposée pour G1 :

- ID virtio expérimental (plage réservée aux prototypes, documenté), nom
  « debai-wl » ;
- 2 virtqueues : `ctrl` (messages, 64 entrées) et `event` (retours,
  64 entrées) ;
- features négociées : `VERSION_1`, `RING_EVENT_IDX` si le transport les
  expose, bits maison `SLOT_TABLE` et `EVENTFD`;
- espace de configuration : version du protocole (1), nombre de slots max
  (par ex. 256), taille de message max (64 Kio), capacités ;
- messages : en-tête `{type, flags, size, slot_count, seq}` + charge utile +
  IDs de slots ;
- types : `CREATE_SLOT`, `DESTROY_SLOT`, `SEND`, `RECV`, `ACK`, `ERROR` ;
- négociation de capacités par échange de version au premier `SEND`.

Pilote invité : périphérique `misc` `/dev/debai-wl`, ioctls `CREATE_SLOT`
(buffer utilisateur, protections, renvoie un id), `DESTROY_SLOT`,
`SEND_MSG`, `RECV_MSG`, `POLL`/eventfd. Le pilote épingle les pages
(`pin_user_pages`), construit la liste des adresses physiques invitées et la
transmet au backend dans la file `ctrl`.

Agent Debian : un proxy construit sur `libwayland` qui écoute la socket
Wayland utilisée par les applications (`/run/user/0/wayland-0`), traduit les
messages et les descripteurs en slots, et les échange avec `/dev/debai-wl`.
Les applications Wayland restent inchangées.

## 4. Mémoire partagée

Le chemin existe déjà dans `virtio_uml.c` : `setup_physmem()` mappe la RAM
invitée depuis un fichier hôte ; `vhost_user_set_mem_table()` envoie à la
socket vhost-user une région `{guest_addr, user_addr, size, mmap_offset}` avec
le descripteur du fichier. Le backend peut donc `mmap()` les **mêmes pages**
que l'invité, sans copie de transport.

G1 devra démontrer :

- mêmes pages : motif écrit dans un slot invité, hash identique lu par le
  backend Android via le mapping du mem fd ;
- latence eventfd : aller-retour invité → backend → invité, 10 000 échantillons,
  médiane et p99 ;
- débit sur un buffer de 64 Mio, comparé aux 57,14 Mio/s de waypipe ;
- protection : mapping backend en lecture seule pour les buffers d'affichage,
  lecture-écriture seulement pour les zones explicitement déclarées ;
- synchronisation ARM64 : barrières de publication des descripteurs virtuq,
  mémoire UML cohérente (pas de DMA non cohérent), pas d'aliasing de cache ;
- fences : `sync_file`/dma-fence pour les buffers GPU futurs ; en G1, la
  complétion se fait par eventfd ;
- durée de vie : référence par slot, révocation à la fermeture, backend
  tolérant aux IDs périmés ;
- contrôle de flux : crédits par file, nombre de messages en attente borné,
  backpressure noyau, limite mémoire par surface.

## 5. Copies distinguées

| Étape | G1 (SHM) | Futur GPU |
|---|---|---|
| Transport | 0 copie (mmap des mêmes pages) | 0 copie si dmabuf partagé, sinon 1 |
| Composition | 1 copie dans la surface Android (CPU ou GPU) | 1 upload GPU |
| Upload GPU | non applicable | import AHardwareBuffer **non prouvé** |

Un buffer de RAM UML n'est **pas** supposé importable comme
`AHardwareBuffer` : G1 doit d'abord prouver le mapping CMP/CPU, puis une
manipulation matérielle séparée pour l'import GPU. Waypipe, à titre de
comparaison, fait au moins 2 copies utilisateur par image plus le transport.

## 6. Sécurité et robustesse

- Valider chaque descripteur : longueur, offset, alignement, dépassement
  entier, appartenance à la région mémoire déclarée.
- N'accepter que les types de descripteurs attendus (memfd, dma-buf), refuser
  le reste ; borner le nombre de slots et la taille par slot.
- Backend natif dans un **processus séparé** (modèle vhost-user), pas dans le
  processus Android principal ; le tuer proprement à la fermeture.
- Arrêt brutal du backend : le pilote doit rendre les erreurs, révoquer les
  slots et ne pas bloquer la file.
- Clients malformés : fuzzer le protocole du pilote et le backend.
- Compatibilité Wayland standard : le proxy ne doit pas exiger de
  recompilation des applications ; les extensions non gérées passent ou sont
  refusées proprement.

## 7. Mesures prévues

Protocole S2 accepté : 1440×3120, 60 Hz, 60 s, au moins 600 images, 5 runs.
Seuils figés : latence transport médiane < 50 ms, p99 < 100 ms, CPU au repos
< 5 %, CPU hôte sous charge < 50 %, RAM supplémentaire < 300 Mio, arrêt propre
avec fenêtre ouverte < 10 s. La latence réelle entrée → affichage reste
**NON MESURÉE** sans instrumentation adaptée.

Mesures complémentaires : débit graphique en usage normal et en défilement
continu, images perdues, blocages, accumulation de buffers, taille APK,
occupation disque, paquets ajoutés, chauffe batterie sur 10 minutes de charge.
CPU/RAM : processus UML et backend côté Android séparés des statistiques de
l'invité, sans double comptage. Comparaison à waypipe avec le même protocole.

## 8. Architecture proposée et plan G1

Recommandation : pour G1, le périphérique virtio minimal « debai-wl » décrit
en 3, sur le transport `VIRTIO_UML` existant, avec un backend natif séparé qui
mappe la RAM invitée et un agent Debian basé sur `libwayland`. Le compositeur
Kotlin et son entrée restent dans `main`, partagés entre Direct et Launcher ;
Direct ne fait que brancher le transport et l'écran.

Pourquoi pas virtio-gpu en G1 : il impose un compositeur invité complet, ne
donne pas accès aux buffers Wayland de l'application avant composition, et le
protocole vhost-user GPU n'est pas supporté par `virtio_uml`. Il reste la voie
pour le bureau complet et le GPU à long terme.

Plan G1 borné :

1. branche noyau expérimentale distincte de K3-4, avec le diff de config
   ci-dessus et le périphérique minimal ;
2. backend Android minimal (processus natif séparé), mapping du mem fd,
   validation des messages ;
3. agent Debian minimal et programme de test : motif partagé, eventfd,
   débit/latence, comparaison waypipe ;
4. rapports : mêmes pages prouvées, latence/débit mesurés, CPU/RAM, limites,
   et décision Go/No-Go.

Points à arbitrer par Rom avant G1 :

- l'ID virtio expérimental et le nom du périphérique ;
- la licence du backend (MIT compatible avec le projet) et le choix
  libvhost-user (LGPL) ou implémentation réduite ;
- l'autorisation de modifier la config noyau de la branche expérimentale ;
- la cible de la première preuve : SHM CPU seulement, ou import
  AHardwareBuffer dès G1 (risque matériel).
