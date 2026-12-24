```text
SubQ, porte d'entrée G2 à clôturer rapidement, puis feu vert pour
le véritable prototype graphique G2 dans le périmètre convenu.
K3-4 intact, K5 expérimental, aucune fusion ni publication sans
l'accord de Rom. Pas de G3, GPU, Vulkan ou DMA-BUF.

CLÔTURE DE LA PORTE D'ENTRÉE, d'abord :
- Capturer les sorties brutes du test de disparition du backend
  sur le noyau K5 final, redirigées vers hostfs, pas seulement en
  capture d'écran.
- Clarifier le code d'erreur : -6 = ENXIO, -19 = ENODEV. Dire
  lequel le pilote rend réellement après la perte du backend,
  corriger code, tests et documentation pour un seul code
  cohérent et nommé.
- Prouver l'échec immédiat des opérations suivantes après le
  premier ETIMEDOUT (durées mesurées, pas seulement inférées).
- Vérifier que WebSocketConnectTest.fallsBackQuickly échoue déjà
  sur la version de référence dans le même environnement, pour
  exclure formellement une régression.

G2 — PROTOTYPE GRAPHIQUE :
Objectif : afficher et contrôler de véritables applications
Wayland standards depuis Debian UML, exclusivement via debai-wl,
sans Waypipe ni TCP/passt pour le transport graphique.
- Agent Wayland Debian sans Waypipe, applications standards non
  modifiées, buffers partagés via debai-wl, régions modifiées,
  clavier/tactile/souris.
- Utilisation directe de la RAM invitée pour le wl_shm_pool du
  compositeur Android privilégiée si faisabilité confirmée, avec
  garanties : traduction GPA → offset hôte correcte et prouvée,
  contiguïté et alignement 16 KiB des buffers, validation stricte
  des tailles/offsets/stride avant mmap, synchronisation et durée
  de vie pool/release/slot, libération après fermeture ou crash,
  aucun accès non autorisé à la RAM invitée, fd jamais exposé à
  une application.
- Réserves déjà enregistrées : disjoncteur agent après premier
  échec backend, priorité du chemin d'arrêt, étiquette K5
  honnête, mode debai-wl sans démarrage de waypipe, gardes
  PRoot/OpenCode revérifiées avant/après campagne.
- Compositeur Android mutualisé conservé, infrastructure
  réutilisable dans DebAI Launcher, sans duplication.
- Preuve matérielle S24+ : foot puis application graphique non
  terminale en fenêtre native, rotation/redimensionnement,
  arrière-plan et reprise, écran éteint/rallumé,
  fermeture/réouverture sans redémarrer Debian, deux clients si
  possible, arrêt propre fenêtre ouverte.
- Mesures comparatives sérieuses, protocole écrit avant les
  chiffres, seuils déjà définis : FPS et régularité, images
  perdues, latence transport médiane < 50 ms p99 < 100 ms,
  latence entrée→affichage instrumentée ou NON MESURÉE, CPU
  Android et invité séparés sans double comptage (repos < 5 %
  d'un cœur), RAM supplémentaire < 300 Mio, température/chauffe
  en charge prolongée, copies comptées par type, arrêt propre
  fenêtre ouverte < 10 s, comparaison Waypipe 57,14 Mio/s à
  charge identique, cible 60 FPS résolution native sans masquer
  les limites.

Rapport G2 avec captures, sorties brutes, mesures, écarts aux
seuils et limites, verdict Go/No-Go G3 proposé et argumenté.
Décision à Rom. Priorité à la performance, à la stabilité et à
la simplicité de l'architecture.
```
