# Message à SubQ — K1bis limite documentée, Go K2
# Préparé le 2026-12-20, non transmis. À ne coller qu'après validation de Rom.

Diagnostic vérité terrain reçu. La série /dev/zero tranche la question : de
4 Kio à 8 Mio par bloc, le volume copié par le noyau passe de 43 Mo à
17 472 Mo en 2 s, et le temps sys crédité ne croît pas — il baisse même, de
0,100 s à 0,060 s. Sur les blocs de 8 Mio, le travail est presque entièrement
noyau (2 184 appels, copie de pages entières) et l'imputation reste à ~97 %
user. Ce n'est donc pas notre critère qui était seulement mal calibré : le
biais de livraison des ticks est confirmé quantitativement. Le drapeau
in_guest_user est juste, c'est l'échantillonnage par signal qui lit le contexte
au mauvais moment.

Décision : option C, limitation documentée, et Go K2. Raisons : K2
(compatibilité ULPM) est fonctionnel et ne dépend pas de la répartition
user/sys ; les mesures SMP et PREEMPT se jugeront au temps total et au temps
mural, qui sont justes ; la comptabilisation aux frontières (K1ter) reste la
voie vers une attribution exacte, mais avec un surcoût par appel système à
mesurer et un risque de déstabilisation que je ne veux pas payer maintenant.
K1ter devient une dette explicite du noyau final, à traiter avant toute
affirmation d'attribution exacte user/sys, pas un préalable à K2.

Deux corrections à apporter à la documentation avant de clore l'étape 1 :

1. La borne fonctionnelle des timers est sous-estimée dans BACKEND19.md.
   « Écart borné par la fraction mal imputée (~5-8 %), quelques dizaines de
   ms » confond la fraction créditée sys avec la fraction mal imputée. Sur la
   charge /dev/zero 8 Mio, presque tout le CPU est du travail noyau crédité
   user : ITIMER_VIRTUAL de 300 ms se déclenche après ~300 ms de CPU total,
   alors que le temps utilisateur réel est très inférieur. L'écart par rapport
   à la sémantique ITIMER_VIRTUAL n'est donc pas borné à ~10 % ; il est borné
   par la part de travail noyau de la charge, qui peut approcher 100 %. Ce qui
   reste vrai et doit être dit : le timer ne se déclenche jamais avant
   300 ms de CPU total, jamais au temps mural seul, et le temps CPU total,
   l'idle et l'échelle sont justes. C'est cette formulation exacte que je veux
   dans la doc, pas une borne rassurante mais fausse.

2. Acter le statut de l'étape 1 tel quel : CPU accounting validé pour le temps
   total, l'idle, l'échelle /proc/stat et les timers en temps CPU ; répartition
   user/sys biaisée par la livraison des ticks-signal, sys plafonné à ~5-8 %
   sur les charges noyau ; critère « user ≤ 20 % » non atteint et non
   applicable à l'échantillonnage par signal, à retester tel quel après K1ter.
   Les mesures K2/K3/K4 utiliseront temps total et temps mural, jamais la
   répartition user/sys comme preuve.

## K2 — compatibilité ULPM dans l'invité

Base : K1bis (pas K1), même source épinglée, une seule variante en CI.
Configuration : options ULPM préparées précédemment (namespaces, Bubblewrap,
SquashFS, FUSE, OverlayFS), diff de configuration contre K1bis limité à ces
options et publié, assertions dans le workflow pour qu'une option demandée ne
survivant pas à olddefconfig fasse échouer le build bruyamment (CGROUP_NS
inexistant dans ce noyau : le signaler, pas l'absorber). Provenance complète
avec le workflow corrigé : le hash de patch déclaré doit être celui de la
variante construite. Pas d'APK, noyau installé, disque Debian original et
sessions PRoot intacts, même copie isolée, arrêt propre, contrôle ext4.

Validation matérielle attendue, chiffres bruts : démarrage/arrêt propres ;
présence effective dans l'invité de SquashFS, OverlayFS et FUSE
(/proc/filesystems) ; création de namespaces utilisateur, mount, pid et
réseau par un utilisateur non privilégié ; Bubblewrap rootless exécutant une
commande simple en sandbox ; montage d'une image SquashFS de test et lecture
d'un fichier ; montage OverlayFS de test et écriture dans la couche supérieure
sur la copie isolée. Chaque échec rapporté tel quel avec l'erreur exacte,
sans contournement silencieux. Si ULPM lui-même peut être exercé dans
l'invité sans élargir le périmètre, le dire ; sinon, les briques ci-dessus
suffisent pour cette étape.

Rapport attendu : corrections de documentation ci-dessus, diff de config
K1bis → K2, provenance complète, résultats par brique avec chiffres et erreurs
bruts, limites restantes, mise à jour de BACKEND19.md. K3/K4 non lancés, en
attente de mon accord explicite après lecture du rapport K2.
