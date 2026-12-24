# Rapport forensique — mutation du disque banc OMAMOBILE-UML S1-ter

- Date (UTC): 2026-12-24
- Demande: enquête forensique (Rom, 2026-12-24). **Périmètre strict: lecture seule.** Aucune réinstallation, aucun boot, aucune correction, aucune re-livraison, aucune modification d'état on-device.
- Branche: `feat/omamobile-uml-s1` (rapport doc uniquement)
- Références: rapport install conforme `e098d42a` (SHA disque `6db4368e…2d` relu exact on-device) ; rapport qualification arrêtée `4df1d595`.

## 0) Préservation / empreintes (avant analyse)

Aucune modification on-device effectuée. Empreintes relevées en lecture seule:

| Preuve | Valeur |
|---|---|
| Disque on-device `files/s1/uml/debian13.ext4` (sha256sum via run-as) | `346fbb03273bf247c2784047e9ca0ff2329c183c7bb44f31aac68bd1ece36dbf` (8 589 934 592 B, mtime 2026-12-24 15:27 CET) |
| `init.ubd` (on-device) | `151b65866c2a76a9703e4502e4376cf858bdd9ce79775a090e72baccbd825ae3` (2560 B, 15:26) |
| `supervisor.ubd` (on-device) | `74652dd5e6910b34ab70964255d6a05fa30933d22b672a86b9a188a228769234` (6656 B, 15:26) |
| Copie de travail (analyse locale, lecture seule depuis device) | `/tmp/opencode/forensic/debian13.mutated.ext4` — SHA-256 `346fbb03273bf247c2784047e9ca0ff2329c183c7bb44f31aac68bd1ece36dbf` (identique on-device) |
| Image autorisée (référence locale) | `/root/work/oml-s1-ter/omamobile-arch-v2-r1r2.ext4` — SHA-256 `6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d` (8 589 934 592 B) |
| APK on-device (relu) | `2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72` (conforme) |

Horloge: host `2026-12-24 15:56:10 +0100 CET` ; device `15:56:10` Europe/Paris (`persist.sys.timezone=Europe/Paris`), uptime 1j22h. Pas d'écart observé (même fuseau/heure). Timestamps 15:26/15:27 = heure locale device (CET).

## 1) Chronologie (15:20–15:30, preuves)

| Heure (CET, device) | Événement | Source | Certitude |
|---|---|---|---|
| 15:18:45 | lastUpdate package `dev.debailauncher.s1` (install APK GO) | `dumpsys package` | haute |
| 15:23 (approx) | Disque autorisé `6db4368…` livré/mv en place `files/s1/uml/debian13.ext4` (SHA relu exact) | rapport `e098d42a` / trace opérateur (même session) | haute |
| **15:26** | Création `.uml/`, `.uml/k1r2hJ/` (mconsole socket + pidfile pid=7482), `hostfs/`, `tmp/`, `init.ubd`, `supervisor.ubd` | `ls -laR files/s1/uml/` on-device (run-as) | haute (mtime) |
| **15:26:58** | Mount ext4 du disque (root `/`) — écriture superbloc/journal | `dumpe2fs -h` image mutée: `Last mount time/Last write time 2026-12-24 15:26:58`, `Mount count 1`, `Last mounted on: /` | haute |
| 15:27 | mtime du fichier `debian13.ext4` | `ls -la` on-device | haute |
| 15:43:23.865 | lmkd reclaim `dev.debailauncher.s1` (pid 7412), 143196kB rss | logcat | haute |
| 15:43:23.885 | `Process dev.debailauncher.s1 (pid 7412) has died: cch+85 CEM` | logcat / ActivityManager | haute |
| 15:54:37.743 | Notification `dev.debailauncher.s1` (id=1, channel=`direct`, ONGOING_EVENT, action=1) dismissée par l'utilisateur | logcat SystemUI/Notification | haute |

Éléments absents: aucune ligne logcat de démarrage s1 autour de 15:26 dans le buffer (`logcat -d` ne remonte plus) ; aucun log console UML dans `files/s1/uml/`. Aucun process UML actif au moment de l'enquête.

## 2) Mécanisme de démarrage UML (code flavour s1)

Code analysé (read-only): `app/src/direct/kotlin/dev/omalauncher/direct/{DirectActivity.kt,DirectRuntime.kt,DirectBoot.kt,DirectService.kt,DirectPolicy.kt}` (`e098d42a`).

