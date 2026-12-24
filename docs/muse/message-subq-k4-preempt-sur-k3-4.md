# Message à SubQ — K4 PREEMPT sur base K3-4
# Préparé le 2026-12-21, non transmis. À ne coller qu'après validation de Rom.

K3 est lu : stabilité verte aux trois configurations, K3-2 écarté
(fork+exec +47 % contre K2 pour +16 % de parallèle, mauvais échange),
K3-4 retenu comme candidat (+36 % de parallèle contre K2, fork+exec
+29 %, variance élevée, load hôte 17-19 pendant les bancs). K2 reste la
solution de secours. Go pour K4, l'étape PREEMPT, empilée sur K3-4 :
c'est l'interaction SMP + PREEMPT du noyau final qu'on veut mesurer,
pas l'effet PREEMPT isolé sur un noyau UP qu'on ne livrera pas.

Base : K3 (noyau 63a15406…f8a0c9, 9 169 320 octets, config
6cb0aed8…81ddb, run 50672677900, patch K1bis 56f5393b…fc40, source
épinglée 32e5e10b, HZ=100, SMP NR_CPUS=4, seccomp=on, ncpus=4).
Seul écart K3 -> K4 : PREEMPT complet au lieu de PREEMPT_VOLUNTARY,
et les options qui en découlent automatiquement. Diff de configuration
complet publié, assertions olddefconfig bruyantes, provenance complète.
HZ inchangé. Pas d'APK, disque original et sessions PRoot intacts,
copie isolée, harnais privé.

Validation matérielle, K4-4 contre K3-4, mêmes tâches, mesures
alternées dans la même session pour neutraliser le biais d'ordre et
de charge hôte du rapport K3 (load 17-19, alternance partielle) :
1. Stabilité : au moins 3 cycles démarrage/arrêt propres, ext4 valide,
   POWERDOWN_OK, EXIT=0, aucun panic/oops/résiduel, nproc=4.
2. Réactivité, le critère principal de PREEMPT : latence sous charge.
   Pendant une charge CPU soutenue sur les 4 vCPU, mesurer le temps de
   réponse d'une tâche interactive simple (par exemple écho terminal
   ou commande courte répétée) : médiane et pire cas, K3-4 contre K4-4
   alternés. C'est ce que PREEMPT doit améliorer ; sans gain de
   latence mesuré, il n'a pas de raison d'être.
3. Débit, le prix à payer : même banc que K3 (sha256 64 Mio, 100
   fork+exec, écriture/lecture 64 Mio, 4x sha256 parallèle), médianes
   et plages, K3-4 re-mesuré en alternance comme référence fraîche,
   pas seulement les chiffres du rapport K3. Temps total et mural
   uniquement, jamais la répartition user/sys.
4. Fumée fonctionnelle : cycle LPK rootless court et isolation
   Bubblewrap à 4 vCPU, comme en K3.
5. Repos 60 s : invité occupé et ticks CPU Android des processus UML,
   cette fois mesurés pour les deux noyaux.

Critères figés avant les résultats : K4 est retenu si la latence
interactive sous charge s'améliore nettement (médiane ou pire cas)
sans dégrader le fork+exec de plus de 10 % supplémentaires contre
K3-4 re-mesuré, et sans instabilité. Si la latence ne bouge pas ou
si le débit s'effondre, PREEMPT est écarté et le noyau final part de
K3-4 en PREEMPT_VOLUNTARY : verdict documenté, pas un échec.
La sélection définitive de la configuration (K2, K3-4, K4-4) sera
tranchée par Rom sur le rapport.

Rapport avec sorties brutes, load hôte pendant les mesures, mise à
jour de BACKEND19.md, limites honnêtes. Aucune intégration APK ni
sélection de configuration par défaut sans accord explicite.
