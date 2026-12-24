# Rapport d'artefact — GO génération/build OmaMobile-UML v2 (S1-ter)

- Date (UTC): 2026-12-24
- Base: `feat/omamobile-uml-s1` @ `ab1ddac57ed326d355e1dc71f80e3f7ae2df2046` (procédure `docs/S1-ter-PROCEDURE-FINALE.md` faisant foi)
- GO: génération/build validé par Rom le 2026-12-24 (périmètre strict). Aucune installation/livraison sur appareil, aucune modification de code, pas de S2.
- Statut: **BUILD/CONTROLES EFFECTUÉS — installation NO-GO tant que GO installation distinct non donné (SHA nommés ci-dessous).**

## 1) Préconditions (étape 1)

- Arbre DebAI/UML (travail): `/root/work/omamobile-uml`, branche `feat/omamobile-uml-s1-base` @ `ab1ddac5` (propre avant ajout des assets générés). `680a4fafce8e421812fe132178d56e9c3797163b` est ancêtre (`merge-base --is-ancestor` = YES). Remote: `https://github.com/Ruraam/DebAI-Launcher`.
- Staging build S1: `/tmp/opencode/uml-s1/launcher` @ `ab1ddac5` (`feat/omamobile-uml-s1`), `local.properties` `sdk.dir=/opt/android-sdk`.
- OmaMobile re-épinglé (ls-remote): repo `https://github.com/omamobile/omamobile`, `origin/main` = `0abae365dc980cf8b0531dbd43cb5b54ff49a92e` (tête distante constatée au run). `f3aeb4b79a40a16c2b2f149f56b83c21af7ddb7c` présent. Delta `f3aeb4b..0abae365` = 16 fichiers, 305+/36-, limité à `device/husky/*`, `packages/omamobile-device-husky/*`, `tests/*`, `tools/{husky-deadman-phone,review-round}`, `.claude/skills/review-round/SKILL.md` — **aucun** fichier rootfs/shell/noyau/partagé. Aucune qualification rootfs/shell/noyau impactée (constat conforme CT6 / procédure).
- Artefacts moteur épinglés (SHA, pré-construits NDK r27 Android 30 aarch64 statiques, provenance staging S1 local `/tmp/opencode/uml-s1/launcher/app/src/main/jniLibs/arm64-v8a/`):
  - `libuml.so`     SHA256 `63a154068fb11a29bbea075607f76191a0372485bb6b55bb7f7f9faad7f8a0c9` — ELF64 EXEC AArch64, statically linked, for Android 30, built by NDK r27 (12077973), stripped
  - `libumlstub.so` SHA256 `27273efe3344f5ea48e30fc0bd9c564f8ba56ad7e9e4662868c95ee1609b0f55` — ELF64 EXEC AArch64, statically linked, stripped
  - `libumlrun.so`  SHA256 `95906914be9c6c79ae610bcad70d3888d2d45fe713fecd14334693a91c845f46` — ELF64 EXEC AArch64, statically linked, for Android 30, built by NDK r27 (12077973), stripped
  - `libumpasst.so` SHA256 `fa17f5ba7ce9a124a29f8abe9c30ca07f132376b34d5ce9ad16fb047a5232c27` — ELF64 EXEC AArch64, statically linked, for Android 30, built by NDK r27 (12077973), stripped
  - `libumnet.so`   SHA256 `fae55bf3741e590cf4571ce5a8dc239cd2bea8f6ca257b6a2206be0238e87e13` — ELF64 EXEC AArch64, statically linked, for Android 30, built by NDK r27 (12077973), stripped
  - Limitation consignée: artefacts non reconstruits sur cet hôte (aarch64/proot; NDK Linux prébuilt x86_64 non exécutable nativement sans binfmt). SHA journalisés = empreinte de la référence utilisée pour ce build.
- Scripts de fetch (versions épinglées, lues du dépôt ab1ddac5): `fetch-proot.sh` PROOT=5.1.107.105, TALLOC=2.5.0, NDK_VERSION=30.0.16248370 ; `fetch-ghostty-vt.sh` GHOSTTY_TAG=vt-1.1.0 GHOSTTY_COMMIT=58deb5fb92503433c9da25047f9e7932b0ef1a2c ZIG_VERSION=0.17.1 (NDK depuis fetch-proot) ; `fetch-sherpa.sh` CMAKE_VERSION=3.22.1 ORT_VERSION=1.28.2 (NDK depuis fetch-proot).

## 2) Génération des assets (étape 2)

