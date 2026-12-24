# Message à SubQ — K1bis : vérité terrain avant comptabilisation aux frontières
# Préparé le 2026-12-20, non transmis. À ne coller qu'après validation de Rom.

K1bis progresse réellement : sys n'est plus nul, idle est séparé (93,3 % au
repos), les compteurs se réconcilient, l'arrêt est propre. Mais avant de passer
à la comptabilisation aux frontières entrée/sortie — un mécanisme plus lourd,
avec une mesure par appel système — je veux établir un point que le rapport ne
tranche pas : quelle est la répartition réelle du CPU entre processus noyau
UML et stub utilisateur pendant une charge getpid() ?

Le critère « user ≤ 20 % sur charge d'appels système » vient du comportement
d'un Linux natif. Dans UML, chaque appel système traverse le stub, le mécanisme
de piège (seccomp/ptrace) et deux processus hôtes ; le traitement noyau de
getpid() lui-même est trivial. Il est donc possible qu'une partie des ~90 %
crédités à user soit réelle — coût du stub et des transitions côté utilisateur
— et pas seulement le biais de livraison du tick-signal que tu décris. Les deux
hypothèses prédisent le même tableau actuel, mais pas la même suite : si le
CPU est réellement côté stub, la comptabilisation aux frontières donnera
aussi ~90 % user, correctement, et on aura construit un mécanisme lourd pour
« échouer » au même critère mal calibré.

## Diagnostic demandé (sans rebuild, même copie isolée, K1bis actuel)

1. **Vérité terrain hôte.** Pendant la charge getpid() de 2,5 s (et si possible
   /dev/zero), relever côté Android, avant/après, les temps CPU hôtes du
   processus noyau UML et du processus stub de la tâche invitée
   (`/proc/<pid>/stat`, utime+stime, ou équivalent accessible au superviseur).
   Rapport attendu : part du CPU hôte consommée par le processus noyau contre
   le stub pendant la charge. C'est la référence à laquelle l'imputation
   invitée doit être comparée, pas un objectif importé du natif.

2. **Charge à travail noyau dominant.** Même protocole, mais une charge où le
   travail noyau invité domine sans ambiguïté la boucle utilisateur : par
   exemple lectures /dev/zero par blocs de plusieurs Mio (copie noyau vers
   l'utilisateur), ou écritures /dev/null par gros blocs. Si l'imputation
   bascule alors en sys dominant, le drapeau fonctionne et le critère getpid
   était mal calibré pour UML. Si elle reste à ~90 % user malgré un travail
   noyau dominant, le biais de livraison du tick-signal est confirmé
   quantitativement et la comptabilisation aux frontières se justifie.

3. **Repos.** Le repos 60 s donne idle 93,3 %, user 5,2 %, sys 1,6 %,
   superviseur 2,7 %, tâches 1,56 s : préciser ce que recouvrent ces 5,2 %
   user (superviseur + tâches de fond ?) pour clore le critère « user quasi
   nul » en connaissance de cause.

4. **Provenance.** Corriger le défaut relevé : le fichier de provenance du
   workflow cite le hash du patch K1 pour K1bis. Le hash publié dans
   BACKEND19.md (56f5393b…) doit être celui que l'artefact déclare.

Périmètre : aucun rebuild, pas de K2, APK/noyau installé/disque original/
sessions PRoot intacts, arrêt propre et contrôle ext4. Rapport avec chiffres
bruts, mise à jour de BACKEND19.md.

À l'issue du diagnostic, trois suites possibles, et je trancherai avec les
chiffres : recalibrer le critère sur la vérité terrain UML et valider K1bis ;
passer à la comptabilisation aux frontières (K1ter) si le biais est confirmé ;
ou documenter la limite et donner le Go K2 en gardant la répartition user/sys
comme dette connue du noyau final.
