# Omamobile-UML S1 — Arch Linux ARM + systemd dans UML

**Date** : 2026-12-23.
**Branche S1** : `feat/omamobile-uml-s1`, créée depuis le runtime UML qualifié
`feat/debai-direct` **`84bcda1dca5b995bc59f2acf058390f4f96d8fe4`** (nommé et épinglé au départ).
**Branche G2 non touchée** : `feat/debai-direct-spike` reste
`6d5635e6400e367b3ed54200daeaf34c224716d6`.
**Sources S0** : `omamobile/omamobile` `f3aeb4b79a40a16c2b2f149f56b83c21af7ddb7c`,
`zweck/omdroid` `d5b981b66a53777021030815c1eddec8843e556b`, noyau UML
`zalexdev/linux-um-arm64` `32e5e10b81d8882bdaf77b71e4106a941840c750`.

**Environnement d'exécution** : Galaxy S24+, Android
`6.1.157-android14-11` aarch64, session Debian/Omarchy sous
`libproot.so` (PID traceur `30507`, `--kill-on-exit --link2symlink -0`).

## Verdict

**NO-GO S2.** R5 n'a pas pu être exécuté : UML ne parvient pas à démarrer
dans cette session, parce que le processus `libuml.so` est lui-même tracé
par `libproot.so` et reste en état `t (tracing stop)`. Aucun binaire
critique n'a été déclaré en échec, aucune décision 4 K/16 K n'est
demandée : le blocage est celui du harnais, pas du noyau.

L'image Arch ARM minimale a été construite, mesurée et documentée
(section 2). L'analyse statique préparatoire des ELF est favorable
(section 1.4), mais elle ne remplace pas l'exécution.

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
| SHA-256 de la liste paquet/version | `0decff830fcecf3425c3b51c0cab90425d0328a08345e54c5800b9d50f7cbc96` |
| Versions clés | systemd 261.2-1, pacman 7.1.0.r9.g54d9411-2, glibc 2.43+r22+g8362e8ce10b2-2, bash 5.3.15-1 |
| Image ext4 | 8 GiB apparente, blocs de 4096, 549 822 blocs utilisés (2 148 Mio), 1 547 330 libres |
| Méthode R7 | `used = 2 105 MiB` → `2 105×12/10 + 768 = 3 328 MiB` minimum |

Le tarball « latest » n'est pas immuable : cette reproduction est épinglée
par la date et le SHA-256 ci-dessus. `quickshell` n'est pas dans la base
Arch (absent de `/usr/bin`), donc non testable sans installation
supplémentaire.

### 1.2 Artefact UML utilisé

- `libuml.so` : SHA-256 `1f9743fc909c17a2a16a4c54641e5cd26754702d7c6defa0cf43764a053765a0`.
- `libumlstub.so` : SHA-256 `27273efe3344f5ea48e30fc0bd9c564f8ba56ad7e9e4662868c95ee1609b0f55`.

La config K3 de référence confirme les constats S0 : `CONFIG_PAGE_SIZE_16KB=y`,
`CONFIG_SMP=y`, `CONFIG_NR_CPUS=4`, `CONFIG_SECCOMP=y`, et
`# CONFIG_PSI`, `# CONFIG_FANOTIFY`, `# CONFIG_AUDIT`,
`# CONFIG_CFS_BANDWIDTH`, `# CONFIG_BPF_SYSCALL` non activés.

### 1.3 Blocage constaté

Commande de démarrage :

```sh
TMPDIR=$PWD/tmp ./native/libuml.so mem=1024M \
  stub_exe=$PWD/native/libumlstub.so ubd0=$PWD/arch.img \
  root=/dev/ubda rw init=/bin/sh con=null con0=fd:0,fd:1 hostfs=$PWD/hostfs
```

Dernières lignes du journal, avant tout message `Linux version` :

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

`30507` est `libproot.so`, le traceur de toute la session. Le noyau UML
n'atteint donc jamais son point d'entrée.

Variantes essayées :

| Variante | Résultat |
|---|---|
| `seccomp=on`, `ncpus=4` | `Checking that seccomp filters can be installed...filter did not trap` puis `SECCOMP userspace requested but not functional!` |
| défaut (ptrace), `ncpus=4` | `SMP is not supported with ptrace userspace; running on 1 CPU instead of the 4 requested`, puis même blocage |
| `mode=tt` | ignoré, repasse en `ptrace` avec stub, même blocage |
| `adb` | `adb devices` : aucun appareil ; pas de chemin alternatif hors proot |

