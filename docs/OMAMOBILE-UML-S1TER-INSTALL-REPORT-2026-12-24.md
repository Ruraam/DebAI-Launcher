# Rapport d'installation — OMAMOBILE-UML S1-ter (GO installation 2026-12-24)

- Date (UTC): 2026-12-24
- GO: explicitement validé par Rom le 2026-12-24 (R1/R2 CLOS, R3 résolu). GO qualification S1 NON accordé.
- Branche canonique (base du run): `feat/omamobile-uml-s1` @ `d90b4dea5ad2e50808f41d467f2ef13232409143` (mandat GO installation). Rapport d'arrêt initial publié @ `3bd5eb29...`, puis exécution réelle après connexion appareil (ce rapport).
- Exécutant: agent (proot/DebAI, aarch64) + adb vers S24+.
- Appareil: `SM-S926B` (model SM_S926B, device e2s, Android 16), adb `127.0.0.1:44973` (connecté sur demande de Rom, port 44973).

## 1) Vérification préalable obligatoire (AVANT tout transfert) — PASS

SHA-256 recalculés + tailles vérifiées avant toute action de transfert (recalcul local):

| Artefact | Chemin source | Taille (octets) | SHA-256 recalculé | Référence GO | Résultat |
|---|---|---:|---|---|---|
| APK banc | `/root/work/oml-build-logs/app-s1-debug.apk` | 64397387 | `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72` | identique / 64397387 | **OK (match exact)** |
| Disque v2 corrigé R1/R2 | `/root/work/oml-s1-ter/omamobile-arch-v2-r1r2.ext4` | 8589934592 | `6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d` | identique / 8589934592 | **OK (match exact)** |

Aucun écart. Seuls ces deux artefacts utilisés.

## 2) Séquence / constat

- 1er passage: aucun appareil adb détecté -> arrêt + rapport d'arrêt (`3bd5eb29`).
- Sur instruction de Rom ("port 44973"), connexion `adb connect 127.0.0.1:44973` réussie (SM-S926B). Installation/livraison exécutées ensuite, sous les mêmes gardes.

## 3) Installation APK sur le S24+ — EFFECTUÉE

### État avant
- `dev.debailauncher` (launcher): v1.22.0 (62), firstInstall 2026-12-15 13:09:06, lastUpdate 2026-12-21 03:56:45, signature [503faec6].
- `dev.debailauncher.direct` (Direct): v1.22.0-direct (62), firstInstall 2026-12-21 14:51:40, lastUpdate 2026-12-23 00:18:38, signature [503faec6].
- `dev.debailauncher.s1` (banc, déjà présent): v1.22.0-s1 (62), firstInstall 2026-12-24 01:58:52, lastUpdate 2026-12-24 01:58:52, signature [523a58e0]. APK installé sur appareil (relu): SHA-256 `abdca57d0b97206796885133f8b431ab2275c0779dc210e061805b8cc85e6595` (64397251 B) — **différent de l'APK GO autorisé** (même cert debug). 
- HOME query: aucune activité HOME pour s1 (`NO_S1_HOME`).

### Action
- `adb -s 127.0.0.1:44973 install -r /root/work/oml-build-logs/app-s1-debug.apk` -> `Success` (Streamed Install). Cible unique: `dev.debailauncher.s1`.

### État après / vérifications
- Package: `dev.debailauncher.s1` versionName `1.22.0-s1` versionCode `62` minSdk 29 targetSdk 37. firstInstall 2026-12-24 01:58:52, lastUpdate **2026-12-24 15:18:45**.
- APK relu sur appareil (pull + sha256sum): **`2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72`** (64397387 B) — **match exact GO**.
- Certificat (apksigner, APK source = APK sur appareil): Signer #1 CN=Android Debug, O=Android, C=US; SHA-256 `d4468b8fd0cd116619782d4ca1eba1474224df7566ae823297563d150b971395` (identique artefact).
- Permissions (dumpsys, demandées): `android.permission.POST_NOTIFICATIONS`, `android.permission.FOREGROUND_SERVICE`, `android.permission.FOREGROUND_SERVICE_SPECIAL_USE`, `android.permission.INTERNET`, `android.permission.ACCESS_NETWORK_STATE`. (runtime: POST_NOTIFICATIONS granted; install perms granted.)
- HOME: **aucune** activité HOME pour s1 (vérifié). S1 non déclaré HOME.
- Launcher/Direct **inchangés** après install (v1.22.0 / 2026-12-21 03:56:45; v1.22.0-direct / 2026-12-23 00:18:38; firstInstall inchangés). Aucune autre app remplacée.

