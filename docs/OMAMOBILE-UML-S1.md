# Omamobile-UML S1 / S1-bis — Arch Linux ARM + systemd dans UML

**Date** : 2026-12-23.
**Branche S1** : `feat/omamobile-uml-s1`, créée depuis le runtime UML qualifié
`feat/debai-direct` **`84bcda1dca5b995bc59f2acf058390f4f96d8fe4`** (nommé et épinglé au départ).
**G2 non touchée** : `feat/debai-direct-spike` reste
`6d5635e6400e367b3ed54200daeaf34c224716d6`.
**Sources S0** : `omamobile/omamobile` `f3aeb4b79a40a16c2b2f149f56b83c21af7ddb7c`,
`zweck/omdroid` `d5b981b66a53777021030815c1eddec8843e556b`, noyau UML
`zalexdev/linux-um-arm64` `32e5e10b81d8882bdaf77b71e4106a941840c750`.
**Environnement** : Galaxy S24+, Android `6.1.157-android14-11` aarch64, session
Debian/Omarchy sous `libproot.so` (PID traceur `30507`), page hôte **4 096** octets
(`getconf PAGE_SIZE`), 11 203 MiB de RAM, 10 CPU visibles.

## Verdict

**NO-GO S2.** R5 n'a pas de résultat d'exécution : UML ne peut pas démarrer dans
cette session, car `libuml.so` est tracé par `libproot.so` et reste en état
`t (tracing stop)`. Aucun binaire n'a échoué, mais aucun n'a été chargé non plus.

L'APK du profil S1 a été construit et inspecté (section 4). Il **n'a pas été
installé** : l'autorisation d'installation de Rom est nécessaire, et R5 comme le
boot systemd restent à mesurer sur le S24+.

## 1. R5 — binaires Arch ARM critiques sur page invitée 16 K

### 1.1 Rootfs Arch préparé

| Élément | Valeur |
|---|---|
| Miroir | `https://fl.us.mirror.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz` |
| Date du fichier | `Last-Modified: Wed, 05 Aug 2026 12:41:36 GMT` |
| Taille | 829 367 415 octets |
| MD5 (vérifié) | `23eec86365b24f7913c403e8f4e8719b` |
| SHA-256 | `42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319` |
| Membres | 49 104 |
| Extrait | 2,1 GiB, 166 paquets |
| SHA-256 liste paquet/version | `0decff830fcecf3425c3b51c0cab90425d0328a08345e54c5800b9d50f7cbc96` |
| Versions clés | systemd 261.2-1, pacman 7.1.0.r9.g54d9411-2, glibc 2.43+r22+g8362e8ce10b2-2, bash 5.3.15-1 |
| Image ext4 | 8 GiB apparente, blocs de 4096, 549 822 blocs utilisés (2 148 Mio), 1 547 330 libres |
| Méthode R7 | `used = 2 105 MiB` → `2 105×12/10 + 768 = 3 328 MiB` minimum |

`quickshell` n'est pas dans la base Arch : non testable sans installation
supplémentaire.

### 1.2 Artefact UML utilisé

- Noyau K3 : `63a154068fb11a29bbea075607f76191a0372485bb6b55bb7f7f9faad7f8a0c9`,
  9 169 320 octets, config `6cb0aed89b78af279abef1319d5accac525c68b74d5daaa6e0dbedf7be881ddb`,
  provenance `run 50672677900` (`/root/work/b18/k3/provenance-K3.txt`).
- `libumlstub.so` : `27273efe3344f5ea48e30fc0bd9c564f8ba56ad7e9e4662868c95ee1609b0f55`.

La config K3 confirme les constats S0 : `CONFIG_PAGE_SIZE_16KB=y`, `CONFIG_SMP=y`,
`CONFIG_NR_CPUS=4`, `CONFIG_SECCOMP=y`, et `# CONFIG_PSI`,
`# CONFIG_FANOTIFY`, `# CONFIG_AUDIT`, `# CONFIG_CFS_BANDWIDTH`,
`# CONFIG_BPF_SYSCALL` non activés.

### 1.3 Blocage constaté

Commande :

```sh
TMPDIR=$PWD/tmp ./native/libuml.so mem=1024M \
  stub_exe=$PWD/native/libumlstub.so ubd0=$PWD/arch.img \
  root=/dev/ubda rw init=/bin/sh con=null con0=fd:0,fd:1 hostfs=$PWD/hostfs
```

Dernières lignes avant tout message `Linux version` :

```text
Userspace mode: ptrace
Checking that ptrace can change system call numbers...OK
Checking syscall emulation for ptrace...missing
Checking syscall cancellation instead...OK
Host lacks PTRACE_SYSEMU; using PTRACE_SYSCALL with syscall cancellation (one extra ptrace call per guest syscall)
```

