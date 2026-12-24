# Résolution R3 — branche de livraison unique Omamobile-UML S1-ter

- Date (UTC): 2026-12-24
- GO: Rom 2026-12-24 (résolution divergence documentaire R3). Aucune installation/livraison, aucune qualification S1/S2, aucun rebuild, aucune modification de code/artefact.
- Branche canonique de livraison: `feat/omamobile-uml-s1`

## État initial (vérifié)
- `origin/feat/omamobile-uml-s1` = `b2c8623cd49a25f8388d3671a492f94257be464c` (mandat résolution R3, au-dessus de `0fe947f8` contre-audit R1/R2)
- `origin/feat/omamobile-uml-s1-base` = `b94342efbf3e9653c3ba25558fe16113a228aed2` (rapport d'artefact génération/build v2, +1 commit documentaire au-dessus de l'ancêtre commun)
- Ancêtre commun: `ab1ddac5` (procédure S1-ter). Base de code commune: `680a4faf` (ancêtre des deux).
- Divergence: le rapport d'artefact (`b94342ef`, docs uniquement) existait sur `-base` mais pas sur la branche canonique.

## Opération effectuée
1. `git fetch` + fast-forward local de `feat/omamobile-uml-s1` sur `origin/feat/omamobile-uml-s1` (`0fe947f8..b2c8623c`, ff-only, aucun commit local perdu).
2. `git cherry-pick b94342ef` sur `feat/omamobile-uml-s1` (docs uniquement) — **sans conflit**.
   - Commit source: `b94342efbf3e9653c3ba25558fe16113a228aed2`
   - Commit intégré (contenu identique): `d49f5fce` (message/contenu inchangés; hash différent attendu pour un cherry-pick)
   - Diff de l'intégration: `docs/OMAMOBILE-UML-S1ter-ARTEFACT-REPORT-2026-12-24.md` uniquement (128 lignes). Vérification `git diff` source/intégré = **IDENTIQUE**.

Aucune modification de code. Aucun conflit. Aucun rebuild.

## Vérifications post-intégration
- HEAD après intégration (avant ce rapport): `d49f5fce`
- Présence des documents requis sur HEAD: `docs/OMAMOBILE-UML-S1ter-ARTEFACT-REPORT-2026-12-24.md` (rapport génération/build v2), `docs/OMAMOBILE-UML-S1TER-LOT-CORRECTIF-R1R2-RAPPORT-2026-12-24.md`, `docs/OMAMOBILE-UML-S1ter-CONTRE-AUDIT-R1R2-2026-12-24.md`, `docs/OMAMOBILE-UML-S1TER-CONTRE-AUDIT-R1R2-MANDAT.md`, `docs/OMAMOBILE-UML-S1TER-R3-RESOLUTION-MANDAT.md`, `docs/S1-ter-PROCEDURE-FINALE.md` — tous présents.
- `main` distant intact: `a336218c00a6da53686752c50cd898f126f23eaf` (inchangé). Aucune ref `g2` modifiée.
- `680a4faf` ancêtre de HEAD: oui.
- SHA-256 APK (inchangé): `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72` (`/root/work/oml-build-logs/app-s1-debug.apk`, 64397387 B)
- SHA-256 disque v2 corrigé (inchangé): `6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d` (`/root/work/oml-s1-ter/omamobile-arch-v2-r1r2.ext4`, 8589934592 B)

## Branche secondaire
- `feat/omamobile-uml-s1-base` @ `b94342ef` est déclarée **obsolète** (contenu documentaire intégré dans la branche canonique). **Non supprimée** (suppression = décision distincte de Rom).

## Statut R3
R3 (divergence de branche de livraison) est **résolu** sur le plan documentaire: `feat/omamobile-uml-s1` est la branche canonique unique contenant le rapport d'artefact + les rapports/mandats R1/R2 + le contre-audit R1/R2.

## Garde
NO-GO installation/qualification maintenu. Le GO installation reste une décision explicite distincte de Rom mentionnant les SHA exacts de l'APK (`2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72`) et du disque v2 corrigé (`6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d`). Aucune fusion sur `main`, aucune PR/tag/release, aucun rebuild, aucune modification d'artefact.
