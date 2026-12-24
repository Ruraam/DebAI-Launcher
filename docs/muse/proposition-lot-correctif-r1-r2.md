# Omamobile S1-ter — lot correctif R1/R2 (proposition, 2026-12-24)

Transcription reçue le 2026-12-24 à 13:40 CET. NO-GO confirmé,
GO préparer et exécuter correctif ciblé image v2, sans
installation ni qualification S1/S2.
Références : image v2 a5080c881f98323363326339a479eb7745a2d3a70c925fc04094062bce1af6c5,
S1-bis /tmp/opencode/uml-s1/arch-s1.img, source
/root/work/oml-s1-ter/v2-root, procédure
docs/S1-ter-PROCEDURE-FINALE.md.
R1 restaurer security.capability cap_setuid newuidmap,
cap_setgid newgidmap, valeurs exactes S1-bis, adapter méthode
image. R2 wall/write gid 5, /var/log/journal gid 981, debugfs.
Validation debugfs, e2fsck, setuid/symlinks/masques, nouveau
SHA, diff avant/après. Git : examiner branches, ne jamais
écraser a189b88e, pas de fusion automatique. Interdictions :
installation, qualification, modification critères, dérogation
implicite, NO-GO jusqu'au contre-audit indépendant.
