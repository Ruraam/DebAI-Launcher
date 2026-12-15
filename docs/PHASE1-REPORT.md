# Rapport Phase 1 — RootFS Debian ARM64 et premier démarrage

> Statuts : **IMPLEMENTED** = code en place et commité · **TESTED** =
> réellement exécuté (environnement précisé) · **PARTIAL** = fait en CI/chroot,
> pas encore sur appareil · **BLOCKED** = ne peut pas être fait ici.
> Aucun résultat ci-dessous ne doit être lu comme une validation sur
> appareil Android : ** aucun appareil n'était disponible pendant cette
> session** (`adb devices` vide).

## 1. Commits

Base upstream préservée : `f63c53227095b58a3174246a8a152aa3c92a61ed`
(historique complet restauré par `git fetch --unshallow`, 965 commits ;
`source-omalauncher` = `Ruraam/omalauncher`, jamais poussé).

| Commit | Contenu |
|---|---|
| `93ca8d8e` | Docs Phase 0 importées sous `docs/phase0/` (historique préservé, + addendum Xclipse) |
| `d7b60b1b` | `scripts/build-debian-rootfs.sh` + workflows build/publish rootfs |
| `f268be7e` | Bootstrap Debian, `applicationId dev.debailauncher`, dossier `files/debian`, SHA-256 avant extraction, string d'erreur en 18 locales |
| `ac7f18b4` | Docs Mode Desktop + chantier Xclipse (indépendant, hors Phase 1) |

Dépôt : `Ruraam/DebAI-Launcher` (public, requis pour que l'app télécharge
le rootfs sans authentification). SHA-256 final épinglé dans le commit
suivant la première CI rootfs verte (voir §3/§4).

## 2. Fichiers créés / modifiés

Créés : `scripts/build-debian-rootfs.sh`, `.github/workflows/build-rootfs.yml`,
`.github/workflows/publish-rootfs.yml`, `docs/phase0/*` (9 docs Phase 0),
`docs/DEBIAN-ROOTFS.md`, `docs/DESKTOP-MODE.md`, `docs/XCLIPSE-DEBIAN-PORT.md`,
ce rapport.

Modifiés (Phase 1 fonctionnelle) :

