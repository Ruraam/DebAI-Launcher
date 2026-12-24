# Message SubQ — lot correctif R1/R2 S1-ter (2026-12-24)

SubQ, GO de Rom pour préparer et exécuter le lot correctif
R1/R2 de l'image v2 Omamobile-UML S1-ter. NO-GO confirmé par
contre-audit Iceman, aucune installation ni qualification S1/S2.
Références : image v2 SHA a5080c881f98323363326339a479eb7745a2d3a70c925fc04094062bce1af6c5,
S1-bis /tmp/opencode/uml-s1/arch-s1.img, source
/root/work/oml-s1-ter/v2-root, procédure
docs/S1-ter-PROCEDURE-FINALE.md.
R1 : restaurer security.capability cap_setuid sur
/usr/bin/newuidmap, cap_setgid sur /usr/bin/newgidmap, valeurs
binaires exactes S1-bis, adapter la méthode d'image (mke2fs -d
ne préserve pas les caps).
R2 : wall/write gid 5, /var/log/journal gid 981, vérification
debugfs modes/UID/GID, comparaison S1-bis.
Validation : debugfs exact, e2fsck -fn propre, setuid/symlinks/
masques, nouveau SHA et taille, diff avant/après.
Git : examiner feat/omamobile-uml-s1-base et
feat/omamobile-uml-s1 avant opération, ne jamais écraser
a189b88e, pas de fusion automatique.
Interdictions : installation Android, qualification S1/S2,
modification des critères, dérogation implicite. NO-GO maintenu
jusqu'au contre-audit indépendant. Présenter résultats et diff
avant toute nouvelle publication.
