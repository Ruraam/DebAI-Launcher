```text
SubQ, session fraîche, lot unique : prototype graphique G2.
État figé vérifié par Muse : branche feat/debai-direct-spike à
32da4ac3, porte d'entrée G2 clôturée avec preuves sur l'appareil
(docs/WAYLAND-G2-ENTRY.md), rien fusionné ni publié. Ne pas
refaire la porte d'entrée.

Objectif validé par Rom : afficher et contrôler de véritables
applications Wayland standards depuis Debian UML, exclusivement
via debai-wl, sans Waypipe ni TCP/passt pour le transport
graphique. Pas de G3, GPU, Vulkan, DMA-BUF ni audio. K3-4
intact, K5 expérimental, aucune fusion ni publication sans
l'accord de Rom.

- Agent Wayland Debian sans Waypipe, applications standards non
  modifiées, buffers partagés via debai-wl, régions modifiées,
  clavier/tactile/souris.
- wl_shm_pool du compositeur Android créé directement sur le fd
  de la RAM invitée à l'offset du slot, privilégié si faisabilité
  confirmée, avec garanties : traduction GPA invitée → offset
  hôte prouvée, contiguïté et alignement 16 KiB, validation
  stricte tailles/offsets/stride avant mmap, synchronisation et
  durée de vie pool/release/slot, libération après fermeture ou
  crash, aucun accès non autorisé à la RAM invitée, fd jamais
  exposé à une application.
- Réserves déjà enregistrées : disjoncteur agent après premier
  échec backend (-ETIMEDOUT -110 puis -ENODEV -19), priorité du
  chemin d'arrêt, étiquette K5 honnête, mode debai-wl sans
  démarrage de waypipe, gardes PRoot/OpenCode revérifiées
  avant/après campagne, graphique éteint par défaut, terminal
  lot 1 non régressé, compilation des variantes après toute
  modification partagée.
- Compositeur Android mutualisé conservé sans duplication,
  infrastructure réutilisable dans DebAI Launcher.
- Preuve matérielle S24+ : foot puis application GTK en fenêtre
  native, rotation/redimensionnement,
  arrière-plan et reprise, écran éteint/rallumé,
  fermeture/réouverture sans redémarrer Debian, deux clients si
  possible, arrêt propre fenêtre ouverte. Sorties de preuve
  redirigées vers hostfs quand le terminal ne suffit pas.
- Mesures comparatives, protocole écrit avant les chiffres,
  seuils déjà définis : FPS et régularité, images perdues,
  latence transport médiane < 50 ms p99 < 100 ms, latence
  entrée→affichage instrumentée ou NON MESURÉE, CPU Android et
  invité séparés sans double comptage (repos < 5 % d'un cœur),
  RAM supplémentaire < 300 Mio, température/chauffe en charge
  prolongée, copies comptées par type, arrêt propre fenêtre
  ouverte < 10 s, comparaison Waypipe 57,14 Mio/s à charge
  identique, cible 60 FPS résolution native sans masquer les
  limites.

Rapport G2 avec captures, sorties brutes, mesures, écarts aux
seuils, limites et verdict Go/No-Go G3 proposé et argumenté.
Décision à Rom. Priorité à la performance, à la stabilité et à
la simplicité de l'architecture. Si le budget de session
s'épuise, rapport d'avancement honnête avec état exact, jamais
de prototype partiel présenté comme complet.
```
