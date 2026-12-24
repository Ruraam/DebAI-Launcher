# Rapport de qualification S1 — OMAMOBILE-UML (GO 2026-12-24)

- Date (UTC): 2026-12-24
- GO: explicite Rom 2026-12-24 (qualification S1 uniquement). S2 NO-GO.
- Branche canonique: `feat/omamobile-uml-s1`
- HEAD de référence (GO): `e098d42a4e9870b4d3f52d8a1584017af7f1f407`
- Exécutant: agent (proot/DebAI, aarch64) + adb S24+
- Appareil: SM-S926B (Samsung SM_S926B / e2s, Android 16), adb `127.0.0.1:44973`

## 1) Vérification d'identité des artefacts (obligatoire avant démarrage)

| Artefact | Référence GO (SHA-256) | Taille réf. | SHA-256 constaté (on-device/local) | Taille constatée | Résultat |
|---|---|---:|---|---:|---|
| APK banc (installé) | `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72` | 64397387 | `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72` (relu sur appareil, pull+sha256sum) | 64397387 | **OK (match exact)** |
| Disque v2 corrigé R1/R2 (sur appareil) | `6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d` | 8589934592 | `346fbb03273bf247c2784047e9ca0ff2329c183c7bb44f31aac68bd1ece36dbf` (on-device `sha256sum files/s1/uml/debian13.ext4`) | 8589934592 | **DIVERGENCE (SHA différent, taille identique)** |

Contrôle local des sources autorisées (inchangées) : APK `2ed198c...` OK, disque `6db4368...` OK.

**Conclusion pré-démarrage: DIVERGENCE D'IDENTITÉ DISQUE — ARRÊT IMMÉDIAT (conformément au GO).** Aucun démarrage de qualification effectué.

## 2) Preuves brutes de la divergence / état du stockage S1

Constat sur l'appareil (lecture seule, `run-as dev.debailauncher.s1`):

- `files/s1/uml/debian13.ext4` : `-rw-rw-rw- 1 u0_a366 u0_a366 8589934592 2026-12-24 15:27 debian13.ext4` ; SHA-256 `346fbb03273bf247c2784047e9ca0ff2329c183c7bb44f31aac68bd1ece36dbf`.
- Artefacts présents dans `files/s1/uml/` (indiquant un démarrage/boot UML antérieur ayant modifié l'image) :
  - `.uml/` (dir, 2026-12-24 15:26) contenant `k1r2hJ/`
  - `hostfs/` (dir, 2026-12-24 15:26, vide)
  - `tmp/` (dir, 2026-12-24 15:26, vide)
  - `init.ubd` (2560 B, 2026-12-24 15:26) SHA-256 `151b65866c2a76a9703e4502e4376cf858bdd9ce79775a090e72baccbd825ae3`
  - `supervisor.ubd` (6656 B, 2026-12-24 15:26) SHA-256 `74652dd5e6910b34ab70964255d6a05fa30933d22b672a86b9a188a228769234`
- Aucun fichier journal `*.log`/`console*` trouvé dans `files/s1/uml/` (find).

Interprétation factuelle: le disque (image ext4) a été modifié après livraison (hash différent du SHA autorisé, mtime 15:27) et des artefacts de runtime UML sont présents (15:26). L'identité du disque n'est plus celle de l'artefact autorisé `6db4368...`. La cause probable est un boot/lancement UML ayant écrit sur l'image; ce rapport ne spéculte pas au-delà des preuves observées.

## 3) Qualification S1 (démarrage/boot/R5/mesures) — NON EXÉCUTÉE

- Démarrage UML via APK banc S1 : **NON effectué** (arrêt avant démarrage).
- **R5 (critère bloquant/prioritaire, page invité 16 Kio / userspace Arch 4 Kio)** : **NON évalué** (aucun boot lancé). Aucune preuve R5 collectée car aucun démarrage autorisé après divergence.
- Temps de boot / RAM / processus / état systemd/services : **NON mesurés** (qualification non démarrée).
- Journal UML complet : **inexistant** (aucun log console trouvé dans `files/s1/uml/`).

Aucun contournement tenté. Aucun binaire/noyau/APK/disque modifié.

## 4) Gardes (avant/après)

- Sessions PRoot/OpenCode: intactes (processus opencode/proot actifs; aucun signal/kill/redémarrage).
- Debian du launcher et disque Direct: intacts. `files/direct/` inchangé (boot.log présent). Aucun stockage Direct modifié.
- Launcher/Direct: inchangés (v1.22.0 lastUpdate 2026-12-21 03:56:45; v1.22.0-direct lastUpdate 2026-12-23 00:18:38).
- Aucun HOME ajouté. Aucun réglage Android modifié. Aucune réinstallation/remplacement d'application. Aucun changement des artefacts de référence (sources locales intactes).
- Aucun process UML en cours (`ps -A | grep -i uml` vide).
- S2: NO-GO.

## 5) Verdict

**FAIL (pré-démarrage, bloquant) — qualification S1 NON exécutée.**

Motif: divergence d'identité du disque on-device avant démarrage (`346fbb03...` observé ≠ `6db4368...` autorisé par le GO), alors que le GO impose la vérification d'identité avant démarrage et l'arrêt immédiat en cas de divergence. L'APK est conforme. R5 non évalué (aucun boot). Aucun résultat partiel ne doit être interprété comme une qualification.

## 6) Limites / blocages / suite

- Blocage: le disque sur appareil n'est plus l'artefact autorisé. Des artefacts de runtime UML (init.ubd/supervisor.ubd/.uml/hostfs/tmp) datés 15:26 sont présents, cohérents avec une modification du disque par exécution.
- Aucune action corrective entreprise (interdite sans GO distinct). Aucune réinstallation, aucun rebuild, aucun patch.
- Suite possible (sur **GO distinct de Rom uniquement**): rétablir le disque autorisé `6db4368...` (re-livraison contrôlée) puis relancer la qualification S1; ou décider d'une autre voie. Toute correction/modification/construction nécessite un GO distinct.

*Rapport factuel. Aucune correction, aucun contournement, aucune qualification S2.*