- **Point d'entrée**: `DirectActivity.onCreate()` (l.72) appelle `runtime.onOpen()` (l.85). Aucun broadcast receiver / aucun démarrage à l'installation du package.
- **Auto-démarrage à l'ouverture**: `DirectRuntime.onOpen()` (l.148-175) rafraîchit l'état disque puis: si `DirectLaunch.Boot` (disque installé, valide, pas recovery, pas unclean stop) -> `startNow(manual = false)` **automatiquement**. Si `Provision` (et `provisionsFromAsset(s1)=false`) -> erreur. Si `Recovery/Error` -> écran dédié, pas d'auto-boot.
- **Démarrage manuel possible**: boutons Start/Retry/Recovery Start -> `requestStart()` -> `startNow(manual=true)`.
- **startNow()**: log "boot requested", `DirectService.start(context)` (foreground service, notif channel `direct`, id 1, ONGOING), prépare `UmlRuntime`, crée `DirectBoot` (bootMode `Systemd` pour flavor s1), appelle `session.boot()`.
- **DirectBoot.boot()**: vérifie kernel `libuml.so`, disque ext4 valide; construit media `init.ubd`/`supervisor.ubd` dans `dir`; lance `umlKernelCommand(...).start()` (kernel UML), connecte mconsole/supervisor socket, lance reader/stages réseau/config, publie session terminal.
- **Flavor s1**: `defaultBootMode("s1")=Systemd`, `provisionsFromAsset("s1")=false`, `diskDirectory(...,"s1")=files/s1/uml`.

**Confrontation code ↔ traces**: cohérent avec un **démarrage automatique à l'ouverture de l'activité** (onOpen). Les traces confirment l'exécution du chemin de boot: artefacts runtime créés (init.ubd/supervisor.ubd/.uml/mconsole/pidfile/hostfs/tmp), service foreground (notification `direct` observée), process app s1 vivant (pid 7412) puis tué par lmkd. L'absence de logcat 15:26 empêche de dater la ligne "boot requested" directement, mais les mtimes 15:26 et le mount 15:26:58 concordent.

**Ce qui n'est PAS prouvé par le seul artefact runtime**: un boot userspace complet; la présence des artefacts runtime prouve que le code de boot côté app a tourné (jusqu'à création media + lancement process kernel au minimum), pas que systemd invité a fini de démarrer.

## 3) Nature de la mutation (comparaison lecture seule)

Comparaison binaire `cmp` par blocs 4K (script Python, lecture seule) entre image autorisée et copie mutée:

