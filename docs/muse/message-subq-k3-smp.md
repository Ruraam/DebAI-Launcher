# Message à SubQ — K3 SMP, après validation K2
# Préparé le 2026-12-20, non transmis. À ne coller qu'après validation de Rom.

K2 est validé : chemin rootless ULPM/LPK démontré sur matériel réel, limites
documentées (ULPM v6.0.0 dans l'invité, sockets GUI/audio supposant l'uid 0
contournées par --no-gui --no-audio, zombies squashfuse/bwrap non récupérés
par PID 1, cpuset impossible sans SMP). Go pour K3, l'étape SMP de l'ordre
arrêté : 1, 2 et 4 vCPU, verdict à chaque configuration, noyau K2 reconstruit
conservé comme secours.

Base : K2 reconstruit (noyau a86117a0…, 8 561 600 octets, config
3f427187…, run 50645294221, patch K1bis 56f5393b…fc40, source épinglée
32e5e10b, HZ=100, PREEMPT_VOLUNTARY). Seul écart K2 -> K3 : SMP=y,
NR_CPUS=4, et les options qui en découlent automatiquement (time-travel et
suspension UML désactivés par dépendance, CPUSETS devenant compilable).
Diff de configuration complet publié, assertions olddefconfig bruyantes,
provenance complète (hash noyau, taille, config, run, patch). PREEMPT
inchangé : c'est K4, séparé. Pas d'APK, disque original et sessions PRoot
intacts, copie isolée, harnais privé.

Validation matérielle, pour chaque configuration 1, 2 et 4 vCPU, mêmes tâches :
1. Démarrage et arrêt propres répétés (au moins 3 cycles par configuration),
   ext4 valide, POWERDOWN_OK, EXIT=0, aucun panic/oops, aucun processus ou
   montage résiduel. /proc/cpuinfo et nproc conformes au nombre de vCPU.
2. Stabilité sous charge parallèle : au moins une charge multi-processus
   soutenue (par exemple 4 processus CPU simultanés pendant 60 s) sans
   blocage, sans erreur noyau, temps mural et temps CPU total rapportés.
   Mesures au temps total et mural uniquement, jamais à la répartition
   user/sys (limite K1bis actée).
3. Comparaison honnête 1/2/4 : même banc que Backend19 (SHA-256 64 Mio,
   100 fork+exec, écriture/lecture 64 Mio) plus une charge parallélisable
   mesurée en temps mural, plusieurs répétitions, médianes et plages, pas de
   valeurs uniques. Dire explicitement si le fork+exec ou le démarrage se
   dégrade avec le SMP.
4. Fumée fonctionnelle à 4 vCPU : cycle LPK rootless court (install, run
   --no-gui --no-audio, remove) et isolation Bubblewrap, pour vérifier que
   le SMP ne casse pas le chemin validé en K2. Vérifier aussi si cpuset
   devient disponible et activable, sans en faire un critère bloquant.
5. Repos : CPU au repos à 1, 2 et 4 vCPU (idle dominant), pour mesurer le
   coût de fond des vCPU supplémentaires sur batterie.

Critères figés avant les résultats : K3 est validé si 2 et 4 vCPU démarrent,
s'arrêtent et tiennent la charge sans panic ni corruption, avec un gain
mural réel sur la charge parallélisable et sans dégradation majeure du
fork+exec ni du repos. Si 4 vCPU est instable mais 2 stable, rapporter les
deux verdicts séparément : la configuration retenue sera tranchée par Rom,
pas par défaut. Si le SMP dégrade tout, No-Go documenté et retour K2.

Rapport avec sorties brutes, mise à jour de BACKEND19.md, limites honnêtes.
K4 PREEMPT non lancé sans accord explicite après lecture du rapport K3.
