```text
SubQ, nouveau lot G2, budget frais. État vérifié par Muse :
branche feat/debai-direct-spike à 5beed583, clarification des
codes d'erreur consignée dans docs/WAYLAND-G2-ENTRY.md
(-ETIMEDOUT -110 puis -ENODEV -19, -ENXIO jamais produit par
debai-wl). Rien fusionné ni publié.

1. Terminer la clôture de la porte d'entrée :
- Sorties brutes du test de disparition du backend sur noyau K5
  final, redirigées vers hostfs et relues depuis l'invité.
- Durées réelles mesurées de chaque envoi après le premier
  ETIMEDOUT, prouvant l'échec immédiat.
- Expliquer l'origine du r=-6 observé dans la sortie du programme
  de preuve, ou corriger ce programme pour qu'il nomme le code
  réellement rendu.
- WebSocketConnectTest.fallsBackQuickly sur la version de
  référence, même proot, worktree séparé.

2. Prototype graphique G2, périmètre déjà validé par Rom :
applications Wayland standards depuis Debian UML exclusivement
via debai-wl, sans Waypipe ni TCP/passt ; agent Wayland Debian,
buffers partagés, régions modifiées, clavier/tactile/souris ;
wl_shm_pool sur RAM invitée privilégié avec garanties GPA →
offset hôte prouvée, contiguïté, alignement 16 KiB, validation
stricte tailles/offsets/stride, synchronisation et durée de vie,
libération après fermeture ou crash, aucun accès non autorisé,
fd jamais exposé à une application ; compositeur Android
mutualisé, réutilisation Launcher préparée ; réserves déjà
enregistrées (disjoncteur agent, priorité arrêt, étiquette K5,
mode debai-wl sans waypipe, gardes PRoot avant/après).
Preuve matérielle foot puis application graphique, cycle de vie
Android, puis mesures comparatives aux seuils déjà définis
(FPS/régularité, latence transport médiane < 50 ms p99 < 100 ms,
entrée→affichage instrumentée ou NON MESURÉE, CPU séparés,
repos < 5 % d'un cœur, RAM supp. < 300 Mio, copies par type,
arrêt fenêtre ouverte < 10 s, comparaison Waypipe 57,14 Mio/s,
cible 60 FPS natif sans masquer les limites).
Pas de G3/GPU/Vulkan/DMA-BUF/audio. K3-4 intact, K5
expérimental, aucune fusion ni publication sans l'accord de Rom.
Rapport avec captures, sorties brutes, mesures, limites et
verdict Go/No-Go G3 proposé. Décision à Rom.
```