- `app/build.gradle.kts` : `applicationId = "dev.debailauncher"`
  (namespace/package `dev.omalauncher` conservés jusqu'à la Phase 6 —
  les noms JNI en dépendent ; la coexistence est assurée par l'id).
- `linux/Bootstrap.kt` : URL HTTPS versionnée + `ROOTFS_SHA256` épinglé sur
  l'artefact validé par la CI (`ecf853…`, run 49448852024 ; fail-closed tant
  qu'il vaut `REPLACE_WITH_ROOTFS_SHA256`), vérification avant
  extraction (download, cache et tarball externe), extracteur durci
  (`..` rejeté, chemin canonique doit rester sous `files/debian/`),
  étapes `deb-rootfs-1/deb-etc-1/deb-packages-1/deb-debup-1`, journal
  `rootfs-steps-debian.json`, `aptInstall`, `installDebup()` épinglé
  v4.2.1 (`da991341…`), keymap Debian, config APT (`99-debai-pr`).
- `linux/Proot.kt` : dossier guest `debian`, reprise dpkg (verrous)
  au lieu de pacman.
- `linux/Shell.kt` : `aptInstall()` ajouté (`pacmanInstall` conservé
  pour la Phase 2).
- `res/values*/strings_linux.xml` : nouvelle erreur
  `linux_error_rootfs_mismatch` (18 locales, via `add-string.py`) ;
  `linux_arch` → « debian 13 » en/en+fr+de (autres locales : Phase 2).
- `res/xml/{backup_rules,data_extraction_rules}.xml` : exclusion
  `debian/` et `rootfs-steps-debian.json`.
- `app/test/.../comment-baseline.txt` : Bootstrap 25 → 21 (commentaires
  supprimés avec le code Arch, politique amont).
- `scripts/dev.sh` : `PKG=dev.debailauncher`, chemin `files/debian/usr`.

Inchangés volontairement : PRoot/patches, Wayland, GPU (`Gpu*.kt` —
constantes Debian = Phase 4), bridges, terminal, OWL, thèmes,
`Pacman.kt`/écran Paquets (Phase 2 ; sous Debian ils liront une base
pacman absente et resteront vides — à ne pas utiliser avant la Phase 2).

## 3. Rootfs : construction et mesures

Runs CI `Build and validate Debian rootfs` **verts** sur `e88f1391`
(runner `ubuntu-24.04-arm`, natif — pas de QEMU) : push 49448661652 et
dispatch 49448852024 (jobs build 1m29s + validation chroot 32s). Artefact
`debian-rootfs-1.0.0` **re-téléchargé et re-vérifié sur le S24+**
(`sha256sum -c` OK, 2026-12-15) :

- SHA-256 du tarball : `ecf853df42d6bea4bd7ee727b942d56729a76c8e6dcc7a67cf291f897f26ebd9`
- Taille : 237 548 786 octets compressée (/ 638 605 478 décompressée), 315 paquets (`sizes.txt` de l'artefact)
- Temps de construction : `build_seconds: 29` dans `sizes.txt` (job CI build complet : 1m29s)

Build hôte local de la Phase 0 : **BLOCKED** (QEMU trop lente, voir
`docs/phase0/ROOTFS-DESIGN.md §9`) — le script est le même, exercé par la CI.

## 4. Publication du rootfs (contrôlée, en deux temps)

1. Run CI vert → relever le SHA-256 de l'artefact. **Fait** (runs
   49448661652 / 49448852024, SHA `ecf853…` ci-dessus, re-vérifié sur S24+).
2. Commit qui épingle `ROOTFS_SHA256` et l'URL `rootfs-v1.0.0`. **Fait**
   (commit d'épinglage suivant ce rapport, URL déjà en `rootfs-v1.0.0`).
3. Workflow `Publish validated rootfs release` (manuel, `run_id` du run
   vert) → release GitHub `rootfs-v1.0.0` avec exactement les octets
   validés. Aucune release stable n'est publiée automatiquement.
   **Fait** (run 49450362036, après le correctif `GH_REPO` du workflow,
   commit `8074774b` : sans checkout, `gh` ne connaissait pas le dépôt).
   L'asset de la release a été re-téléchargé depuis son URL publique sur
   le S24+ : SHA-256 identique à la valeur épinglée, 237 548 786 octets.

L'étape 2 étant faite, l'app accepte exactement cet artefact
(`sha256Matches` exige les 64 hex épinglées) : tout autre tarball est
refusé, comportement fail-closed inchangé.

## 5. Tests T-01 → T-10 : état réel

| Test | État | Preuve / reste à faire |
|---|---|---|
| T-01 premier boot PRoot Debian sur appareil | **PLANNED** | Aucun appareil ici. Commandes §7 |
| T-02 download+SHA+extract, tarball altéré refusé | **PARTIAL** | Code en place (`sha256Matches` + NoRetry). SHA-256 re-vérifié **sur le S24+** après re-téléchargement de l'asset de la release (§4) ; le chemin Android `Bootstrap.kt` reste à prouver sur appareil (T-01) |
| T-03 extraction hostile | **PARTIAL** | Garde canonique+`..` dans `extract()` ; test unitaire à ajouter (Phase 2+) et tarball hostile à essayer sur appareil |
| T-04 `apt-get update/install` sous PRoot | **PARTIAL** | Prouvé en chroot CI arm64 natif ; sous PRoot = appareil (sandbox `_apt` désactivé par `99-debai-pr`, à confirmer en vrai). PRoot imbriqué depuis le guest Omalauncher (proot Debian 5.4.0) échoue au loader (exit 182) : pas un proxy fidèle, seule la preuve DebAI sur appareil comptera |
| T-05 reprise dpkg après kill | **PLANNED** | Mécanisme : verrous supprimés au `prepare()`, étapes idempotentes ; le kill-mid-install reste à provoquer sur appareil |
| T-06 `dbp help/stats/search` | **PARTIAL** | CI chroot : install v4.2.1 vérifiée + `dbp help/stats/search terminal` ; PRoot/appareil : restant (critère T-06 d'origine) |
| T-07 `foot` en fenêtre Wayland | **PLANNED** | Appareil |
| T-08 bridges (`omalauncher version`, xdg-open, audio, D-Bus) | **PLANNED** | Appareil (code bridges inchangé) |
| T-09 non-régression sans Linux + Arch intact | **PARTIAL** | `applicationId` distinct = sandboxes séparés par construction ; à confirmer sur l'appareil du S24+ qui porte l'installation Omalauncher d'origine |
| T-10 remove() préserve les données launcher | **PLANNED** | Code `remove()` inchangé (sauf dossier) ; appareil |

Tests JVM hérités (CI amont `ci.yml` sur le push + run local si possible) :
voir §6.

## 6. APK debug

État : **BLOCKED en local sur le S24+** — le NDK épinglé
(`30.0.16248370`) n'existe qu'en hôte `linux-x86_64` (le dépôt SDK ne
liste que `linux`/`macosx`/`windows`, vérifié dans `repository2-3.xml`
le 2026-12-15) : `clang`/`adb` x86_64 sont inexécutables sous PRoot
ARM64. Voie retenue : le workflow manuel `Build validation APK`
(`.github/workflows/build-apk.yml`, ajouté en Phase 1) construit
l'APK **avec** proot/sherpa/libghostty-vt en CI et l'uploade en
artefact, à installer sur l'appareil (`dev.debailauncher`, côte à
côte avec l'Omalauncher d'origine). Sur un PC x86_64, les commandes
classiques restent celles ci-dessous.

```sh
# installer le NDK épinglé (30.0.16248370) via cmdline-tools/sdkmanager, puis :
./scripts/fetch-proot.sh        # bsdtar + python3 requis
./scripts/fetch-sherpa.sh       # JDK 17
./gradlew :app:assembleFossDebug
```

`scripts/fetch-ghostty-vt.sh` est optionnel (sans lui, pas de terminal
intégré, repli `foot`). Aucun APK n'est joint à ce rapport.

## 7. Validation sur Samsung Galaxy S24+ (SM-S926B)

Prérequis : NDK installé + APK construit (§6), ou APK fourni par un build CI.

```sh
# 1. Build + install (ne désinstalle jamais l'Omalauncher d'origine :
#    applicationId différent, dev.debailauncher)
./scripts/fetch-proot.sh && ./scripts/fetch-sherpa.sh
./scripts/dev.sh install

# 2. Ouvrir DebAI-Launcher, réglages › Linux, installer Debian
#    (télécharge le rootfs rootfs-v1.0.0 de la Release, taille affichée)

# 3. Vérifier le guest (terminal intégré ou scripts/dev.sh exec)
./scripts/dev.sh exec 'cat /etc/os-release; dpkg --print-architecture; id'
./scripts/dev.sh exec 'apt-get update && apt-get install -y hello && hello'
./scripts/dev.sh exec 'dbp help | head -20'
./scripts/dev.sh exec 'dbp stats'
./scripts/dev.sh exec 'dbp search terminal | head -30'
./scripts/dev.sh exec 'omalauncher version'
./scripts/dev.sh exec 'foot --version; xkbcli compile-keymap --layout us | head -3'

# 4. Persistance : tuer le launcher (swipe Recents / paramètres app), le rouvrir,
#    relancer la commande 3 — le rootfs et /etc/debup/sources.list doivent être là.

# 5. Test négatif SHA-256 (le download doit refuser) :
#    adb push un faux debian-trixie-arm64.tar.gz dans
#    Android/data/dev.debailauncher/files/ puis relancer l'installation Linux
#    → erreur « doesn't match the expected checksum », rien d'installé.

# 6. Non-régression : ouvrir l'Omalauncher d'origine, vérifier que son
#    Linux Arch et ses widgets sont intacts.
```

Critères : T-01 (os-release Debian 13, arch arm64), T-04/T-06 via les
commandes ci-dessus, T-07 en ouvrant Foot depuis le drawer, T-09 en
rouvrant l'autre launcher.

## 8. Régressions et problèmes bloquants

- **Aucune régression constatée** sur les parties inchangées (revue de diff ;
  tests hérités : voir §6/§3 selon résultats CI).
- **BLOCKED** : validation appareil via l'app (voir §7), APK local (NDK
  `linux-x86_64` inexécutable sous PRoot ARM64 — APK à produire en CI).
  Le SHA-256 du rootfs est épinglé depuis le run CI vert (§3/§4).
- **Assumé Phase 1** : écran Paquets/`Pacman` non fonctionnel sous Debian
  (Phase 2), strings `linux_arch` des locales autres que en/fr/de encore
  « arch linux », `openHttp` rootfs refusé tant que `ROOTFS_SHA256` n'est
  pas épinglé (voulu).

## 9. Chantier Xclipse (indépendant)

Documenté dans `docs/XCLIPSE-DEBIAN-PORT.md` et ajouté à la roadmap
(addendum Phase 1) : reconstruction RADV/Zink contre glibc ≤ 2.41
(le bundle Arch exige GLIBC_2.43), patches conservés, modes
OFF/DIRECT/GLVND, validation S24+ puis Mode Desktop. **Aucun impact sur
la Phase 1 livrée ici.**
