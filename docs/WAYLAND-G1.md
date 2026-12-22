# DebAI Direct · G1 · transport Wayland à mémoire partagée

Rapport de la preuve G1 du transport `debai-wl` (VirtIO UML + vhost-user, sans DRM ni GPU),
sur la branche expérimentale K5. Rien n'est fusionné : ce document accompagne la branche
`feat/debai-direct-spike` et sert à décider d'un Go/No-Go pour G2.

Date : 22 décembre 2026 · Appareil : Samsung SM-S926B (S24+), aarch64, Android 16 (SDK 36), noyau 6.1.157-android14-11.

## 1. Ce qui est prouvé

Un périphérique VirtIO privé `debai-wl` (ID expérimental `0xDEBA1001`, soit 3736735745 en décimal
pour `virtio_uml.device`) expose `/dev/debai-wl` dans l'invité Debian. Le pilote invité alloue des
slots bornés (pages du noyau), les mappe à l'utilisateur, et envoie au backend une liste de
descripteurs `(GPA, longueur)` avec une commande et une graine. Le backend vhost-user, processus
séparé sur Android, lit et écrit ces mêmes pages à travers la RAM invitée partagée : aucun octet des
données n'est copié dans un tampon de transport.

Mesures brutes (invité K5 final, slot 8 MiB, 10 000 échantillons) :

```
DEBAI_WL created id=0 size=8388608
DEBAI_WL read_guest_to_host r=0 local=cd0e5723271d0383 remote=cd0e5723271d0383 bytes=8388608 MATCH
DEBAI_WL write_host_to_guest r=0 remote=88a0f78c60810383 local=88a0f78c60810383 bytes=8388608 content=OK hash=MATCH
DEBAI_WL latency samples=10000 min=83968 median=198912 p95=343040 p99=467456 max=2815488 ns wall_avg_ms=0.373
DEBAI_WL read size=4096 runs=5 best_ms=0.142 best_MiB_s=27.54 mean_MiB_s=16.04
DEBAI_WL write size=4096 runs=5 best_ms=0.114 best_MiB_s=34.21 mean_MiB_s=28.05
DEBAI_WL read size=65536 runs=5 best_ms=0.248 best_MiB_s=252.21 mean_MiB_s=218.96
DEBAI_WL write size=65536 runs=5 best_ms=0.380 best_MiB_s=164.29 mean_MiB_s=141.30
DEBAI_WL read size=1048576 runs=5 best_ms=2.169 best_MiB_s=460.97 mean_MiB_s=380.79
DEBAI_WL write size=1048576 runs=5 best_ms=2.358 best_MiB_s=424.04 mean_MiB_s=389.60
DEBAI_WL read size=4194304 runs=5 best_ms=6.551 best_MiB_s=610.57 mean_MiB_s=592.15
DEBAI_WL write size=4194304 runs=5 best_ms=9.750 best_MiB_s=410.24 mean_MiB_s=390.92
DEBAI_WL stats slots=1 sends=10042 completions=10042 timeouts=0 bytes=110862336
DEBAI_WL failures=0
DEBAI_WL done
```

Les hachages FNV-1a du même contenu coïncident dans les deux sens, et le contenu écrit par le
backend est vérifié octet par octet côté invité (`content=OK`). Le même essai répété donne une
latence médiane de 167 à 199 µs selon la charge de l'écran : la variance est celle de
l'ordonnancement Android, pas du transport.

## 2. Noyau K5

- Branche `k5` du dépôt noyau, base Linux 7.2.0-rc4 (`32e5e10b8`), K3-4 intact et stable.
- Patch unique `patches/uml/debai-wl-g1.patch` : périphérique `drivers/virtio/virtio_debai_wl.c`,
  en-tête UAPI `include/uapi/linux/debai_wl.h`, entrées Kconfig/Makefile.
- Variante `scripts/uml-kernel-variant.sh K5` : mêmes options que K3 (namespaces, SECCOMP,
  SMP 4), plus le patch et `CONFIG_VIRTIO_UML`, `CONFIG_VIRTIO_DEBAI_WL`.

Diff de configuration, symbole par symbole, contre la configuration K3-4 :

| Symbole | K3-4 | K5 | Rôle |
| --- | --- | --- | --- |
| `CONFIG_VIRTIO` | absent | `=y` | cœur bus VirtIO, dépendance |
| `CONFIG_VIRTIO_ANCHOR` | absent | `=y` | sélectionné par `VIRTIO` |
| `CONFIG_VIRTIO_UML` | absent | `=y` | transport vhost-user de UML |
| `CONFIG_VIRTIO_DEBAI_WL` | absent | `=y` | pilote `debai-wl` |