État du processus pendant le blocage :

```text
PID 23581 libuml.so
State:      t (tracing stop)
TracerPid:  30507
wchan:      0
```

`30507` est `libproot.so` (`--kill-on-exit --link2symlink -0 -r …`), le traceur de
la session. Le noyau UML n'atteint jamais son point d'entrée.

| Variante | Résultat |
|---|---|
| `seccomp=on`, `ncpus=4` | `filter did not trap` puis `SECCOMP userspace requested but not functional!` |
| défaut (ptrace), `ncpus=4` | `SMP is not supported with ptrace userspace; running on 1 CPU instead of the 4 requested`, puis blocage |
| `mode=tt` | ignoré, repasse en ptrace avec stub, blocage |
| `adb devices` | aucun appareil ; pas de chemin alternatif hors proot |

Aucun contournement n'a été tenté (pas de QEMU, pas d'autre noyau).

### 1.4 Analyse statique préparatoire (pas un substitut)

Alignement des segments `LOAD` (`readelf -lW`) : `0x10000` = 64 KiB.

| Binaire | Taille | Alignement LOAD |
|---|---|---|
| `/usr/lib/systemd/systemd` | 200 904 | `0x10000` |
| `/usr/bin/systemctl` | 406 456 | `0x10000` |
| `/usr/bin/journalctl` | 138 296 | `0x10000` |
| `/usr/bin/pacman` | 198 816 | `0x10000` |
| `/bin/bash` | 1 194 408 | `0x10000` |
| `/usr/lib/libc.so.6` | 1 853 736 | `0x10000` |
| `/usr/lib/ld-linux-aarch64.so.1` | 201 832 | `0x10000` |
| `/usr/bin/ls` | 199 536 | `0x10000` |
| `/usr/bin/mount` | 133 336 | `0x10000` |
| `/usr/bin/getconf` | 67 816 | `0x10000` |

Scan de tout le rootfs : **26 fichiers à alignement `0x1000`**, **tous** des
firmwares sous `/usr/lib/firmware/`, **aucun binaire userspace**. Favorable,
mais seul le chargement réel dans l'invité 16 K fait foi.

### 1.5 Résultat brut par binaire

| Binaire | Exécuté en invité 16 K | Résultat |
|---|---|---|
| systemd | non | **NON TESTÉ** (UML non démarré) |
| pacman | non | **NON TESTÉ** |
| glibc (`ld-linux`, `libc`) | non | **NON TESTÉ** |
| bash | non | **NON TESTÉ** |
| quickshell | non | absent de la base ; **NON TESTÉ** |

## 2. Image Arch vérifiée

L'extraction a eu lieu dans la session PRoot (seule disponible). Les métadonnées
finales sont vérifiées sur l'image ext4 par `debugfs`, qui lit le fichier
directement sans passer par le fake-root de PRoot.

### 2.1 Échantillons documentés

| Chemin | Attendu | Constaté dans l'image |
|---|---|---|
| `/usr/bin/passwd` | setuid root | `Mode 04755`, `User 0`, `Group 0` |
| `/usr/bin/mount` | setuid root | `Mode 04755`, `User 0`, `Group 0` |
| `/usr/lib/systemd/systemd` | root, 0755 | `Mode 0755`, `User 0`, `Group 0` |
| `/bin/bash` | root, 0755 | `Mode 0755`, `User 0`, `Group 0` |
| `/usr/bin/write` | setgid tty | `Mode 02755`, `Group 5` |
| `/usr/lib/dbus-daemon-launch-helper` | setuid/setgid | `Mode 04110`, `Group 81` |
| `/var/log/journal` | setgid systemd-journal | `Mode 02755`, `Group 981` |
| `/home/alarm` | 1000:1000 | `User 1000`, `Group 1000` |
| `/srv/ftp` | root:ftp | `User 0`, `Group 11` |
| `/usr/bin/newuidmap` | cap_setuid | `security.capability (20) = 01 00 00 02 80 …` |
| `/usr/bin/newgidmap` | cap_setgid | `security.capability (20) = 01 00 00 02 40 …` |

### 2.2 Ce qui a dû être réparé

- **16 entrées non-root** du tarball (uid/gid ≠ 0) étaient retombées à `0:0`
  après l'extraction en fake-root : `home/alarm` et ses fichiers (1000),
  `srv/ftp` (gid 11), `usr/bin/write` et `wall` (gid 5),
  `usr/lib/dbus-daemon-launch-helper` (gid 81), `var/games` (gid 50),
  `var/log/{wtmp,lastlog,btmp}` (gid 996), `var/log/journal` (gid 981),
  `var/lib/libuuid` (971), `var/lib/tpm2-tss/system/keystore` (972),
  `var/lib/systemd/network` (977). Ils ont été remis à leurs valeurs du
  tarball avec `debugfs sif`.
