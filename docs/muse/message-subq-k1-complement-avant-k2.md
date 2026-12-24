# Message à SubQ — complément K1 avant K2 (préparé le 2026-12-20, non transmis)

K1 est convaincant pour la boucle utilisateur : l'imputation bascule de `sys` (K0)
vers `user` (K1), `getrusage` suit, et `ITIMER_VIRTUAL`/`SIGVTALRM` se déclenche
enfin au temps virtuel demandé. Avant de lancer K2, je veux fermer proprement
l'étape 1 avec un complément court, sans rebuild et sans toucher à l'APK, au
noyau de référence, au disque Debian original ni aux sessions PRoot. Même copie
isolée, arrêt propre et contrôle ext4 comme pour K0/K1.

## 1. Charge « appel système pur » sur K1 (la réserve restante)

La réserve « tick pendant un appel système crédité à l'utilisateur » n'est pas
tranchée par la boucle bash. Test discriminant, dans un petit programme C :

- boucle d'appels système purs : `getpid()` en boucle (vrai appel système sous
  glibc moderne, pas de vDSO — éviter `clock_gettime`, qui est en vDSO),
  résultat accumulé dans une variable `volatile` pour empêcher l'optimisation ;
- durée calibrée à environ 2 à 3 s de temps mural, pour dépasser largement la
  résolution du tick (HZ=100) ;
- si c'est rapide à ajouter : même mesure avec `read()` répété sur `/dev/null`
  déjà ouvert, pour distinguer l'entrée/sortie d'appel système du travail VFS ;
- mesures dans le même processus, avant/après : `getrusage(RUSAGE_SELF)`
  (`ru_utime`, `ru_stime`), `CLOCK_PROCESS_CPUTIME_ID`, temps mural
  `CLOCK_MONOTONIC` ;
- en plus : armer `ITIMER_VIRTUAL` à 300 ms pendant la charge `getpid()` — il ne
  compte que le temps utilisateur, donc il ne doit pas se déclencher rapidement
  si l'imputation est correcte.

Critère fixé avant le test : sur la charge `getpid()`, `sys` doit dominer
largement `user` dans `getrusage` (l'essentiel du CPU du processus), et
`SIGVTALRM` ne doit pas arriver au bout de ~300 ms de temps mural. K0 n'a pas
besoin d'être refait pour ce point : il imputait tout à `sys`, il ne discrimine
rien ici.

## 2. Éclaircir les chiffres `/proc/stat`

Le tableau donne, après la boucle CPU, `sys +12182` (K0) et `user +12377`,
`sys +27` (K1), alors que `getrusage` de la même boucle donne environ 0,43 à
0,49 s. À `CLK_TCK=100`, un delta isolé autour d'une boucle de ~0,5 s devrait
être de l'ordre de 50 ticks, pas de 12 000. Deux explications possibles : le
delta couvre en fait toute la session (démarrage + suite de charges), ou
l'échelle/unité n'est pas celle attendue. Merci de préciser, chiffres bruts à
l'appui :

- valeurs brutes complètes de la ligne `cpu` de `/proc/stat` avant et après la
  boucle, prises immédiatement autour d'elle ;
- `getconf CLK_TCK` dans l'invité ;
- durée murale de la boucle mesurée dans le même programme ;
- si le delta de 12 000 couvrait la session entière, le dire explicitement et
  donner quand même le delta isolé autour de la boucle.

L'attribution (user contre sys) est démontrée ; c'est l'échelle absolue qui doit
être réconciliée, sinon `top`/`htop` afficheront des pourcentages faux même avec
la bonne imputation.

## 3. Provenance complète du K1 testé

Le rapport cite un hash tronqué (`756cfec0…`) et un noyau `…-dirty`. Pour
l'archive de validation, merci de publier :

- SHA-256 complet du binaire K1 réellement chargé sur l'appareil, sa taille et
  l'identifiant du run GitHub Actions qui l'a produit ;
- comparaison avec le premier build K1 (SHA-256 commençant par `153616f5`,
  8 166 296 octets, artefact sans provenance) : même binaire ou binaire
  différent, et si différent, pourquoi (horodatages, chemins, etc.) ;
- hash du patch `cpu-accounting` appliqué et confirmation que le diff de
  configuration K0/K1 est vide, donc que le `-dirty` correspond exactement à ce
  patch et à rien d'autre ;
- `uname -a` complet de K0 et K1.

## 4. Détail d'archive

Le haut du rapport montre `UML_BACKEND_POWERDOWN_OK`, `EXIT=0`, puis
« Exit code: 1 ». Merci de préciser ce que recouvre ce code 1 (commande externe
`adb`/`run-as`/`tail` ?) pour qu'il ne soit pas relu plus tard comme un échec
d'arrêt de l'invité.

## Périmètre

- Pas de rebuild, pas de K2, pas d'APK, pas de modification du disque original.
- Rapport avec chiffres bruts, pas seulement les conclusions.
- Si le complément confirme l'imputation `sys` sur charge d'appels système et
  réconcilie l'échelle `/proc/stat`, K1 sera validé et je donnerai le Go pour K2.
  Si l'imputation syscall part en `user`, on corrige le patch avant K2 plutôt
  qu'après, pour ne pas invalider les mesures K2.
