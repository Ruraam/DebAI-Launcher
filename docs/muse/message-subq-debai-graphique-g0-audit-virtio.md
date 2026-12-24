```text
SubQ, nouvelle orientation graphique DebAI validée par Rom :
Waypipe n'est plus la fondation graphique de DebAI Direct et
DebAI Launcher. Il reste preuve de faisabilité et référence de
benchmark (transport TCP/passt mesuré à 57,14 Mio/s), à retirer du
produit final une fois la nouvelle infrastructure validée.
Fondation visée : VirtIO UML + vhost-user + mémoire partagée,
mutualisée entre les deux variantes, 60 FPS à résolution native
comme cible principale, 120 Hz exploratoire.

Feu vert pour G0 uniquement : audit, aucun code produit, aucun
changement de noyau installé, K3-4 reste la référence stable.

G0 — AUDIT, RAPPORT AVANT TOUT CODE
1. Config réelle : état exact des options virtio, vsock, DRM,
   DMA-BUF, memfd dans le noyau K3-4 et dans l'arbre source ;
   diff de config minimal pour activer CONFIG_VIRTIO_UML et ses
   dépendances, taille noyau estimée, risques connus.
2. Réutilisation d'abord : inventaire des implémentations
   existantes réutilisables (backend vhost-user, libvhost-user,
   rutabaga, Sommelier, composants Wayland, compositeur Android
   existant) avec licence, taille, état Bionic/Android, et ce qui
   devrait être écrit maison et pourquoi. Aucun équivalent maison
   sans justification face à l'existant.
3. Périphérique et pilote invité : CONFIG_VIRTIO_UML seul n'est pas
   un périphérique graphique. Définir précisément le dispositif
   virtio retenu (existant ou custom), le pilote invité, son
   interface avec l'agent Debian, le protocole (files, slots,
   messages, versions, négociation de capacités).
4. Mémoire partagée : comment les régions invitées arrivent au
   backend Android (descripteurs, mmap, protections), ce que G1
   devra démontrer (mêmes pages des deux côtés, latence eventfd),
   synchronisation ARM64, fences, durée de vie des buffers,
   contrôle de flux, limites mémoire par surface.
5. Copies distinguées : transport, composition, upload GPU.
   Ne pas supposer qu'un buffer de RAM UML est importable comme
   AHardwareBuffer : preuve matérielle spécifique à prévoir.
6. Sécurité et robustesse : clients malformés, offsets invalides,
   débordements, descripteurs incorrects, arrêts brutaux du
   backend ; backend natif isolé du processus principal Android si
   pertinent ; compatibilité Wayland standard sans recompilation
   des applications autant que possible.
7. Mesures prévues : latence réelle entrée→affichage, régularité
   et perte d'images, CPU, RAM, chauffe en charge prolongée,
   comparaison à Waypipe même protocole.
8. Proposition d'architecture argumentée (performance, sobriété,
   sécurité, maintenabilité) et plan G1 borné : branche noyau
   expérimentale distincte de K3-4, backend minimal, preuve mêmes
   pages + débit/latence eventfd contre 57,14 Mio/s.

Gardes inchangées : aucune fusion, publication ou installation
sans validation de Rom ; gardes PRoot/OpenCode intactes ;
graphique éteint par défaut ; compilation des deux variantes
après toute modification partagée. Rapport G0, puis arrêt et
arbitrage de Rom avant G1.
```