- **2 capacités POSIX** (`newuidmap`, `newgidmap`) n'ont pas pu être posées par
  l'extraction : la session n'a pas `CAP_SETFCAP`. Elles ont été écrites avec
  `debugfs ea_set -f` à partir de valeurs binaires de 20 octets, puis relues
  par `debugfs ea_get`.

### 2.3 Limites connues de l'image

- Les fichiers extraits portent les xattrs `security.selinux` hérités du stockage
  Android ; le noyau UML ne charge pas de politique SELinux. À nettoyer pour une
  image de production.
- `perl` est absent de la base Arch, alors que le superviseur S1 est en Perl :
  l'image de qualification S1 doit installer `perl`.
- `sddm` et `NetworkManager` ne sont pas dans la base Arch : rien à masquer ici.
  Pour une image dérivée d'Omamobile, R9 s'applique (sddm masqué ou
  `multi-user.target`, un seul gestionnaire réseau).
- `systemd-oomd` doit être masqué (PSI absent). `FANOTIFY`, `AUDIT`,
  `CFS_BANDWIDTH` et `CGROUP_BPF` n'ont pas d'unité dédiée mais désactivent
  respectivement la veille udev, l'audit, `CPUQuota=` et les fonctions BPF.

## 3. Profil S1 codé

### 3.1 Mécanique

- `UmlBootMode` (`Shell`, `Systemd`) dans `app/src/main/kotlin/dev/omalauncher/linux/UmlBootMode.kt`.
- `umlGuestInitScript(okMarker, bootMode)` : en `Systemd`, monte proc/dev/sys,
  devpts, `/dev/shm` et `/run`, imprime le marqueur, puis
  `exec /usr/lib/systemd/systemd`. Le chemin `Shell` est inchangé.
- `runBackendStages(..., bootMode)` : en `Systemd`, après le marqueur d'init,
  attend le `hello` du superviseur (180 s) au lieu de continuer sur le shell.
- Superviseur sous systemd : `guest/uml/debai-uml-supervisor.service` et
  `guest/uml/supervisor-systemd`, ajoutés au paquet du superviseur. L'unité
  n'est active que si `/etc/debai-uml-systemd` existe ; elle prend le premier
  `ttyS*` qui n'est pas la console et y lance `uml-supervisor.pl`.
- Arrêt : en `Systemd`, `DirectBoot.shutdownSystemd` demande
  `systemctl poweroff --no-block` au superviseur, puis attend la sortie d'UML
  (120 s) et vérifie ext4. Pas de redémarrage automatique : une sortie
  imprévue mène à Recovery.
- Sélection : `bootMode` est stocké dans les préférences, réglable dans
  Settings du flavour S1, défaut `Systemd` pour `s1` et `Shell` sinon.
- Disque : le flavour S1 lit `files/s1/uml` et ne provisionne jamais l'asset
  Debian ; un disque absent donne l'écran d'erreur avec le chemin attendu.

### 3.2 APK

Le flavour `s1` réutilise les sources et le manifeste de `direct` (`kotlin.srcDir`,
`res.srcDir`, `manifest.srcFile`), avec `applicationIdSuffix ".s1"` et
`versionNameSuffix "-s1"`.

### 3.3 Non-régression

- `compileFossDebugKotlin`, `compileDirectDebugKotlin`, `compileS1DebugKotlin` : **PASS**.
- Tests unitaires Direct : **757 tests, 1 échec, 5 ignorés**.
- Tests unitaires S1 : **768 tests, 1 échec, 5 ignorés**.
- L'unique échec est `WebSocketConnectTest.fallsBackQuickly` (réseau) ; il est
  **reproduit à l'identique sur la base `84bcda1d`** dans le même environnement,
  donc antérieur à ces changements.
- Un échec de `CommentPolicyTest` causé par mes commentaires a été corrigé avant
  ces comptes.

## 4. APK de qualification