Ce n'est pas un échec du noyau : c'est l'impossibilité de l'exécuter sous
un traceur `ptrace` déjà en place. Aucun contournement n'a été tenté
(pas de QEMU, pas d'autre noyau), conformément à la consigne « aucun
contournement ».

### 1.4 Analyse statique préparatoire (pas un substitut)

Alignement des segments `LOAD` (`readelf -lW`) : `0x10000` = 64 KiB,
compatible avec une page de 16 KiB.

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
firmwares sous `/usr/lib/firmware/` (par exemple
`ath11k/WCN6855/hw2.0/amss.bin`), **aucun binaire userspace**. C'est
favorable, mais seul le chargement réel dans l'invité 16 K fait foi.

### 1.5 Résultat brut par binaire

| Binaire | Exécuté en invité 16 K | Résultat |
|---|---|---|
| systemd | non | **NON TESTÉ** (UML non démarré) |
| pacman | non | **NON TESTÉ** |
| glibc (`ld-linux`, `libc`) | non | **NON TESTÉ** |
| bash | non | **NON TESTÉ** |
| quickshell | non | absent de la base Arch ; **NON TESTÉ** |

Aucun de ces binaires n'est déclaré compatible ou incompatible : il n'y a
pas de mesure.

## 2. Image Arch minimale reproductible

Recette exacte :

```sh
curl -L -o ArchLinuxARM-aarch64-latest.tar.gz \
  https://fl.us.mirror.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz
md5sum -c ArchLinuxARM-aarch64-latest.tar.gz.md5
mkdir -p arch-root
tar -xzf ArchLinuxARM-aarch64-latest.tar.gz -C arch-root --numeric-owner
truncate -s 8G arch.img
mkfs.ext4 -q -L archs1 -m 1 -d arch-root arch.img
```

L'image de 8 GiB laisse la place aux paquets S1 ; la taille minimale selon
R7 est 3 328 MiB. Elle est distincte du disque Debian du launcher et de
l'image DebAI Direct.

Paquets et unités :

- La base Arch ARM ne contient ni `sddm` ni `NetworkManager` : rien à
  masquer dans cette image. Pour une image dérivée d'Omamobile, R9
  s'applique : masquer `sddm.service` (ou viser `multi-user.target`) et ne
  garder qu'un gestionnaire réseau.
- Écarts noyau S0 : `systemd-oomd` (PSI) doit être masqué s'il est activé
  par preset ; FANOTIFY, AUDIT, CFS_BANDWIDTH et CGROUP_BPF n'ont pas
  d'unité dédiée mais désactivent respectivement la veille udev, l'audit,
  `CPUQuota=` et les fonctions BPF de cgroup.

## 3. Démarrage systemd

Séquence préparée, non exécutée :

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

Point de conception : `exec systemd` remplace le shell sur lequel le
`UmlBackend` du launcher exécute ses commandes et son arrêt. Un profil S1
systemd ne peut donc pas se contenter de cette ligne : il lui faut un canal
de contrôle séparé (second console `con1`, ou socket superviseur). Aucun
code n'a été modifié ni fusionné pour cela.

RAM : plafond réel 4 GiB (R6). Ce rapport n'a pas de RSS invité : aucun
invité n'a démarré.

## 4. Mesures

| Mesure | Valeur | Méthode |
|---|---|---|
| Taille de page hôte | **4 096** | `getconf PAGE_SIZE` |
| RAM hôte | 11 203 MiB au total, 5 324 disponibles | `free -m` |
| CPU hôte | 10 | `nproc` |
| Rootfs Arch extrait | 2,1 GiB | `du -sh arch-root` |
| Blocs ext4 utilisés | 549 822 × 4 Kio = 2 148 Mio | `dumpe2fs -h arch.img` |
| Taille minimale R7 | 3 328 MiB | formule `rootfs/build-inside:298-305` |
| Alignement ELF userspace 4 K | 0 | scan complet |
| Boot UML | **non mesuré** | bloqué avant `Linux version` |
| `systemctl --failed` / journal | **non mesuré** | systemd non démarré |
| RSS invité | **non mesuré** | aucun invité |
| Arrêt propre chronométré | **non mesuré** | aucun invité |
| Redémarrage / persistance | **non mesuré** | aucun invité |

Aucune performance n'est affirmée.

## 5. État des écarts R1–R17

| Écart | État S1 |
|---|---|
| R1 init=/bin/sh | **ouvert** ; aucun profil systemd implémenté |
| R2 exigences systemd couvertes | inchangé |
| R3 PSI/FANOTIFY/AUDIT/CFS/CGROUP_BPF | **inchangé**, confirmé par la config K3 |
| R4 SYSFS_DEPRECATED | inchangé (fausse alerte) |
| R5 page 16 K / userspace 4 K | **non soldé** : non exécuté ; statique favorable |
| R6 plafond RAM 4 GiB | **ouvert** |
| R7 taille d'image | **méthode appliquée** : 3 328 MiB minimum pour la base |
| R8 temps de démarrage | **ouvert**, non mesuré |
| R9 sddm / deux gestionnaires réseau | sans objet dans la base ; à traiter sur image Omamobile |
| R10–R15 cage+X | **S2**, inchangés ; Termux:X11 abandonné par décision de Rom |
| R16 résidence / drain / watchdog | **S3**, inchangé |
| R17 disque/RAM dimensionnés | **S3**, inchangé |

## 6. Verdict et décision demandée

**NO-GO S2** : R5, premier critère d'arrêt, n'a pas de résultat d'exécution.

Pour débloquer S1, il faut pouvoir lancer UML hors de la session PRoot tracée.
Deux voies réelles, sans contournement :

1. faire exécuter le harnais par le runtime UML de l'application launcher
   elle-même (chemin de production, hors proot) ;
2. le faire exécuter dans un terminal de la téléphone qui n'est pas sous
   proot.

Une fois UML lançable, les commandes des sections 1.3 et 3 suffisent à
produire les résultats par binaire et le journal systemd. Aucune décision
4 K/16 K n'est demandée à ce stade : aucun binaire n'a échoué, et l'analyse
statique ne montre aucun binaire userspace aligné 4 K.
