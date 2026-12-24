# Omamobile-UML S1-ter — réserves avant décision (2026-12-24)

Transcription de l'évaluation reçue le 2026-12-24 à 13:04 CET.
Lot génération/build livré, artefacts identifiés, rapport publié,
mais résultat non techniquement validé sans réserve.

1. Écart préconditions CT2/CT4 : procédure exige propriétaires
non-root et capacités sur newuidmap/newgidmap ; rapport indique
aucun propriétaire non-root, newuidmap/newgidmap 0755 root:root
sans security.capability. C1-C5 PASS ne les efface pas.
Déterminer si bloquants selon S1-ter-PROCEDURE-FINALE.md.
2. Branche de livraison feat/omamobile-uml-s1-base contre base
feat/omamobile-uml-s1 : vérifier destination, historique,
périmètre.

Installation NO-GO maintenu. Suite : relecture Muse puis
contre-audit Iceman, sans correction automatique, rebuild ni
S24+.