| Élément | Valeur |
|---|---|
| Fichier local | `app/build/outputs/apk/s1/debug/app-s1-debug.apk` |
| Taille | **64 397 251 octets** |
| SHA-256 | **`abdca57d0b97206796885133f8b431ab2275c0779dc210e061805b8cc85e6595`** |
| package | `dev.debailauncher.s1` |
| version | `versionCode 62`, `versionName 1.22.0-s1` |
| minSdk / targetSdk | 29 / 37 |
| Certificat | `CN=Android Debug` ; SHA-256 `d4468b8fd0cd116619782d4ca1eba1474224df7566ae823297563d150b971395` |
| Activité lançable | `dev.omalauncher.direct.DirectActivity` |
| Catégories | `android.intent.category.LAUNCHER` uniquement ; **0 occurrence de `android.intent.category.HOME`** |
| Libellé | `DebAI S1` |
| Permissions | `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `dev.debailauncher.s1.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` |
| ABI | `arm64-v8a` |
| `libuml.so` dans l'APK | 9 169 320 octets, SHA-256 `63a154068fb11a29bbea075607f76191a0372485bb6b55bb7f7f9faad7f8a0c9` |

L'APK est signé avec la clé de debug Android locale (keystore persistant
`~/.android/debug.keystore`). Ce n'est **pas** un artefact CI : `ci.yml` ne se
déclenche que sur `main` ou PR (`ci.yml:3-7`), ne construit pas le flavour `s1`
(`ci.yml:89`) et n'en publie aucun artefact ; aucune PR n'a été ouverte,
conformément aux gardes. L'artefact est donc un build debug local, entièrement
documenté ci-dessus, à reconstruire en CI si Rom le veut.

La description du service au premier plan dit encore « Runs a user-started
Debian UML terminal » (chaîne du manifeste direct) : cosmétique, sans effet
sur le rôle de l'APK.

**Installation : aucune.** Elle attend l'autorisation distincte de Rom.

## 5. Démarrage systemd (préparé, non exécuté)

```sh
# invité, après init=/bin/sh
mount -t proc proc /proc
mount -t sysfs sysfs /sys
mount -t devtmpfs devtmpfs /dev
mount -t devpts devpts /dev/pts
mount -t tmpfs tmpfs /dev/shm
mount -t tmpfs tmpfs /run
exec /usr/lib/systemd/systemd
```

Le profil S1 fait exactement cette séquence par le noyau et l'init script
(section 3.1). Aucune mesure de boot n'existe : UML n'a pas démarré.

## 6. Mesures

| Mesure | Valeur | Méthode |
|---|---|---|
| Page hôte | **4 096** | `getconf PAGE_SIZE` |
| RAM hôte | 11 203 MiB, 5 324 disponibles | `free -m` |
| CPU hôte | 10 | `nproc` |
| Rootfs Arch extrait | 2,1 GiB | `du -sh` |
| Blocs ext4 utilisés | 549 822 × 4 Kio = 2 148 Mio | `dumpe2fs -h` |
| Taille minimale R7 | 3 328 MiB | `rootfs/build-inside:298-305` |
| Alignement ELF userspace 4 K | 0 | scan complet |
| Taille APK | 64 397 251 octets | `ls -l` |
| SHA-256 APK | `abdca57d…6595` | `sha256sum` |
| Boot UML | **non mesuré** | bloqué avant `Linux version` |
| `systemctl --failed` / journal | **non mesuré** | systemd non démarré |
| RSS invité | **non mesuré** | aucun invité |
| Arrêt propre chronométré | **non mesuré** | aucun invité |
| Redémarrage / persistance | **non mesuré** | aucun invité |

Aucune performance n'est affirmée.

## 7. État des écarts R1–R17

| Écart | État S1-bis |
|---|---|
| R1 init=/bin/sh | **profil systemd codé**, non mesuré ; le chemin Shell reste le défaut |
| R2 exigences systemd couvertes | inchangé |
| R3 PSI/FANOTIFY/AUDIT/CFS/CGROUP_BPF | **inchangé**, confirmé par la config K3 |
| R4 SYSFS_DEPRECATED | inchangé (fausse alerte) |
| R5 page 16 K / userspace 4 K | **non soldé** : non exécuté ; statique favorable |
| R6 plafond RAM 4 GiB | **ouvert** |
| R7 taille d'image | **méthode appliquée** : 3 328 MiB minimum pour la base |
| R8 temps de démarrage | **ouvert**, non mesuré |
| R9 sddm / deux gestionnaires réseau | sans objet dans la base ; à traiter sur image Omamobile |
| R10–R15 cage+X | **S2**, inchangés ; Termux:X11 abandonné |
| R16 résidence / drain / watchdog | **S3**, inchangé |
| R17 disque/RAM dimensionnés | **S3**, inchangé |

## 8. Décision demandée

1. Autoriser l'installation de l'APK `dev.debailauncher.s1` sur le S24+ (autorisation
   distincte), pour exécuter R5 par binaire et le boot systemd chronométré.
2. Ou demander d'abord une cible CI `s1` : `ci.yml` devrait alors construire
   `assembleS1Debug` et publier l'artefact, ce qui est un changement de workflow à
   valider.

Aucune décision 4 K/16 K n'est demandée : aucun binaire n'a échoué, et l'analyse
statique ne montre aucun binaire userspace aligné 4 K. Le seul blocage est
l'exécution d'UML hors de la session PRoot tracée.
