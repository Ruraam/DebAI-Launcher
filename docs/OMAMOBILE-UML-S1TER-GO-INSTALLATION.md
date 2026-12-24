# GO installation Omamobile-UML S1-ter — message SubQ

Validé par Rom le 2026-12-24, après R1 CLOS, R2 CLOS (contre-audit
Iceman) et R3 résolu (branche canonique `feat/omamobile-uml-s1` @
`acd80b53`).

---

SubQ, GO installation Omamobile-UML S1-ter, validé par Rom le
2026-12-24. R1/R2 CLOS, R3 résolu, branche canonique
feat/omamobile-uml-s1 @ acd80b53.

Artefacts autorisés, et eux seuls, SHA-256 exacts :
- APK banc : 2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72
  (64 397 387 B, package dev.debailauncher.s1, zéro HOME)
- Disque v2 corrigé R1/R2 :
  6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d
  (8 589 934 592 B)

Périmètre autorisé :
1. Vérifier les SHA des deux artefacts avant tout transfert ; arrêt
   immédiat si l'un diffère.
2. Installer l'APK banc sur le S24+ (à côté du launcher et de Direct,
   jamais par-dessus) ; vérifier package, permissions, zéro HOME,
   certificat conforme au rapport d'artefact.
3. Livrer le disque v2 corrigé dans le privé de l'app banc
   (files/s1/uml/, nom historique debian13.ext4 selon CT1) ;
   SHA relu sur l'appareil == SHA construit, ext4 clean vérifié.
4. Rapport d'installation commité sur feat/omamobile-uml-s1, push
   autorisé : SHA avant/après transfert, état launcher/Direct et
   sessions PRoot/OpenCode avant et après, écarts et limitations.

Gardes : sessions PRoot/OpenCode, disque Debian du launcher et disque
Direct intacts ; aucun réglage Android modifié ; aucune qualification
S1 (pas de boot de qualification, pas de R5, pas de mesures) — le GO
qualification reste distinct ; S2 toujours NO-GO ; aucune fusion,
PR, tag ou release ; feat/omamobile-uml-s1-base obsolète non
supprimée. Arrêt et rapport au constat si quoi que ce soit diffère
des SHA ou de l'état attendu.
