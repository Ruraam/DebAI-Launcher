# Mandat contre-audit Iceman — lot correctif R1/R2 image v2 Omamobile-UML S1-ter

Validé par Rom le 2026-12-24. Lecture seule, aucune correction, aucun
rebuild, aucune installation, aucune qualification S1/S2.

## Contexte

- Image v2 originale : SHA-256
  `a5080c881f98323363326339a479eb7745a2d3a70c925fc04094062bce1af6c5`
  (`/root/work/oml-s1-ter/omamobile-arch-v2.ext4`), NO-GO Iceman
  (R1 caps manquantes, R2 groupes non-root perdus, R3 branche divergente).
- Image v2 corrigée R1/R2, identifiant de référence du contre-audit :
  SHA-256 `6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d`
  (`/root/work/oml-s1-ter/omamobile-arch-v2-r1r2.ext4`, 8 589 934 592 B).
- Référence S1-bis : `/tmp/opencode/uml-s1/arch-s1.img`.
- APK banc inchangé : SHA-256
  `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72`.
- Rapport du lot : `docs/OMAMOBILE-UML-S1TER-LOT-CORRECTIF-R1R2-RAPPORT-2026-12-24.md`
  sur `feat/omamobile-uml-s1` (`7dd90f5`) ; procédure
  `docs/S1-ter-PROCEDURE-FINALE.md` (`ab1ddac5`) ; branche de livraison
  `feat/omamobile-uml-s1-base` @ `b94342ef`.

## Objectifs (trois, dans l'ordre)

1. Vérifier les SHA et l'identité des artefacts : image corrigée,
   image originale, référence S1-bis, APK banc — SHA recalculés,
   tailles, emplacements.
2. Refaire les contrôles debugfs sur l'image corrigée et comparer
   chaque valeur à la référence S1-bis : `security.capability` de
   newuidmap (cap_setuid) et newgidmap (cap_setgid) byte à byte,
   mode/uid/gid de wall, write (02755 0:5) et /var/log/journal
   (02755 0:981), setuid passwd/su/mount/newgrp, resolv.conf régulier
   0600 taille 0, default.target → multi-user.target, masques
   resolved/sshd/sshd@/sshd.socket/oomd/dbus-resolve1 → /dev/null,
   e2fsck -fn propre.
3. Vérifier qu'aucun autre contenu de l'image originale n'a été
   altéré : comparaison originale vs corrigée au-delà des cinq cibles
   R1/R2 (méthode écrite, périmètre de la comparaison explicite,
   limites honnêtes si la comparaison exhaustive n'est pas faisable).

## Verdict attendu

Conclusion séparée sur R1 et sur R2 (clos / non clos, preuves), état
de R3 (branche de livraison divergente : constat, pas de résolution
demandée), et recommandation explicite : le NO-GO installation peut-il
être levé côté image, oui ou non. Aucun GO d'installation n'est donné
par ce contre-audit : il restera une décision explicite distincte de
Rom nommant les SHA exacts de l'APK et du disque.

Rapport commité sur la branche du lot, push autorisé. Aucune fusion,
PR, tag, release, installation ni qualification.
