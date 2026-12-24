# Message Iceman — contre-audit S1-ter (2026-12-24)

Iceman, contre-audit demandé par Rom sur le lot génération/build
Omamobile-UML S1-ter. Lecture seule, aucune correction, rebuild
ni installation.

Rapport : docs/OMAMOBILE-UML-S1ter-ARTEFACT-REPORT-2026-12-24.md
sur feat/omamobile-uml-s1-base @ b94342ef, base
feat/omamobile-uml-s1 @ ab1ddac5, procédure
docs/S1-ter-PROCEDURE-FINALE.md faisant foi.
Artefacts : image v2 SHA a5080c881f98323363326339a479eb7745a2d3a70c925fc04094062bce1af6c5,
APK banc S1 SHA 2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72,
C1-C5 PASS rapportés.

Points à trancher :
1. Écarts CT2/CT4 : aucun propriétaire non-root,
newuidmap/newgidmap 0755 root:root sans security.capability.
Bloquants selon la procédure, oui ou non, preuves à l'appui.
2. Branche de livraison feat/omamobile-uml-s1-base : destination
attendue, historique et périmètre conservés ?
3. Conformité réelle capacités/propriétaires debugfs au regard
de S1-ter-PROCEDURE-FINALE.md.

Installation NO-GO maintenu. Verdict : GO/NO-GO technique du lot,
réserves nommées.
