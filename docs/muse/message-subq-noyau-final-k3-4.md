# Message à SubQ — noyau final candidat K3-4, étape 5
# Préparé le 2026-12-21, non transmis. À ne coller qu'après validation de Rom.

Sélection arrêtée : K3-4 est le noyau final candidat, PREEMPT écarté
selon les critères figés du rapport K4, K2 reste le secours. Étape 5 :
figer le noyau final avec uniquement les modifications validées, et
préparer son intégration produit sans casser l'existant.

Noyau final = base K3 exacte (noyau 63a15406…f8a0c9, 9 169 320
octets, config 6cb0aed8…81ddb, run 50672677900, patch K1bis
56f5393b…fc40, source épinglée 32e5e10b, HZ=100, PREEMPT_VOLUNTARY,
SMP NR_CPUS=4, options ULPM de K2). Aucune option nouvelle, aucun
réglage « tant qu'on y est ». Si un rebuild est nécessaire pour la
provenance finale, il doit produire une configuration identique,
diff vide contre K3, assertions olddefconfig bruyantes, provenance
complète : source, patch, config, run, SHA-256, taille.
K1ter (comptabilisation CPU aux frontières) reste une dette explicite
documentée, pas un chantier de cette étape : aucune affirmation
d'attribution exacte user/sys tant qu'elle n'est pas payée.

Intégration launcher, en brouillon, sans fusion ni publication :
1. Mode seccomp choisi explicitement pour UML (le SMP ne s'active
   qu'avec seccomp=on, le ptrace plafonne à 1 vCPU), ncpus=4 par
   défaut et réglable, repli propre et journalisé si le démarrage
   SMP échoue.
2. Garanties inchangées : redémarrage sur PRoot après arrêt non
   propre ou crash, UML uniquement sur demande explicite, sessions
   OpenCode PRoot et disque original intacts, aucun backend UML en
   échec restauré, pas de boucle de crash.
3. /dev/fuse en 666 via init.sh conservé, cycle ULPM/LPK rootless
   vérifié dans l'APK de test, pas seulement par harnais privé.
4. APK de test même signature, installable par-dessus, protocole de
   retest matériel écrit : cycles démarrage/arrêt, RAM 2 et 4 Gio,
   persistance, crash -> PRoot -> sessions retrouvées -> démarrage
   UML manuel, nproc=4, fumée LPK.

Porte 0 toujours ouverte : la validation matérielle de l'APK a4db098
par Rom reste le préalable formel avant toute fusion de la PR #8,
qui devra être rebasée sur main avant examen. Ce lot prépare, il ne
fusionne rien et ne publie rien.

Rapport avec sorties brutes, provenance, limites honnêtes, mise à
jour de BACKEND19.md. Aucune extension de périmètre sans accord
explicite : pas de Wayland, audio ou GPU dans ce lot.
