# Rapport d'installation — OMAMOBILE-UML S1-ter (GO installation 2026-12-24)

- Date (UTC): 2026-12-24
- GO: explicitement validé par Rom le 2026-12-24 (R1/R2 CLOS, R3 résolu). GO qualification S1 NON accordé.
- Branche canonique: `feat/omamobile-uml-s1` @ `d90b4dea5ad2e50808f41d467f2ef13232409143` (HEAD au moment du run, incluant le mandat GO installation)
- Exécutant: agent (proot/DebAI, aarch64), lecture/commande locale + adb

## 1) Vérification préalable obligatoire (AVANT tout transfert) — PASS

Artefacts sources (locaux), SHA-256 recalculés + tailles vérifiées avant toute action de transfert:

| Artefact | Chemin source | Taille (octets) | SHA-256 recalculé | Référence GO | Résultat |
|---|---|---:|---|---|---|
| APK banc | `/root/work/oml-build-logs/app-s1-debug.apk` | 64397387 | `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72` | identique / 64397387 | **OK (match exact)** |
| Disque v2 corrigé R1/R2 | `/root/work/oml-s1-ter/omamobile-arch-v2-r1r2.ext4` | 8589934592 | `6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d` | identique / 8589934592 | **OK (match exact)** |

Aucun écart de SHA ni de taille. Les deux artefacts sont les seuls candidats considérés.

## 2) État / tentative d'accès appareil (S24+)

- `adb` présent (`/usr/bin/adb`, Android Debug Bridge 1.0.41, 34.0.5-debian, aarch64).
- `adb devices -l` : **aucun appareil** listé ("List of devices attached" vide).
- `adb mdns services` : aucun service. `adb reconnect` : "no devices/emulators found".
- Aucune interface `pm/cmd` locale disponible dans ce proot; aucun port adb sans fil détecté localement.

**Constat bloquant:** aucun appareil S24+ accessible via adb depuis cet environnement. Conformément à la garde ("En cas de différence d'état... arrêt, conservation des preuves et rapport au constat"), **aucun transfert et aucune installation n'ont été effectués**.

## 3) Installation APK — NON EFFECTUÉE (bloqué, aucun transfert)

- APK NON installé (aucun `adb install` exécuté).
- Package attendu (réf. artefact): `dev.debailauncher.s1`, version 1.22.0-s1 (62), activité `dev.omalauncher.direct.DirectActivity`, **zéro catégorie HOME** (vérifié sur l'APK source lors du build/contre-audit; non re-vérifié sur appareil car non installé).
- Certificat (réf. artefact): Android Debug, SHA-256 `d4468b8fd0cd116619782d4ca1eba1474224df7566ae823297563d150b971395` (non re-vérifié sur appareil).
- Permissions (réf. manifeste S1): INTERNET, ACCESS_NETWORK_STATE, FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, POST_NOTIFICATIONS (+ permission dynamique package). Non vérifiées sur appareil.
- **Aucun remplacement/écrasement d'application existante effectué.**

## 4) Livraison disque v2 — NON EFFECTUÉE (bloqué, aucun transfert)

- Disque **NON transféré**. Destination prévue (non créée/modifiée): `files/s1/uml/debian13.ext4` (stockage privé de l'application banc, nom CT1).
- SHA-256 relu sur appareil: **N/A** (pas de transfert).
- Intégrité ext4 sur appareil: **N/A** (pas de transfert). Intégrité source locale (référence, déjà prouvée): `e2fsck -fn` clean (exit 0) sur l'image v2 corrigée (rapport R1/R2 / contre-audit).
- Aucune qualification/boot effectué.

## 5) États avant/après (ce qui est observable)

- **Launcher / Direct (sur appareil):** état avant/après non observable sans adb; **aucune action d'installation/remplacement effectuée**, donc aucun changement induit par ce run.
- **Sessions PRoot/OpenCode:** intactes (aucune action sur sessions; aucun signal/kill; aucun redémarrage).
- **Disque Debian du launcher / disque Direct:** intacts (aucun transfert, aucune modification).
- **Réglages Android:** aucun modifié.
- **Git/worktree:** branche canonique `feat/omamobile-uml-s1` alignée sur `d90b4dea` puis ce rapport ajouté; aucun changement de code; `app/src/main/assets/uml/` reste untracked local (généré auparavant).

## 6) Écarts / limitations / échecs

1. **BLOQUANT — appareil S24+ non accessible via adb** (aucun device). Installation APK et livraison disque impossibles dans cet environnement.
2. Vérifications post-install/post-transfert sur appareil (SHA relu, e2fsck sur copie appareil, package/permissions/HOME/cert sur appareil, état launcher/Direct sur appareil) **non réalisées** car aucun transfert/install effectué.
3. Aucune rustine ni contournement tenté.

## 7) Conclusion factuelle

- Pré-vérification locale SHA-256 + tailles des deux artefacts autorisés: **CONFORME (match exact)**.
- Installation APK sur S24+: **NON EFFECTUÉE** (device adb absent).
- Livraison disque v2 vers `files/s1/uml/debian13.ext4`: **NON EFFECTUÉE** (device adb absent).
- Aucun artefact non autorisé utilisé. Aucun transfert. Aucun remplacement d'application. Aucune qualification S1/S2. Aucun réglage Android modifié. Sessions PRoot/OpenCode et disques Debian/Direct intacts.

**Statut du GO installation: NON EXÉCUTÉ (arrêt sur prérequis appareil absent).** GO qualification S1 reste NON accordé. Décision/relance requise (connecter le S24+ en adb puis relancer le GO installation nommant les mêmes SHA).
