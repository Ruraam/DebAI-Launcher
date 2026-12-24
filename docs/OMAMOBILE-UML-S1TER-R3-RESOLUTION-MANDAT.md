# Mandat résolution R3 — branche de livraison unique Omamobile-UML S1-ter

Validé par Rom le 2026-12-24 (« règle d'abord R3 »), avant tout GO
installation. Vérification Muse de la divergence :

- Ancêtre commun : `ab1ddac5` (procédure S1-ter).
- `feat/omamobile-uml-s1-base` @ `b94342ef` : +1 commit documentaire
  (rapport d'artefact GO génération/build v2).
- `feat/omamobile-uml-s1` @ `0fe947f8` : +4 commits documentaires
  (mandat S1-bis + GO génération, rapport R1/R2, mandat contre-audit,
  contre-audit Iceman R1/R2 CLOS).
- Aucune divergence de code : les deux branches partagent le même
  code `680a4faf`. R3 est purement documentaire/organisationnel.

## Résolution demandée

1. Branche canonique de livraison : `feat/omamobile-uml-s1`.
2. Intégrer le commit `b94342ef` (rapport d'artefact) dans
   `feat/omamobile-uml-s1` par cherry-pick ou merge, sans modifier
   son contenu ; vérifier qu'aucun fichier de code n'est touché
   (diff limité à `docs/`).
3. Vérifier après intégration : head résultant, présence du rapport
   d'artefact et des 4 documents R1/R2, main et G2 intacts, SHA des
   artefacts inchangés (APK `2ed198ca…72`, disque corrigé
   `6db4368e…2d`).
4. Rapport court commité sur `feat/omamobile-uml-s1`, push autorisé.
5. `feat/omamobile-uml-s1-base` : ne pas supprimer dans ce lot ;
   déclarée obsolète dans le rapport, suppression sur décision
   distincte de Rom.

Gardes : aucune installation, qualification S1/S2, fusion sur main,
PR, tag ou release. Le GO installation reste une décision explicite
distincte de Rom nommant les SHA exacts, après résolution R3 vérifiée.