Commandes (dans l'arbre ab1ddac5):
- `scripts/build-uml-init-deb.sh app/src/main/assets/uml/init.deb`
- `scripts/build-uml-supervisor-deb.sh 0.1.10 app/src/main/assets/uml/supervisor.deb`

SHA-256 générés:
- `init.deb`       `7aa99347f933ecd3d2cd1067ac35699fda6e283da39c51eae0c6f2307ee7fd32` (2328 bytes)
- `supervisor.deb` `fe7203305f544d5c448ea6f129fe5b671afedc7f961f8eeb7ae9e46b7592b996` (6472 bytes)

dpkg-deb --info (extraits):
- `debai-uml-init` 0.1.1, all, Depends: bash, coreutils, grep, libc-bin, mount, util-linux
- `debai-uml-supervisor` 0.1.10, all, Depends: perl (>= 5.40), bash, coreutils, util-linux, mount

dpkg-deb -c (contrôle contenu):
- init: `./usr/lib/debai/uml-check-dev`, `./usr/lib/debai/uml-init`, copyright
- supervisor: `./usr/lib/debai/uml-supervisor.pl`, `./usr/lib/debai/uml-supervisor-systemd`, `./usr/lib/debai/uml-shutdown.pl`, `./usr/lib/debai/uml-callback`, `./usr/lib/debai/bin/xdg-open`, `./usr/lib/debai/bin/x-www-browser -> xdg-open`, `./usr/lib/systemd/system/debai-uml-supervisor.service`, copyright

## 3) Construction image v2 (étape 3, recette CT2/CT4)

- Source racine: copie de `/tmp/opencode/uml-s1/arch-root` (image Arch préparée S1-bis, base ALARM + perl + superviseur). **Non modifiée.** Copie de travail: `/root/work/oml-s1-ter/v2-root`.
- Modifications appliquées (recette CT2/CT4):
  - `systemd-resolved.service` masqué (`/dev/null`), alias `dbus-org.freedesktop.resolve1.service` masqué. `/etc/resolv.conf` remplacé par **fichier régulier vide** (size 0, mode 0600).
  - `NetworkManager.service` absent (N/A, conforme). `sddm.service` absent (N/A).
  - `sshd.service`, `sshd@.service`, `sshd.socket` masqués (`/dev/null`); entrée want sshd retirée de `multi-user.target.wants`.
  - `systemd-oomd.service` masqué (confirmé).
  - `default.target` -> `/usr/lib/systemd/system/multi-user.target` (symlink).
  - Aucun `.network` pour `vec0` (fichiers présents: `en.network`, `eth.network` sous `/etc/systemd/network` + stock 80-*.network sous `/usr/lib/systemd/network` — aucun ne matche vec0; conformes CT2).
  - Superviseur recopié comme fichiers depuis les sources du dépôt (supervisor.pl/systemd/shutdown.pl/callback/xdg-open + service). `perl` présent (`/usr/bin/perl`).
- Taille R7 recalculée:
  - used_bytes = 2180746677 (2079.7 MiB)
  - min = used*12/10 + 768 MiB = 3263.7 MiB -> arrondi 64 MiB = **3264 MiB**
  - taille image choisie = **8192 MiB** (8589934592 bytes) >= 3264 MiB : OK
- Construction image: `mke2fs -q -t ext4 -b 4096 -d <v2-root> -F <img>` (8192M). (Note: `mount -o loop` indisponible en proot; `mke2fs -d` utilisé.)
- e2fsck: `e2fsck -fn` **exit 0, clean** (`50541/524288 files (0.6% non-contiguous), 567815/2097152 blocks`).
- debugfs échantillons:
  - `/usr/bin/passwd` mode 04755 uid 0 gid 0 (setuid) OK
  - `/usr/bin/su` mode 04755 uid 0 gid 0 OK
  - `/usr/bin/mount` mode 04755 uid 0 gid 0 OK
  - `/usr/bin/newuidmap` mode 0755 uid 0 gid 0, xattrs: `security.selinux` uniquement (pas de `security.capability`) — constat
  - `/usr/bin/newgidmap` mode 0755 uid 0 gid 0, xattrs: `security.selinux` uniquement — constat
  - `/etc/resolv.conf` regular file mode 0600 uid 0 gid 0 size 0 OK
  - `/etc/systemd/system/default.target` symlink -> `/usr/lib/systemd/system/multi-user.target` OK
  - propriétaires non-root dans l'arbre image: **aucun** trouvé (`find ! -uid 0 -o ! -gid 0` = 0) — constat honnête.
- SHA-256 image v2: `a5080c881f98323363326339a479eb7745a2d3a70c925fc04094062bce1af6c5`
- Taille image v2: `8589934592` bytes (8192 MiB)

## 4) Construction APK banc + C1–C5 (étapes 4)

- APK construit: `:app:assembleS1Debug` (staging `/tmp/opencode/uml-s1/launcher` @ ab1ddac5, assets .deb générés copiés dans `app/src/main/assets/uml/`, jniLibs moteur épinglés présents). BUILD SUCCESSFUL.
- Artefact: `app-s1-debug.apk`
  - SHA-256: `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72`
  - Taille: `64397387` bytes

### C1 — Présence des assets exigés
- `assets/uml/init.deb` présent, 2328 bytes. SHA identique au généré (`7aa9934...`).
- `assets/uml/supervisor.deb` présent, 6472 bytes. SHA identique au généré (`fe72033...`).
- `assets/uml/rootfs.ext4` **absent** (non requis; décision: pas confondu avec le disque cible CT1). Conforme.
**C1: PASS**

### C2 — Contenu des .deb
- init: `debai-uml-init` 0.1.1, Depends bash/coreutils/grep/libc-bin/mount/util-linux; contient `uml-init`, `uml-check-dev`. OK.
- supervisor: `debai-uml-supervisor` 0.1.10, Depends `perl (>= 5.40)`, bash/coreutils/util-linux/mount; contient `uml-supervisor.pl`, `uml-supervisor-systemd`, `uml-shutdown.pl`, `debai-uml-supervisor.service`, `xdg-open`, `x-www-browser`. OK.
**C2: PASS**

### C3 — Bibliothèques natives
- Présentes: `lib/arm64-v8a/libuml.so`, `libumlstub.so`, `libumlrun.so`, `libumpasst.so`, `libumnet.so`. OK.
- SHA `libuml.so` (APK) = `63a154068fb11a29bbea075607f76191a0372485bb6b55bb7f7f9faad7f8a0c9` = SHA artefact moteur épinglé. OK.
- ELF: tous AArch64, EXEC, statically linked (NDK r27 Android 30 pour uml/umlrun/umnet/umpasst; umlstub stripped). OK.
**C3: PASS**

### C4 — Manifeste et signature
- Package: `dev.debailauncher.s1` (versionName 1.22.0-s1, versionCode 62). OK.
- Catégorie HOME: **aucune** (`grep HOME` = absent). OK.
- Launchable activity: `dev.omalauncher.direct.DirectActivity`. OK.
- Permissions (badging): `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `dev.debailauncher.s1.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. Le flavor s1 utilise le manifeste Direct (`manifest.srcFile("src/direct/AndroidManifest.xml")`) qui retire les permissions sensibles (LOCAL_NETWORK/RECORD_AUDIO/LOCATION/CALENDAR/CONTACTS/CALL_PHONE/BLUETOOTH*/STORAGE/PHONE_STATE/REQUEST_DELETE_PACKAGES). Cohérent avec le manifeste Direct attendu; pas de permission HOME.
- Certificat (apksigner --print-certs): Signer #1 CN=Android Debug, O=Android, C=US; SHA-256 `d4468b8fd0cd116619782d4ca1eba1474224df7566ae823297563d150b971395`.
**C4: PASS (avec note certificat debug)**

### C5 — Empreintes et état
- APK SHA-256: `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72`, taille 64397387. OK.
- Image v2: `e2fsck -fn` clean (exit 0), SHA-256 `a5080c881f98323363326339a479eb7745a2d3a70c925fc04094062bce1af6c5`, taille 8589934592. OK.
- `git status` (arbre travail): `?? app/src/main/assets/uml/` (assets générés, entrée générée attendue) + ce rapport. Staging uml-s1: assets .deb copiés + `build/` (générés). Aucune modification de code source.
**C5: PASS**

## 5) Écarts / limitations honnêtes

1. **Artefacts moteur non reconstruits sur cet hôte** (NDK Linux x86_64 indisponible nativement sur aarch64/proot sans binfmt). Réutilisation des binaires pré-construits du staging S1 (SHA épinglés ci-dessus). Provenance locale, non un run CI GitHub Actions re-téléchargé.
2. **newuidmap/newgidmap sans capability `security.capability`** dans l'image (0755 root:root, selinux xattr seulement); aucun fichier non-root dans l'arbre. Constat fidèle de la base Arch utilisée; à noter pour qualification (la procédure demandait de rapporter ces échantillons).
3. **`sudo` absent** de la base Arch (échantillon setuid rapporté sur passwd/su/mount).
4. **Certificat APK = debug keystore** (Android Debug), non keystore CI release.
5. **APK existant pré-build trouvé** (`/tmp/opencode/uml-s1/launcher/app/build/outputs/apk/s1/debug/app-s1-debug.apk` avant ajout assets) ne contenait pas les `.deb` UML (C1 aurait échoué) — l'APK rapporté ici est un **rebuild** avec assets inclus.
6. **Aucune installation/livraison sur appareil** effectuée (conforme GO). Aucun `adb`, aucun push.
7. **S2 reste NO-GO.** Pas de fusion/PR/tag/release.

## 6) Artefacts (références locales)

- Image v2: `/root/work/oml-s1-ter/omamobile-arch-v2.ext4` (SHA `a5080c8...`)
- APK S1 banc: `/root/work/oml-build-logs/app-s1-debug.apk` (SHA `2ed198c...`)
- Logs/preuves: `/root/work/oml-build-logs/` (e2fsck, debugfs samples, C1-C5, preconditions, sha256)
- Racine v2 (source): `/root/work/oml-s1-ter/v2-root/` (copie de travail; `/tmp/opencode/uml-s1/arch-root` inchangé)

## 7) Décision

- **C1-C5: PASS.**
- **Installation/livraison sur S24+: NO-GO** (pas autorisé par ce GO). Le GO installation devra nommer le SHA exact de l'APK (`2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72`) et du disque v2 (`a5080c881f98323363326339a479eb7745a2d3a70c925fc04094062bce1af6c5`).
- Prochaine étape (sur décision distincte de Rom): GO installation nommant ces SHA.
