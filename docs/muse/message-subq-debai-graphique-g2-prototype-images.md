```text
SubQ, G1 validé sur matériel par Rom. Feu vert pour G2 avec les
conditions d'entrée ci-dessous. Pas de G3, GPU, Vulkan, DMA-BUF
ou audio dans ce lot. Aucune fusion ni publication sans l'accord
de Rom. K3-4 reste la référence stable, infrastructure mutualisée
DebAI Direct / DebAI Launcher.

État vérifié par Muse sur GitHub le 2026-12-22 : branche
feat/debai-direct-spike à 1819bd65, rapport docs/WAYLAND-G1.md.
Mêmes pages prouvées dans les deux sens, latence médiane 199 µs
(p95 343, p99 467, max 2,8 ms, 10 000 échantillons), débit
610/410 Mio/s à 4 Mio hachage FNV inclus contre 57,14 Mio/s
waypipe, noyau K5 +4 symboles/+5 056 octets alloués, backend
rust-vmm 486 504 octets. CI verte selon ton rapport (run
50940016557), non revérifiée indépendamment par Muse.

CONDITIONS D'ENTRÉE, avant le prototype images :
1. Corriger la régression de l'arrêt propre : retrouver les
   garanties du lot 1 (arrêt accusé acknowledged=true, ext4
   propre, aucune récupération ni écran de reprise après un arrêt
   normal), ou rapporter la cause prouvée et arrêter.
2. Traiter la disparition du backend VirtIO : détection rapide
   (timeout SEND de 10 s incompatible avec le graphique, borne
   courte documentée), libération des ressources, sortie explicite
   des opérations en attente, politique de reconnexion documentée.
   Une panne graphique ne doit pas tuer Debian.
3. Revérifier les gardes PRoot/OpenCode du Launcher avant/après
   sur l'appareil ; corriger la provenance matérielle (S24+ sous
   Android 16, version effective relevée, pas Android 14) ;
   compilation des deux variantes, graphique éteint par défaut,
   terminal lot 1 non régressé.

G2 — PROTOTYPE IMAGES, une fois les trois points validés :
- Agent Wayland Debian sans Waypipe, applications Wayland
  standards non modifiées, buffers partagés via debai-wl, régions
  modifiées uniquement lorsque possible, libération des buffers,
  synchronisation, isolation par surface/application, limites
  mémoire par surface.
- Compositeur Android existant mutualisé, sans duplication, sans
  embarquer les composants launcher dans Direct au-delà de la
  dette déjà connue. Clavier, tactile et souris.
- Preuve : foot puis application graphique non terminale en
  fenêtre native, rotation et redimensionnement dynamique,
  passage en arrière-plan et reprise, écran éteint/rallumé,
  fermeture/réouverture sans redémarrer Debian, deux clients si
  possible, arrêt propre fenêtre ouverte, reprise après arrêt non
  propre graphique éteint par défaut.
- Copies distinguées et comptées : transport (cible 0),
  composition, upload GPU. AHardwareBuffer non supposé.
- Robustesse : clients malformés, offsets/tailles invalides,
  descripteurs incorrects, arrêts brutaux backend/agent/app.

MESURES, seuils précédemment définis conservés, viser 60 FPS à
résolution native sans masquer les limites : FPS et régularité
des images, images perdues, latence transport médiane < 50 ms et
p99 < 100 ms, latence entrée→affichage instrumentée ou NON
MESURÉE, CPU Android et invité séparés sans double comptage
(repos fenêtre ouverte < 5 % d'un cœur), RAM supplémentaire
< 300 Mio, température et chauffe en charge prolongée, débit par
taille de région modifiée, nombre réel de copies, arrêt propre
fenêtre ouverte < 10 s, comparaison avec Waypipe à charge
identique (57,14 Mio/s).

Rapport G2 avec sorties brutes, captures, mesures, écarts aux
seuils et limites, verdict Go/No-Go G3 proposé et argumenté.
Décision à Rom. Priorité à la stabilité, aux performances et à
la qualité de l'architecture définitive.
```
