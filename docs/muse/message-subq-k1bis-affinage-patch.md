# Message à SubQ — K1bis : affinage du patch d'imputation avant K2
# Préparé le 2026-12-20, non transmis. À ne coller qu'après validation de Rom.

Le complément K1 est exactement le test qu'il fallait, et son verdict est net :
K1 réconcilie /proc/stat, getrusage et CLOCK_PROCESS_CPUTIME_ID, le timer
virtuel suit le temps CPU, l'échelle est saine (CLK_TCK=100, deltas isolés de
2,50–2,52 s égaux à getrusage), la provenance est complète. Mais les trois
charges — boucle volatile, syscall(SYS_getpid), lectures /dev/zero — sont
créditées à user avec sys = 0, et VTIMER se déclenche dès ~0,31–0,33 s même sur
les charges système. La réserve « tick pendant un appel système crédité à
l'utilisateur » est confirmée par la mesure. K1 n'est donc pas définitivement
validé, et K2 attendra : je valide l'affinage du patch d'imputation avant K2.

## Objectif K1bis

Déterminer `is_user` depuis le contexte réellement interrompu par le tick, pas
seulement depuis l'existence d'un `mm` (le patch actuel force
`regs->regs.is_user = true` dès que `regs` existe, ce qui crédite tout à user).
Quatre contextes à distinguer et à documenter dans le rapport, avec les
fichiers/fonctions UML concernés :

1. exécution en mode utilisateur invité → `user` ;
2. exécution noyau invité, notamment pendant un appel système → `sys` ;
3. tâche idle / inactivité → `idle`, ni `user` ni `sys` ;
4. thread noyau sans `mm`, et cas `get_irq_regs()` NULL → pas de panic, imputation
   justifiée explicitement.

Si le contexte interrompu n'est pas déterminable de façon fiable dans UML (le
tick arrive comme signal hôte), le dire honnêtement et proposer les alternatives
réelles (comptabilité aux frontières d'entrée/sortie d'appel système,
horodatages par tâche, etc.) plutôt qu'un bricolage silencieux. Je préfère un
« voici la limite et les options » à un patch qui a l'air juste sur un seul test.

## Build

- Même base source épinglée (`zalexdev/linux-um-arm64@32e5e10b`), même chaîne
  GitHub Actions, une seule variante K1bis.
- Configuration identique à K0 : diff de config K0/K1bis vide, HZ=100,
  PREEMPT_VOLUNTARY, SMP inchangé. Le seul écart avec K0 doit être le patch
  d'imputation affiné ; le seul écart avec K1, l'affinage lui-même (fournir le
  diff entre les deux versions du patch).
- Provenance complète dans l'artefact : SHA-256 et taille du binaire, run,
  SHA-256 du patch, `uname -a` attendu. Ne tester que l'artefact à provenance
  complète.
- Pas d'APK, pas de K2, pas de modification du noyau installé, du disque Debian
  original ni des sessions PRoot. Même copie isolée, arrêt propre, contrôle ext4.

## Validation matérielle (même protocole, critères figés avant le test)

Charges calibrées à 2,5 s, chiffres bruts, lignes `/proc/stat` complètes
avant/après chaque charge (toutes colonnes, idle compris), `getrusage`,
`CLOCK_PROCESS_CPUTIME_ID`, VTIMER 300 ms :

1. Boucle utilisateur volatile : `user` dominant (sys ≤ 20 % du CPU du
   processus), VTIMER déclenché à ~300 ms.
2. `syscall(SYS_getpid)` en boucle : `sys` dominant (user ≤ 20 %), VTIMER non
   déclenché pendant la charge, ou déclenché après plus de ~1,5 s de temps
   mural.
3. Lectures `/dev/zero` : `sys` dominant (user ≤ 20 %), VTIMER idem.
4. Repos : 60 s sans tâche, delta `/proc/stat` dominé par `idle` (≥ 90 % du
   delta total, `user` quasi nul) ; si l'activité de fond de l'invité empêche
   ce seuil, la quantifier au lieu de l'absorber.
5. Cohérences : deltas `/proc/stat` égaux à `getrusage` au tick près,
   `CLOCK_PROCESS_CPUTIME_ID` cohérent, démarrage/arrêt propres, ext4 valide,
   aucun panic/oops dans dmesg (garde-fou `regs` NULL inclus).

Critère de validation K1bis : les cinq points verts. Un point ambigu se
rapporte comme ambigu, avec la mesure discriminante suivante nommée, plutôt
qu'en conclusion forcée. Le Go K2 ne viendra qu'après cette validation.

## Rapport attendu

Mécanisme d'imputation expliqué (contexte interrompu, idle, NULL), diff du
patch K1 → K1bis, provenance complète, tableau des quatre charges avec chiffres
bruts, limites restantes honnêtement documentées, et mise à jour de
BACKEND19.md. K2 non lancé, en attente de mon accord explicite.
