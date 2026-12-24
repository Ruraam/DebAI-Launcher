# Message à SubQ — complément K2 rootless/LPK avant K3
# Préparé le 2026-12-20, non transmis. À ne coller qu'après validation de Rom.

Rapport K2 reçu : les briques noyau sont là — namespaces non privilégiés,
Bubblewrap rootless, seccomp, SquashFS+loop, OverlayFS root, /dev/fuse
accessible après correction init.sh, arrêt propre sans résidu. Mais je ne
valide pas encore K2 et je ne donne pas le Go K3 : les deux lignes non vertes
touchent le chemin rootless d'ULPM, qui est le cœur de l'étape.

1. **squashfuse / fuse-overlayfs non privilégiés : FAIL.** C'est le chemin de
   montage LPK sans root. Investiguer avec l'erreur exacte du helper
   (fusermount3 présent ? setuid ? /etc/fuse.conf ? option allow_other ?
   appartenance du point de montage ?), corriger côté invité si c'est un
   problème d'outils/permissions, et retester en uid 1000 : montage d'une
   image SquashFS de test par squashfuse, lecture d'un fichier, démontage
   propre ; idem fuse-overlayfs avec lower/upper/work sur la copie isolée.
   Si l'échec vient du noyau UML et pas des outils, le démontrer avec
   l'erreur et le chemin concerné, sans contournement silencieux.

2. **Isolation pid/net de Bubblewrap : À RETESTER.** Refaire avec l'ordre
   d'arguments correct et un /proc propre à la sandbox (--proc /proc, pas le
   bind hôte) : vérifier pid 1 dans la sandbox, processus hôtes invisibles,
   interface réseau absente ou loopback seul selon --unshare-net, uid/gid
   mappés. Chiffres et sorties bruts, pas seulement PASS.

3. **OverlayFS non privilégié.** Le test actuel est en root. Tester aussi le
   montage overlay dans un namespace utilisateur (uid 1000, lower/upper/work
   sur la copie isolée, écriture couche supérieure, lower intacte), ou dire
   explicitement pourquoi ULPM n'en a pas besoin dans son modèle.

4. **LPK réel de bout en bout.** « Aucun LPK connu disponible » ne doit pas
   rester le point final : fabriquer un LPK ARM64 minimal de provenance connue
   avec les outils ULPM eux-mêmes (petite application de test, clé de signature
   de test dédiée, manifest format 5), l'installer avec ULPM v6.0.0 dans
   l'invité en uid 1000, l'exécuter dans la sandbox Bubblewrap, vérifier la
   sortie, puis désinstaller et vérifier l'absence de résidu. Si une étape
   exige root, le dire précisément : quelle opération, quelle erreur, et si
   c'est le modèle ULPM ou une limite UML.

5. **cgroups.** memory, pids et cpuset absents alors que cpu et io passent :
   dire si les options correspondantes manquent dans la configuration K2
   (alors les ajouter et reconstruire K2, diff de config publié) ou si elles
   sont présentes mais les contrôleurs non exposés dans l'invité (alors
   expliquer). Décision ensuite : si ULPM n'utilise pas ces contrôleurs,
   limite documentée acceptable ; sinon ils font partie de K2.

6. **Détails d'archive.** Préciser ce que « noyau installé et vérifié sur
   l'appareil » recouvre exactement (harnais privé, pas le noyau de l'APK ni
   le disque original) ; publier le hash de configuration complet ; nettoyer
   la recommandation historique K1bis qui parle encore d'un écart timers
   « inférieur à ~10 % », contredite par la section corrigée ; confirmer le
   résultat final de la CI du commit ae6f8432.

Périmètre : pas de K3/K4, pas de changement HZ/SMP/PREEMPT, pas d'APK, disque
original et sessions PRoot intacts, copie isolée, arrêt propre, contrôle ext4,
aucun montage ni loop résiduel. Rebuild K2 uniquement si le point 5 l'exige,
avec provenance complète et diff de config. Rapport avec erreurs et sorties
brutes, mise à jour de BACKEND19.md. Le Go K3 viendra après lecture de ce
complément.
