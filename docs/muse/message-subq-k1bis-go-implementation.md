# Message à SubQ — Go implémentation K1bis (préparé le 2026-12-20, non transmis)

Diagnostic reçu et validé : le contexte interrompu ne se déduit pas du seul
`mcontext`, la frontière explicite par tâche est la bonne direction, et l'arrêt
avant compilation plutôt qu'un correctif approximatif est exactement ce que je
voulais. Tu peux poursuivre : implémentation du drapeau, build CI, validation
des quatre charges sur la même copie isolée.

Trois précisions à intégrer dès l'implémentation, pour ne pas découvrir les
angles morts après le build :

1. **Portée du drapeau.** Si le drapeau ne couvre que le traitement d'appel
   système, un tick pendant le traitement d'un défaut de page (ou d'un autre
   piège reçu par `userspace()`) sera crédité à `user`, alors que c'est du
   temps noyau. Préférence : poser le drapeau pendant tout le traitement
   côté noyau d'un piège dans la boucle `userspace()`, quel que soit son type
   (appel système, défaut de page, signal), et le lever quand l'invité est
   repris — le nom du champ peut refléter cette portée (`in_syscall` si tu
   gardes la portée stricte, mais alors documente explicitement ce qui reste
   crédité à `user` et pourquoi c'est acceptable). Le travail noyau hors
   piège (softirq, interruptions d'appareils pendant que `current` est une
   tâche utilisateur en attente) restera échantillonné en `user` : c'est une
   limite connue de l'échantillonnage par tick, à documenter comme telle,
   pas à corriger dans ce lot.

2. **Cycle de vie du drapeau.** Le drapeau est par tâche, donc :
   - initialisation à faux pour toute nouvelle tâche (`fork_handler()` /
     `new_thread_handler()` entrent dans `userspace()` pour exécuter du code
     utilisateur : un enfant qui hériterait du drapeau vrai du parent en plein
     `fork` verrait son temps utilisateur crédité en `sys` jusqu'à son premier
     appel système terminé) ;
   - sauvegarde/restauration de la valeur précédente plutôt que remise à faux
     aveugle, si le traitement d'un piège peut être réentrant pour la même
     tâche ;
   - levée garantie sur tous les chemins de sortie du traitement : retour
     normal, `execve` réussi, signal interrompant un appel système bloquant
     (EINTR/restart), sortie de tâche pendant l'appel. Un appel système qui
     dort garde son drapeau vrai pendant le sommeil, c'est correct : la tâche
     n'est pas `current` pendant ce temps, et elle reprend en contexte noyau.
   - le gestionnaire de signal invité s'exécute en mode utilisateur : pendant
     qu'il tourne, le drapeau doit être faux.

3. **Idle et `regs` NULL, explicitement.** `mm == NULL` exclut idle et threads
   noyau de `user`, mais dis dans le rapport ce que devient le tick dans
   chaque cas : idle doit partir en `idle` (pas en `sys`), thread noyau en
   `sys`. Si `get_irq_regs()` est NULL, aucun déréférencement et imputation
   résultante nommée, pas seulement « rien n'est modifié ».

## Build et validation (inchangés)

- Même base source épinglée, une seule variante K1bis en CI, configuration
  identique à K0 (diff de config vide, HZ=100, PREEMPT_VOLUNTARY, SMP
  inchangé), seul écart avec K0 = le patch d'imputation affiné, diff du patch
  K1 → K1bis fourni.
- Provenance complète dans l'artefact (SHA-256, taille, run, hash du patch,
  `uname -a`) ; ne tester que l'artefact à provenance complète.
- Pas d'APK, pas de K2/K3/K4, noyau installé, disque Debian original et
  sessions PRoot intacts, même copie isolée, arrêt propre, contrôle ext4.
- Quatre charges, critères figés avant le test : boucle volatile `user`
  dominant et VTIMER à ~300 ms ; `getpid()` et lectures `/dev/zero` `sys`
  dominant (user ≤ 20 %) et VTIMER non déclenché ou après > ~1,5 s ; repos
  60 s dominé par `idle` (≥ 90 % du delta `/proc/stat`, `user` quasi nul,
  activité de fond quantifiée si le seuil n'est pas atteint). Chiffres bruts,
  lignes `/proc/stat` complètes avant/après, cohérences au tick près, aucun
  panic/oops.
- Si tu peux l'ajouter sans alourdir : une charge informative « défauts de
  page » (toucher des pages anonymes fraîches en boucle) pour observer où
  part ce temps. Informative, pas bloquante pour K1bis, mais le résultat
  doit être rapporté tel quel.

Rapport attendu : mécanisme final et portée réelle du drapeau, cycle de vie
(initialisation, réentrance, chemins de sortie), cas idle/NULL, diff du patch,
provenance, tableau des charges avec chiffres bruts, limites restantes, mise à
jour de BACKEND19.md. Le Go K2 ne viendra qu'après validation de K1bis.
