# Contre-audit indépendant — lot correctif R1/R2 image v2 Omamobile-UML S1-ter

- Date (UTC): 2026-12-24
- Auditeur: Iceman (lecture seule)
- Périmètre: contre-audit du lot correctif R1/R2 uniquement. **Aucune correction, aucun rebuild, aucune installation, aucune qualification S1/S2.** Aucun GO d'installation donné.
- Procédure de référence: `docs/S1-ter-PROCEDURE-FINALE.md` (ab1ddac5)
- Rapports de référence: `docs/OMAMOBILE-UML-S1ter-ARTEFACT-REPORT-2026-12-24.md` (b94342ef, branche base), `docs/OMAMOBILE-UML-S1TER-LOT-CORRECTIF-R1R2-RAPPORT-2026-12-24.md` (7dd90f5b, branche du lot)

## 1) Identité / SHA des artefacts (recalculés)

| Artefact | Chemin | Taille (bytes) | SHA-256 recalculé |
|---|---|---:|---|
| Image v2 corrigée (référence du contre-audit) | `/root/work/oml-s1-ter/omamobile-arch-v2-r1r2.ext4` | 8589934592 | `6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d` |
| Image v2 originale | `/root/work/oml-s1-ter/omamobile-arch-v2.ext4` | 8589934592 | `a5080c881f98323363326339a479eb7745a2d3a70c925fc04094062bce1af6c5` |
| Référence S1-bis | `/tmp/opencode/uml-s1/arch-s1.img` | 8589934592 | `e43b51e39f2f383cfb20353742c131ce7b9338cccb6308138a74686ca90053f8` |
| APK banc (inchangé) | `/root/work/oml-build-logs/app-s1-debug.apk` | 64397387 | `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72` |

Constat: les 4 SHA correspondent exactement aux identifiants annoncés.

## 2) Contrôles debugfs (image corrigée) vs référence S1-bis

### R1 — `security.capability` (byte à byte)

`/usr/bin/newuidmap` (corrigée): mode `0755` uid 0 gid 0 size 71464. xattrs: `security.selinux (48)` + `security.capability (20) = 01 00 00 02 80 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00`.
S1-bis: même mode/uid/gid/size, même `security.capability (20) = 01 00 00 02 80 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00`. **Identique (cap_setuid).**

`/usr/bin/newgidmap` (corrigée): mode `0755` uid 0 gid 0 size 71464. `security.capability (20) = 01 00 00 02 40 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00`.
S1-bis: identique (20 bytes, même valeur). **Identique (cap_setgid).**

### R2 — propriétaires/modes (cibles)

| Cible | Corrigée (debugfs) | S1-bis (debugfs) | Résultat |
|---|---|---|---|
| `/usr/bin/wall` | regular `02755` uid 0 gid 5 size 67800 | regular `02755` uid 0 gid 5 size 67800 | identique |
| `/usr/bin/write` | regular `02755` uid 0 gid 5 size 67800 | regular `02755` uid 0 gid 5 size 67800 | identique |
| `/var/log/journal` | directory `02755` uid 0 gid 981 size 4096 | directory `02755` uid 0 gid 981 size 4096 | identique |

### Setuid / symlinks / masques / état de base

- setuid (corrigée vs S1-bis): `passwd` 04755/0/0/142248 = identique ; `su` 04755/0/0/133336 = identique ; `mount` 04755/0/0/133336 = identique ; `newgrp` 04755/0/0/67800 = identique.
- `/etc/resolv.conf`: regular `0600` uid 0 gid 0 **size 0** (fichier régulier vide). OK.
- `/etc/systemd/system/default.target`: symlink `0777` -> `/usr/lib/systemd/system/multi-user.target` (fast link). OK.
- Masques (symlinks `0777` -> `/dev/null`): `systemd-resolved.service`, `sshd.service`, `sshd@.service`, `sshd.socket`, `systemd-oomd.service`, `dbus-org.freedesktop.resolve1.service`. OK.
- `e2fsck -fn` (image corrigée): **exit 0, clean**. `50541/524288 files (0.6% non-contiguous), 567817/2097152 blocks`.

## 3) Périmètre de modification (originale vs corrigée)