- Blocs différents: **29 / 2 097 152** (0.0014%), **18 224 bytes** différents, **13 plages**.
- Plages: `0` (superbloc), `1057,1179,1183-1184,1216,1220,1266,1921,1949,1969,1979,3876` (zone métadonnées FS: GDT/bitmaps/tables d'inodes/superbloc backups — `debugfs icheck` = "block not found", non mappés à un inode fichier), `1081344-1081359` (16 blocs contigus) = **inode 8 (journal ext4)**.
- `dumpe2fs` mutée vs autorisée (delta): `Last mounted on: /` (était `<not available>`), `Mount count 1` (0), `Last mount time/Last write time 15:26:58` (n/a / 13:48:15), `Filesystem features` +`needs_recovery,orphan_present`, `Journal features` +`journal_64bit journal_checksum_v3`, `Journal sequence 0x00000002` (0x1), `Journal start 1` (0). `Block count/Inode count/Free blocks/Free inodes/UUID` identiques (Free blocks 1529335, Free inodes 473747).
- **Aucun bloc de données de fichier modifié**; **aucune allocation** (free blocks/inodes inchangés). Aucune différence en dehors de superbloc + métadonnées FS + journal.

**Conclusion nature**: mutation cohérente avec un **mount ext4 en écriture par le noyau invité (UMl)** suivi d'un arrêt non propre (journal/needs_recovery/orphan). Incompatible avec une copie hôte, un redimensionnement `UmlGrowth` (taille identique, pas de changement de géométrie) ou une opération sparse. Compatible avec le kernel UML montant `/` rw.

## 4) Démarrage effectif de l'invité

Distinction demandée:

- **Démarrage UML (côté app/hôte Android, runner)**: **OUI (preuves fortes)**. Artefacts `.uml/k1r2hJ/{mconsole,pid(7482)}` créés, init.ubd/supervisor.ubd présents, service foreground `direct` notifié, process app s1 (pid 7412) exécuté.
- **Lancement du noyau invité (kernel UML)**: **OUI (preuves fortes)**. Pidfile mconsole (7482), socket mconsole créé; surtout **preuve FS**: disque monté (`Last mounted on /`, mount count 1, timestamp 15:26:58, journal écrit, needs_recovery) — seul le kernel invité monte le root ext4. Le process 7482 n'est plus actif au moment de l'enquête.
- **Démarrage effectif de systemd / userspace**: **NON PROUVÉ (et indices contraires forts)**. Aucune trace persistante userspace: `/etc/machine-id` vide; `/var/log/journal` vide; `/root` sans `.bash_history` (seulement `.ssh` ancien); `/var/log/wtmp,btmp,lastlog` taille 0; aucun fichier créé/modifié (free inodes/blocs identiques; 0 bloc data fichier diff). Aucun journal console capturé. On **ne peut pas affirmer** qu'aucun binaire userspace n'a exécuté en RAM, mais il n'a laissé **aucune écriture persistante** observable; le mount root + journal est explicable par le kernel seul (mount) puis arrêt non propre.

Stade maximal prouvé: **kernel UML lancé et root ext4 monté en écriture (15:26:58), puis arrêt non propre** (needs_recovery). Userspace/systemd: non démontré.

## 5) Conclusion

### Cause établie (niveau de preuve: haut)
1. L'app `dev.debailauncher.s1` a été ouverte après livraison (15:23). `DirectActivity.onCreate()` -> `DirectRuntime.onOpen()` a déclenché **automatiquement** `startNow(manual=false)` car le disque était installé/valide (chemin de code confirmé).
2. `DirectBoot.boot()` a démarré le kernel UML (création init/supervisor media, process UML, mconsole pid 7482) et le service foreground `direct`.
3. Le **kernel invité a monté** `debian13.ext4` en rw comme `/` à 15:26:58, modifiant superbloc/journal (29 blocs metadata). Aucune écriture userspace persistante détectée.
4. L'app Android s1 (pid 7412) a été tuée par lmkd à 15:43:23 (pression mémoire). Le disque est resté en état `needs_recovery` (arrêt non propre). Le hash a divergé de l'artefact autorisé.

### Hypothèses classées
- **H1 (très probable, preuves fortes)**: ouverture manuelle de l'app s1 par l'utilisateur après installation -> auto-boot. (Preuve: auto-boot onOpen confirmé dans le code; notification/artefacts/runtime observés; pas d'autre déclencheur dans le code.)
- **H2 (faible)**: déclenchement par un autre chemin système ouvrant l'activité — aucune preuve, le code ne montre pas de receiver.

### Éléments manquants (empêchant certitude absolue sur certains points)
- Logcat 15:25–15:27 absent du buffer (pas de ligne "boot requested"/Activity start). Heure exacte d'ouverture de l'activité non horodatée directement.
- Aucun journal console UML/bootlog capturé (et aucun log console trouvé sur disque). Impossible de prouver le stade kernel exact au-delà du mount root.
- PID 7482 (kernel UML) : moment de terminaison inconnu.

### Garde technique proposée (anti-mutation avant qualification)
- Vérifier SHA-256 du disque (et de l'APK) **immédiatement avant** tout démarrage/qualification; **arrêt bloquant** sur écart (déjà appliqué — a permis de détecter la mutation).
- Ne **jamais ouvrir/lancer** l'app s1 entre livraison et qualification; traiter toute ouverture comme potentiellement mutante (auto-boot onOpen).
- Marquer le disque livré en **lecture seule** / copie de référence scellée + travailler sur une copie jetable pour qualification; ou désactiver l'auto-boot avant qualification (changement code = GO distinct).
- Ajouter un garde "no-boot unless explicit qualification flag" (GO distinct, code).
- Conserver une empreinte post-livraison et la re-vérifier au moment du GO qualif.

## 6) Limites
- Aucune modification on-device; aucune image montée; aucune commande destructive.
- Copie mutée extraite par `adb exec-out run-as cat` (lecture seule) pour analyse locale; SHA de la copie = SHA on-device.
- Analyse FS via `dumpe2fs/debugfs` read-only uniquement.
- La conclusion sur "systemd non démarré" est fondée sur l'absence de traces persistantes (fort indice), pas sur une preuve négative absolue.
