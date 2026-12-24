# Lot correctif R1/R2 — rapport SubQ transcrit (2026-12-24)

Transcrit intégralement par Muse depuis le rapport relayé par Rom le
2026-12-24. Exécuté en local, lecture/écriture limitée aux artefacts
image ; aucune install/qualification S1/S2, aucun changement de critères.

## 0) Git (examiné avant opération)
- Branche courante : `feat/omamobile-uml-s1-base` @ `b94342ef` (track
  `origin/feat/omamobile-uml-s1-base`, même SHA). Worktree propre sauf
  `?? app/src/main/assets/uml/` (préexistant).
- `origin/feat/omamobile-uml-s1` = `a189b88e` (« mandat S1-bis… »,
  au-dessus de ab1ddac5) — non touché, non écrasé.
- Aucune fusion, aucun push, aucune publication effectuée.

## 1) Méthode (adaptée à la contrainte mke2fs -d)
- Base : copie de l'image v2 originale (non modifiée)
  `omamobile-arch-v2.ext4` (SHA `a5080c8…`) ->
  `omamobile-arch-v2-r1r2.ext4`.
- R1+R2 appliqués dans l'image via `debugfs -w` (minimal, cibles
  explicites uniquement) car : (a) la source `arch-root` avait déjà
  gid 0 et pas de caps (constat), (b) l'environnement proot ne permet
  pas de poser des gid non mappés sur la source, (c) `mke2fs -d` ne
  préserve pas `security.capability` (prouvé en run).
- Bytes de capacité extraits depuis la référence S1-bis
  (`arch-s1.img`) puis réinjectés à l'identique (`ea_set -f`).

## 2) Corrections appliquées (diff avant/après)

| Point | Avant (v2 `a5080c8`) | Après (`v2-r1r2`) | Réf. S1-bis |
|---|---|---|---|
| `/usr/bin/newuidmap` security.capability | absent (selinux seul) | `01 00 00 02 80 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00` (20 B, cap_setuid) | identique |
| `/usr/bin/newgidmap` security.capability | absent (selinux seul) | `01 00 00 02 40 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00` (20 B, cap_setgid) | identique |
| `/usr/bin/wall` mode/uid/gid | 02755 0:0 | 02755 0:5 | 02755 0:5 |
| `/usr/bin/write` mode/uid/gid | 02755 0:0 | 02755 0:5 | 02755 0:5 |
| `/var/log/journal` mode/uid/gid | 02755 0:0 | 02755 0:981 | 02755 0:981 |

## 3) Validation (debugfs exact + intégrité)
- `e2fsck -fn` : clean, exit 0 (`50541/524288 files (0.6%
  non-contiguous), 567817/2097152 blocks`).
- debugfs (image corrigée) : newuidmap/newgidmap = `0755 uid 0 gid 0`
  + `security.capability` bytes exacts S1-bis confirmés ; wall/write
  = `02755 uid 0 gid 5` ; `/var/log/journal` = `02755 uid 0 gid 981`.
- Setuid/symlinks/masques intacts (contrôle) : passwd/su/mount/newgrp
  `04755` root:root ; `/etc/resolv.conf` regular `0600` size 0 ;
  `default.target` -> `/usr/lib/systemd/system/multi-user.target` ;
  `systemd-resolved.service`, `sshd.service`, `sshd@.service`,
  `sshd.socket`, `systemd-oomd.service`,
  `dbus-org.freedesktop.resolve1.service` = symlinks -> `/dev/null`.
- Taille inchangée : 8589934592 B (8.0G).

## 4) SHA / artefacts
- Image v2 originale (inchangée) :
  `a5080c881f98323363326339a479eb7745a2d3a70c925fc04094062bce1af6c5`
- Image v2 corrigée R1/R2 :
  `6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d`
  (`/root/work/oml-s1-ter/omamobile-arch-v2-r1r2.ext4`)
- APK banc (inchangé) :
  `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72`

## 5) Statut / réserves
- R1/R2 corrigés et vérifiés sur les échantillons exigés (conformité
  debugfs rétablie sur ces points, par rapport à S1-bis).
- Aucune publication/push du correctif effectué (présentation
  résultats + diff avant toute nouvelle publication, comme demandé).
- La méthode de build image doit rester documentée comme « mke2fs -d +
  post-fix debugfs pour `security.capability` (et vérification gid
  non-root) » tant qu'on ne dispose pas d'une voie de copie préservant
  les caps xattrs.
- NO-GO installation/qualification S1/S2 maintenu jusqu'au
  contre-audit indépendant du lot corrigé (et décision GO installation
  distincte nommant les SHA).
