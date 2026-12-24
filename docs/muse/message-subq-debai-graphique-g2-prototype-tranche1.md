```text
SubQ, conditions d'entrée G2 closes et vérifiées sur le noyau
final de la CI 50964675605. Rom donne le feu vert pour le
prototype images G2, tranche 1 bornée : agent Wayland Debian +
foot en fenêtre native via debai-wl, sans Waypipe.

Périmètre tranche 1 :
- Agent invité : serveur Wayland minimal pour applications
  standards non modifiées, buffers par surface via debai-wl,
  régions modifiées préservées, libération des buffers,
  synchronisation, isolation et limites mémoire par surface.
- Compositeur Android existant mutualisé consommant le
  wl_shm_pool sur le fd de la RAM invitée, avec les réserves déjà
  enregistrées : traduction GPA → offset fichier mémoire hôte
  prouvée, contiguïté et durée de vie pool/release/slot,
  alignement 16 KiB, validation stricte avant mmap, fd jamais
  exposé à une application, disjoncteur agent après premier échec
  backend, priorité du chemin d'arrêt, étiquette K5 honnête,
  mode debai-wl sans démarrage de waypipe.
- Preuve matérielle S24+ : foot en fenêtre native, texte lisible,
  clavier et tactile, redimensionnement/rotation sans crash ni
  image figée, fermeture/réouverture sans redémarrer Debian,
  arrêt propre fenêtre ouverte, gardes PRoot/OpenCode avant/après,
  sortie de preuve redirigée vers hostfs (pas seulement capture
  d'écran du terminal).
- Premières mesures, protocole écrit avant les chiffres : FPS et
  régularité sur défilement, latence transport, CPU Android et
  invité séparés, RAM supplémentaire, copies comptées par type,
  comparaison waypipe 57,14 Mio/s à charge identique. Latence
  entrée→affichage instrumentée ou NON MESURÉE.

Hors tranche 1 : application graphique non terminale, deux
clients, souris, arrière-plan/écran éteint prolongés, G3, GPU,
Vulkan, DMA-BUF, audio. Rapport tranche 1 avec captures, sorties
brutes, mesures et limites, puis arrêt et arbitrage de Rom avant
la tranche 2. Aucune fusion ni publication sans son accord.
```