Aucun symbole DRM, DMA-BUF, GPU ou audio n'est ajouté.

Taille mesurée (`vmlinux` aarch64 construit localement, même configuration) : 9 161 864 octets
strippé avec le pilote contre 9 161 568 sans, soit +296 octets sur le fichier ; par section
allouée : `.text` +3 328, `.rodata` +640, `.data` +288, `.eh_frame` +628, `.eh_frame_hdr` +104,
`.init.text` +32, `.exit.text` +28, `.initcall.init` +8, soit +5 056 octets de sections allouées
(l'alignement absorbe le reste dans le fichier). Le noyau reste à ~9,16 Mo.

## 3. Interface et identifiant

- Nom du périphérique : `debai-wl` ; nœud invité : `/dev/debai-wl` (misc, mode 0600).
- ID VirtIO privé expérimental `0xDEBA1001`, défini une seule fois dans l'UAPI
  (`VIRTIO_ID_DEBAI_WL`) et utilisé par la table du pilote ; l'app le passe en décimal
  (`virtio_uml.device=<socket>:3736735745`) car le parseur du noyau n'accepte que `%u`.
- Aucune prétention à une assignation officielle : l'ID n'est pas attribué par la spécification
  VirtIO et ne peut entrer en collision qu'avec un autre ID privé.
- Un seul `open()` à la fois (borne `EBUSY`), 64 slots au plus, 64 MiB par slot, `mmap` par slot
  à l'offset `id × 4 GiB`.

## 4. Backend : choix Rust / rust-vmm

Étude faite avant de choisir :

| Candidat | Licence | Verdict |
| --- | --- | --- |
| `libvhost-user` (QEMU) | **GPL-2.0-or-later** (en-têtes vérifiés) | exclu : incompatible avec une app MIT |
| rust-vmm (`vhost`, `vhost-user-backend`, `vm-memory`, `virtio-queue`) | Apache-2.0 / BSD-3-Clause | retenu |

Le backend `host/vhost` fait 400 lignes au-dessus de rust-vmm. Construit pour Bionic
(aarch64-linux-android, NDK r30, API 29), il fait 486 504 octets strippé et s'exécute réellement
sur le S24+ (`debai-wl: listening on …`, puis négociation vhost-user avec le noyau). Sa
consommation mesurée pendant la charge (20 000 aller-retours de 4 KiB + débits) : 2,31 s de CPU,
soit ~5 % d'un cœur sur 45 s, RSS 12,9 Mo au repos et 21,3 Mo avec un slot de 8 MiB touché ;
aucun échauffement mesurable (batterie 37,2 °C avant et après).

Waypipe 0.11.3, utilisé seulement comme référence de mesure, est GPL-3.0+ : il n'est pas la base
du produit.

## 5. Notifications : files VirtIO ou eventfds de l'agent invité

Le trajet des données n'emprunte pas le canal de l'agent invité (superviseur) :

- le pilote ne fait que `virtqueue_add_outbuf`, `virtqueue_kick`, et attend la completion du
  virtqueue `event` (`debwl_send_locked`) ; le backend ne lit que les files kick/call ;
- les tables de descripteurs montrent des fds distincts : le backend tient ses propres
  `eventfd` et `eventpoll` pour les vrings, tandis que le canal superviseur est le couple
  `supervisor.ubd`/`supervisor.sock` (bloc + socket) de l'invité ;
- le débit du canal superviseur mesuré est de 11,88 MiB/s descendant et 0,11-0,13 MiB/s montant,
  contre 610 MiB/s (lecture 4 MiB) et 410 MiB/s (écriture) sur `debai-wl` : les chiffres sont
  incompatibles avec un passage par l'agent.

## 6. Révocation et nettoyage

- `close()` sans mapping : les slots sont libérés, l'ID est réutilisé au `open` suivant, l'ancien
  slot répond `ENOENT`.
- `close()` avec un mapping vivant : le fichier est retenu par le VMA, un `open` concurrent rend
  `EBUSY` (16) ; les pages mappées restent lisibles et intactes ; après `munmap`, la libération a
  lieu et un nouveau `open` réussit avec 0 slot.
- Mort du backend (`kill -9` du processus vhost) : l'invité continue, un `SEND` rend
  `-ETIMEDOUT` (-110) après 10 s au lieu de bloquer indéfiniment ; `virtio_uml` émet un
  avertissement à `arch/um/drivers/virtio_uml.c:830` (`vu_interrupt`) ; pas de panique noyau.
  Limite : `debai-wl` n'est pas retiré automatiquement dans ce cas, l'appareil reste jusqu'au
  redémarrage de la VM.
- Arrêt de Debian par le bouton de l'app : processus UML et backend terminés, sockets
  `vhost`, `supervisor` et `waypipe-client` supprimées du dossier de l'app. Journal :
  `shutdown: NOT verified (ext4=Ext4State(valid=true, needsRecovery=false) exit=0 acknowledged=false)` :
  le disque est cohérent mais l'extinction n'a pas été accusée par l'invité, ce qui explique
  l'écran de reprise « arrêt non propre » au démarrage suivant ; le journal ext4 est rejoué et
  les données persistent.

## 7. Durcissement

- Validation stricte du protocole dans le backend : taille minimale d'en-tête (48 octets),
  magie et version, `sg_count ≤ 16384` et cohérence avec la longueur du message
  (`< 512 KiB`), `len != 0`, `gpa + len` sans débordement, appartenance de chaque plage à la
  mémoire invitée (`mem.get_slice`), `size ≤ total`, commande connue ;
- côté pilote : `send.size` non nul et ≤ taille du slot, commande `READ`/`WRITE` seulement,
  offset `mmap` multiple de 4 GiB, taille de mapping exacte, réservation `idr` bornée ;
- quota : 64 slots au plus, `ENOSPC` au 65e, tous libérables ;
- cycle de vie : 1 000 créations/envois/destructions, `MemFree` 3 992 624 → 3 993 088 kB
  (+464 kB de bruit) ;
- fuzz déterministe (2 000 ioctls aléatoires : send/destroy/mmap/stats) : aucun crash, l'appareil
  répond encore après, 12 336 messages traités sans timeout ;
- slots concurrents : deux slots mappés en même temps, hachages et contenus indépendants
  vérifiés ;
- barrières ARM64 : les échanges de ring passent par `virtio_ring` (barrières `smp_wmb`/`smp_rmb`
  des availlables/used) ; les pages de slot ne sont synchronisées que par la complétion du
  virtqueue, aucune écriture concurrente n'est faite sur les mêmes octets pendant un SEND.
  Le noyau est SMP 4 vCPU et le backend est un processus séparé du même système.
- Un processus séparé sous le même UID Android n'est pas en soi une frontière de sécurité
  complète : le backend partage l'UID de l'app, et l'isolation réelle repose sur la validation
  des descripteurs et sur le fait que le pilote ne mappe jamais des pages utilisateur
  arbitraires (seulement ses propres slots).

## 8. Comparaisons

| Chemin | Débit |
| --- | --- |
| `debai-wl` lecture 4 MiB | 610 MiB/s (meilleur), 592 moyen |
| `debai-wl` écriture 4 MiB | 410 MiB/s (meilleur), 391 moyen |
| `debai-wl` lecture 1 MiB | 461 MiB/s |
| `debai-wl` lecture 64 KiB | 252 MiB/s |
| waypipe sur TCP (passt) | 57,14 MiB/s |
| canal superviseur | 11,88 MiB/s (desc.) / 0,11-0,13 (mont.) |
| memcpy natif Android (4 MiB) | ~16 800 MiB/s |

À 4 MiB, `debai-wl` est ~10,7× plus rapide en lecture et ~7,2× en écriture que waypipe ; le
plafond reste le memcpy natif d'un facteur ~27, ce qui est cohérent avec un aller-retour par
file et le hachage FNV que le backend fait sur chaque octet.

## 9. Limites restantes

- Un seul `open()` à la fois ; la libération attend `munmap` quand un mapping est vivant.
- Pas de reconnexion automatique après la mort du backend (redémarrage de la VM nécessaire).
- Le backend charge le contrôleur vhost-user via rust-vmm mais ne gère pas encore les
  événements asynchrones (event idx désactivé, 8 tampons d'événements max).
- Le hachage FNV et le motif du backend servent à la preuve, pas au produit : G2 devra
  remplacer ce contenu par des messages Wayland et des buffers réels.
- Le disque reste en journal ext4 à rejouer après un arrêt non accusé.
- L'APK Direct embarque encore du code du launcher : dette connue à extraire.

## 10. Go / No-Go pour G2

**Go, avec les réserves ci-dessus.** Les critères de G1 sont remplis : mêmes pages dans les deux
sens avec hachages égaux, zéro copie de données dans le transport, débit très supérieur à
waypipe, latence médiane sous 200 µs, révocation et quotas vérifiés, fuzz sans crash, mort du
backend et arrêt maîtrisés, taille noyau négligeable. Les points à traiter en G2 avant toute
intégration produit : gestion de la perte du backend, vrai contenu Wayland au lieu du motif de
preuve, et extraction du code launcher. Rien n'est fusionné ni publié.