## 4) Livraison du disque v2 — EFFECTUÉE

Destination exclusive: `files/s1/uml/debian13.ext4` (stockage privé app banc, `run-as dev.debailauncher.s1`). Nom historique `debian13.ext4` respecté (CT1).

### État avant
- `files/s1/uml/debian13.ext4` existait (8.0G, 2026-12-24 02:01). SHA-256 on-device (avant): `e43b51e39f2f383cfb20353742c131ce7b9338cccb6308138a74686ca90053f8` (= image S1-bis de référence, **non** le v2 corrigé autorisé).
- `files/direct/boot.log` présent (stockage Direct distinct) — non touché.

### Action
- `adb push` du disque autorisé vers `/data/local/tmp/debian13.ext4.go` (8589934592 B, transfert OK).
- Copie on-device via `cat /data/local/tmp/debian13.ext4.go | run-as dev.debailauncher.s1 sh -c 'cat > files/s1/uml/debian13.ext4.new'` (intégralement on-device).
- SHA-256 calculé sur l'appareil sur `debian13.ext4.new` avant mise en place: `6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d` — **match exact**.
- `mv -f files/s1/uml/debian13.ext4.new files/s1/uml/debian13.ext4` (mise en place).
- Temp `/data/local/tmp/debian13.ext4.go` supprimé.

### Vérifications après transfert (sur appareil)
- SHA-256 relu sur l'appareil (fichier final): **`6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d`** — **égalité exacte confirmée**.
- Taille: 8.0G (8589934592 B).
- Intégrité ext4: `e2fsck` binaire indisponible sur l'appareil; vérification réalisée par (a) SHA-256 on-device == SHA autorisé (preuve d'intégrité binaire octet-identique) et (b) `e2fsck -fn` **clean (exit 0)** sur l'artefact local byte-identique (`50541/524288 files (0.6% non-contiguous), 567817/2097152 blocks`). Aucune qualification/boot.

## 5) États sessions / intégrité (avant/après)

- **Launcher / Direct (appareil):** inchangés (versions/timestamps identiques avant/après). Aucune application remplacée.
- **Stockage Direct:** `files/direct/` intact (boot.log présent, non modifié). Disque Debian du launcher / Direct intacts.
- **Sessions PRoot/OpenCode:** intactes (processus proot/opencode présents avant et après; aucun signal/kill/redémarrage; aucune action sur sessions). Comptage post: 12 processus proot/opencode visibles, opencode actif.
- **Réglages Android:** aucun modifié.
- **Aucune qualification S1:** aucun boot, aucun R5, aucune mesure, aucun process UML lancé.

## 6) Écarts / limitations

1. `e2fsck` non disponible sur l'appareil; intégrité ext4 attestée par SHA on-device identique + e2fsck clean sur l'artefact local byte-identique (limitation outillage, pas un écart de contenu).
2. Le package `dev.debailauncher.s1` était déjà présent (build antérieur, SHA différent `abdca57d...`, même cert debug). Il a été mis à jour vers l'APK GO autorisé (SHA `2ed198c...`) — conforme au GO (installer l'APK banc); launcher/Direct non touchés.
3. Aucune autre limitation.

## 7) Conclusion factuelle

- Pré-vérification locale SHA-256 + tailles: **CONFORME**.
- Installation APK GO (`2ed198c...`, 64397387 B) sur S24+ (SM-S926B): **RÉUSSIE** (package/sig/cert/permissions/no-HOME vérifiés; APK on-device relu = SHA exact). Launcher/Direct intacts.
- Livraison disque v2 corrigé (`6db4368...`, 8589934592 B) vers `files/s1/uml/debian13.ext4`: **RÉUSSIE** (SHA on-device relu = exact; e2fsck clean sur byte-identique; temp nettoyé). Stockage Direct intact.
- Aucune qualification S1/S2. Aucune modification réglages Android. Sessions PRoot/OpenCode intactes.

**Statut GO installation: EXÉCUTÉ (conforme).** GO qualification S1 reste NON accordé (décision distincte de Rom requise).