### Méthode déclarée (rapport du lot)
Copie de l'image v2 originale puis patch `debugfs -w` ciblé: `ea_set` (security.capability) sur `newuidmap`/`newgidmap` + `set_inode_field gid` sur `wall`/`write`/`/var/log/journal` (5 cibles). Aucune reconstruction.

### Vérification indépendante
- Comparaison binaire exhaustive (`cmp` octet-par-octet, scan complet 8 589 934 592 B): **108 octets différents** au total, **42 plages**.
- Répartition cohérente avec le périmètre annoncé:
  - offsets ~1036..5113: superbloc/group descriptors (métadonnées FS / checksums mis à jour par debugfs)
  - offsets ~4 263 860..17 265 283: tables d'inodes / inodes des 5 cibles (gid modifiés, xattrs ajoutés)
  - offsets ~2 145 009 666..2 145 013 817 (~2.0 GiB): zone de métadonnées/xattr blocks alloués pour les 2 capabilities
- `dumpe2fs -h` (hors champs volatils UUID/mtime/checksum/écritures): seule différence structurelle = `Free blocks` 1529337 (originale) -> 1529335 (corrigée) = **2 blocs** (cohérent avec 2 xattrs capability ajoutés). `Inode count`, `Block count`, `Free inodes`, `Blocks per group`, `Inodes per group` identiques.
- `e2fsck` : même nombre de fichiers/inodes (50541/524288) ; blocks utilisés 567815 (originale) vs 567817 (corrigée) = +2 blocs (cohérent).

**Limite honnête**: la comparaison exhaustive octet-par-octet a été réalisée (faisable ici) et ne montre que 108 bytes modifiés dans 42 plages; le mapping sémantique exact de chaque plage au-delà des inodes cibles/superbloc est inféré par position/type (métadonnées ext4), mais l'absence de toute autre différence de contenu est prouvée par le scan complet.

## 4) Constat R3 (branche de livraison) — constat seulement, pas de résolution demandée

- `origin/feat/omamobile-uml-s1-base` = `b94342ef` (rapport d'artefact S1-ter, 1 commit au-dessus de ab1ddac5).
- `origin/feat/omamobile-uml-s1` = `e3d84682` (contient `7dd90f5b` rapport lot R1/R2 + `e3d84682` mandat contre-audit, au-dessus de `a189b88e`). La branche `feat/omamobile-uml-s1` n'a pas été écrasée par ce lot.
- Les deux branches divergent depuis ab1ddac5 (livraison du rapport initial sur `-base`; lot R1/R2 sur `feat/omamobile-uml-s1`). R3 reste un constat d'organisation (divergence/alignement des branches), non résolu par ce contre-audit.

## 5) Verdict

### R1 (capabilities newuidmap/newgidmap) — **CLOS (preuves OK)**
`security.capability` restaurée byte à byte identique à S1-bis sur les deux binaires (`cap_setuid` newuidmap, `cap_setgid` newgidmap), modes/uid/gid/size conformes.

### R2 (propriétaires/groupes wall/write/journal) — **CLOS (preuves OK)**
`wall`/`write` = 02755 uid 0 gid 5 ; `/var/log/journal` = 02755 uid 0 gid 981 ; identiques à S1-bis sur les champs contrôlés.

### R3 (branche de livraison divergente) — **NON RÉSOLU (constat, hors périmètre de résolution)**
Divergence de branches constatée (voir §4). Aucune action de fusion/rebase demandée ni effectuée.

## 6) Recommandation (image uniquement) — pas un GO installation

- **Côté image v2 corrigée (`6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d`) : le NO-GO peut être levé sur le plan technique des critères R1/R2** (les échantillons debugfs exigés par la procédure, étape 3, sont désormais conformes à la référence S1-bis; e2fsck clean; périmètre de modification limité et prouvé).
- **Cela ne lève PAS le NO-GO installation global.** L'installation/qualification reste subordonnée à une décision explicite distincte de Rom nommant les SHA exacts de l'APK (`2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72`) et du disque v2 à installer (`6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d`), ainsi qu'au traitement/acceptation explicite de R3 (organisation des branches) et des autres limitations déjà consignées (artefacts moteur non reconstruits sur hôte CI local, cert debug APK, etc.).
- Aucune qualification S1/S2 n'a été réalisée.

*Contre-audit en lecture seule. Aucune modification, aucun rebuild, aucune installation, aucune qualification.*
