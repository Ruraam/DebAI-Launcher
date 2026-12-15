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
| `961065b0` | `ROOTFS_SHA256` épinglé sur l'artefact CI validé (`ecf853…`) |
| `8074774b` | Publication : `GH_REPO` pour `gh` sans checkout |
| `3398f9e0` | Workflow `Build validation APK` (APK avec proot construit en CI) |
| `7657a6c1` / `af2dc120` / `cfe564d5` | Correctifs CI en couches : commentaires du script, garde-fou step Debian, permission receiver du nouvel `applicationId` — CI complète verte sur `cfe564d5` |
| `4683e33e` | Debup téléchargé via le bind guest `/tmp` (`hostFile`) + `DebupInstallTest` |
| `286b28a2` | Libellés Debian 13/APT/Debup en 18 locales, tailles réelles, clés mortes supprimées |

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
- `scripts/build-debian-rootfs.sh` : commentaires explicatifs déplacés
  dans `docs/DEBIAN-ROOTFS.md` (politique commentaires, baseline inchangée).
- `app/test/.../SharedValuesTest.kt` : garde-fou adapté au step
  `deb-packages-1` et au hash de la liste Debian.
- `app/test/.../linux/DebupInstallTest.kt` (nouveau) : le `.deb` atterrit
  où le guest voit `/tmp`, SHA vérifié avant `apt`, reprise par journal.
- `app/play-permissions.txt` : permission receiver au nouvel `applicationId`.
- `res/values*/strings_*.xml` : 16 chaînes Debian/APT/Debup en 18 locales ;
  `linux_step_keyring`/`linux_step_no_kernel` (sans référence) supprimées.
- `.github/workflows/publish-rootfs.yml` : `GH_REPO` pour la release.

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
| T-01 premier boot PRoot Debian sur appareil | **PARTIAL** | S24+ réel (2026-12-15, rapport utilisateur) : launcher OK, rootfs téléchargé/extrait, étape packages APT OK ; bootstrap bloqué puis corrigé à `deb-debup-1` (§8). Fenêtre `foot` et bridges : à confirmer (commandes §7) |
| T-02 download+SHA+extract, tarball altéré refusé | **PARTIAL** | SHA-256 re-vérifié sur le S24+ après re-téléchargement de l'asset (§4) ; chemin Android nominal prouvé sur appareil (download+extract réels, T-01) ; refus d'un tarball altéré toujours à provoquer (§7 étape 5) |
| T-03 extraction hostile | **PARTIAL** | Garde canonique+`..` dans `extract()` ; test unitaire à ajouter (Phase 2+) et tarball hostile à essayer sur appareil |
| T-04 `apt-get update/install` sous PRoot | **TESTED** | `apt-get update` + installation des paquets sous PRoot sur S24+ réel (étape `deb-packages-1`, puis Firefox ESR via Debup/APT), rapport utilisateur 2026-12-15. En chroot CI aussi. (PRoot imbriqué depuis le guest Omalauncher échoue au loader, exit 182 : pas un proxy fidèle, déjà noté.) |
| T-05 reprise dpkg après kill | **PLANNED** | Mécanisme : verrous supprimés au `prepare()`, étapes idempotentes ; le kill-mid-install reste à provoquer sur appareil |
| T-06 `dbp help/stats/search` | **PARTIAL** | CI chroot : install v4.2.1 vérifiée + `dbp help/stats/search terminal`. Sur S24+ : Firefox ESR **installé via Debup** (le chemin `dbp install` est prouvé sur appareil) ; `help/stats/search` à confirmer à l'écran |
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

APK produits par la CI (`Build validation APK`) : run 49450554457
(SHA `9d8d3da3…`, 56 665 775 octets, libs proot/sherpa/terminal vérifiées
dans l'APK), puis run 49453380630 (SHA `0a7ae987…` : correctif Debup +
libellés). Déposés dans `Download` du S24+ et installés par
l'utilisateur — le second en mise à jour (rootfs conservé) ; le premier
a atteint l'étape `deb-packages-1` avant l'échec Debup (§8).

```sh
# installer le NDK épinglé (30.0.16248370) via cmdline-tools/sdkmanager, puis :
./scripts/fetch-proot.sh        # bsdtar + python3 requis
./scripts/fetch-sherpa.sh       # JDK 17
./gradlew :app:assembleFossDebug
```

`scripts/fetch-ghostty-vt.sh` est optionnel (sans lui, pas de terminal
intégré, repli `foot`). Aucun APK n'est joint à ce rapport.

## 7. Validation sur Samsung Galaxy S24+ (SM-S926B)

Prérequis : APK CI (§6) installé sur le S24+ — fait le 2026-12-15
(runs 49450554457 puis 49453380630 en mise à jour).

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

- **Résolu sur appareil (2026-12-15)** : l'installation Debup échouait
  (`apt-get install /tmp/...`, exit 100) — le `.deb` était écrit dans
  `<rootfs>/tmp/` côté hôte, invisible car le guest `/tmp` est bindé sur
  le tmp de l'app (`Proot.fixedBinds`). Corrigé via `hostFile`
  (`4683e33e`, + `DebupInstallTest`) ; paquet, SHA-256 épinglé,
  architecture `all`, dépendances et `postinst` vérifiés sains, aucun
  contrôle contourné. La reprise par Réessayer suit le journal
  (steps `deb-*` marqués après succès : le rootfs n'est ni
  retéléchargé ni réextrait — Firefox ESR a ensuite été installé via
  Debup sur l'appareil).
- **Résolu en CI** : trois couches jamais atteintes avant (runs
  annulés/en file) — politique commentaires du script rootfs
  (`7657a6c1`), garde-fou `SharedValuesTest` resté sur l'ancien step
  Arch (`af2dc120`), permission receiver de l'ancien `applicationId`
  dans `play-permissions.txt` (`cfe564d5`). CI complète verte sur
  `cfe564d5` (tests JVM dont `DebupInstallTest`, sanitizers C,
  assemble+lint foss/play).
- **Libellés** : les références Arch Linux/pacman des écrans
  d'installation et des réglages sont corrigées en Debian 13/APT/Debup
  dans les 18 locales (`286b28a2`), tailles comprises (~400 MB / 2 GB).
  L'écran Paquets reste fonctionnellement l'ancien écran pacman
  jusqu'à la Phase 2 (son texte d'introduction dit désormais Debian).
- **En investigation** : Firefox ESR (installé via Debup) démarre
  graphiquement mais ses processus de contenu crashent (y compris en
  rendu logiciel et sandbox contenu désactivée en essai) et
  l'interface est agrandie/tronquée à droite ; `gtk3-demo` présente le
  même défaut d'échelle → piste compositeur générique
  (`configure`/`buffer_scale`/`fitScale`/`wlbridge`), sondes
  `weston-info`, `MOZ_LOG=WidgetWayland` et rapports de crash en
  attente. Aucun mécanisme de sécurité Firefox désactivé durablement ;
  aucune modification du compositeur sans tests de non-régression.
- **Assumé Phase 1** : écran Paquets/`Pacman` non fonctionnel sous
  Debian (Phase 2).

## 9. Chantier Xclipse (indépendant)

Documenté dans `docs/XCLIPSE-DEBIAN-PORT.md` et ajouté à la roadmap
(addendum Phase 1) : reconstruction RADV/Zink contre glibc ≤ 2.41
(le bundle Arch exige GLIBC_2.43), patches conservés, modes
OFF/DIRECT/GLVND, validation S24+ puis Mode Desktop. **Aucun impact sur
la Phase 1 livrée ici.**

## 10. Session du 15 décembre 2026 (suite) — Phase 2 paquets/thèmes

Développement repris depuis le S24+ (SM-S926B), dans le guest Debian
même (`/etc/os-release` : Debian 13.8, `dpkg --audit` propre, 724
paquets). Dépôt `Ruraam/DebAI-Launcher`, chaque correction atomique
poussée sur GitHub avant génération du nouvel APK ; rootfs et données
DebAI préservés (aucune réinstallation, `applicationId` inchangé).

| Commit | Contenu |
|---|---|
| `4911f0c7` + `e3a8320a` | Foot Debian 1.21 : `[colors-dark]`/`[colors-light]` → `[colors]`, `blur=` retiré, `cursor=<bg> <fg>` déplacé en `[cursor] color=<fg> <bg>` (`footIniDebian`), override tuile `colors.alpha=0` ; fastfetch : logo builtin Debian, âge OS depuis `/var/log/dpkg.log` |
| `b859bf8e` | Écran Paquets et mises à jour passent à APT (`Apt.kt` remplace `Pacman.kt`/`Aur.kt`/`Mirrors.kt`) : installés explicites via `apt-mark showmanual` + statut dpkg, recherche `apt-cache` classée (exact/prefixe d'abord), installation/purge apt-get, `SystemUpdates` apt-get update + `apt list --upgradable` / dist-upgrade, `DependencyCheck` dpkg-query, guide invité Debian/apt |
| `b266c4e4` | Widget Fetch : compteurs `dpkg -l | grep -c '^ii'` et `apt-mark showmanual` (fini le zéro pacman), spirale Debian à la place du A Arch, textes « debian 13 / apt / debup » en 18 langues, version 1.14 |
| `78f47a2d` | OWL 33 : `requires { apt: [...] }` (`SINCE`, versions.md, docs) ; `requires { pacman: [...] }` conservé en legacy et installe les mêmes paquets Debian ; prompts agents et exemples passés à apt (noms Debian : procps, ncdu…) |
| `cc9ae5a9` | Canal de mise à jour foss isolé : releases `Ruraam/DebAI-Launcher` uniquement ; workflow release renommé `debai-launcher-<version>.apk`, attestation `-R Ruraam/DebAI-Launcher` |
| `1f9bc447` | Debup épinglé 4.2.2 (SHA-256 du `.deb` publié), step `deb-debup-2` pour les installs existantes |

Debup amont (`Ruraam/debup` `1fda10c`, release `v4.2.2` publiée) :

- **ANSI `dbp stats`** : les variables couleur en `'\\033[…]'` simples
  n'étaient interprétées que par `echo -e`, pas par les arguments
  `%s` de `printf` → séquences littérales. Corrigé en `$'\\033[…]'`.
- **Quota GitHub** : `curl -sI` (HEAD) sur `/rate_limit` répond 404
  sans en-têtes `x-ratelimit-*` → « Unavailable (offline) » à tort.
  Corrigé en GET avec dump d'en-têtes (vérifié : 200 + en-têtes).
- **Recherche** : les 5 premiers résultats `apt-cache search`
  (ordre alphabétique) étaient tronqués avant classement. Classement
  exact > préfixe > contenant > description (`rank_apt_results` dans
  `search.sh`, testé par `tests/test_search.sh`) : `dbp search firefox`
  donne `firefox-esr` en [1].

Validations matérielles (guest Debian du S24+, 2026-12-15) :

- `foot --check-config` : échec initial reproductible (`invalid section
  name: colors-dark`, override idem, puis `blur` et `cursor` refusés
  par foot 1.21) ; après conversion : **exit 0**, avec et sans
  `-o colors.alpha=0`.
- fastfetch avec le logo builtin `debian` : spirale rendue ; la ligne
  OS Age lit `/var/log/dpkg.log` (première ligne datée, parsée).
- Widget Fetch compilé par `owl-check` avec données réelles :
  aperçu « 724 (apt) », spirale Debian en tuile et en plein écran.
- Debup 4.2.2 installé dans le guest depuis le `.deb` publié
  (SHA-256 vérifié) : `dbp stats` affiche le compteur sans échappements
  littéraux et le quota réel (`25/60 (reset in 6 min)` au moment du
  test) ; `dbp search firefox` place `firefox-esr` en [1].
- Thèmes GTK : fichiers semés vérifiés dans le guest
  (`gtk-theme-name=Adwaita-dark`, accent `#7aa2f7`, thème présent sous
  `/usr/share/themes`). Qt : aucun platform-theme forcé (parité amont,
  `QT_QPA_PLATFORM=wayland` inchangé) ; Kate démarre avec son style
  par défaut — à confirmer visuellement après le nouvel APK.
- T-06 passe à **TESTED** pour `dbp help/stats/search` sur appareil.
  T-07 (fenêtre foot à l'écran) reste à confirmer visuellement après
  installation du nouvel APK ; la config est validée hors écran.

### Firefox ESR : cause identifiée, correction reportée à une étape dédiée

Diagnostic matériel complet, aucune désactivation du sandbox livrée
(décision utilisateur : traiter Firefox dans une prochaine étape) :

- Les 25 minidumps du profil existant portent tous
  `MozCrashReason: unable to find a usable font (serif)` et
  `ContentSandboxEnabled=1`, avec `GFX1: no fonts - init: 1 fonts: 23
  loader: 0`. Hors sandbox, fontconfig voit bien DejaVu Serif
  (`fc-match serif` OK).
- Reproduction profil neuf : sandbox activée → boucle de SIGSEGV des
  processus de contenu (9 minidumps en ~20 s, même raison) ; avec
  `MOZ_DISABLE_CONTENT_SANDBOX=1` en diagnostic → 0 minidump. Les
  niveaux `security.sandbox.content.level` 1 à 5 crashent à
  l'identique (9 minidumps chacun).
- Indices proot/namespaces : sous proot, `unshare --pid --fork` ne
  donne pas pid 1 à l'enfant et `/proc/self/ns` n'expose ni
  `pid` ni `user` ; le process est sous filtre seccomp Android
  (`Seccomp: 2`, `NoNewPrivs: 1`, `CapEff: 0`). Le broker/namespaces
  du sandbox contenu masque les polices au processus contenu.
- Échelle Wayland : le log `WidgetWayland` montre une sortie
  1440×3120 à l'échelle 3 et une surface configurée 480×997 avec
  buffer 1440×2991 — cohérent. Le cadrage à l'écran reste à
  re-vérifier une fois les onglets vivants (le crash peut déformer
  la perception) ; aucune modification du compositeur sans cette
  preuve ni tests de non-régression Geany/Kate.

### Reste à faire pour clore la session

- CI verte sur `main`, puis workflow `Build validation APK` :
  APK debug foss avec proot, téléchargé dans `Download`, SHA-256,
  installé en mise à jour par l'utilisateur (rootfs conservé),
  re-validation visuelle foot/fetch/Paquets sur l'appareil.

## 11. Signature des APK debug : diagnostic et clé persistante

L'APK `debai-launcher-foss-debug-a9d0d485.apk` (CI verte `a9d0d485`)
refuse de s'installer par-dessus l'app actuelle (« Application non
installée »). Diagnostic sur le S24+, aucun APK altéré (SHA-256 des
copies conformes aux logs CI) :

| Origine | Certificat SHA-256 (v2) |
|---|---|
| Run CI 49450554457 (1er APK) | `1c8540d2…` |
| Run CI 49453380630 (APK installé) | `72cfc655…` |
| Run CI 49466139096 (`a9d0d485`) | `2d591b37…` |
| Secret `DEBUG_KEYSTORE_B64` (prouvé par apksigner en CI) | `1e6263c7…` |

- `applicationId` (`dev.debailauncher`), `versionCode` (56) et
  `versionName` (1.20.0) sont identiques des deux côtés : ce n'est ni
  un downgrade ni un changement d'identité.
- Chaque run GitHub/hosted génère un `~/.android/debug.keystore`
  éphémère (VM jetable) : trois runs, trois certificats →
  `INSTALL_FAILED_UPDATE_INCOMPATIBLE` à chaque mise à jour. La clé
  privée de l'APK installé (`72cfc655…`) est perdue avec son runner ;
  elle est introuvable et non extractible de l'APK (seul le
  certificat public y figure). ADB depuis le guest ne voit aucun
  appareil (`adb devices` vide, pas de mDNS) : pas de code d'erreur
  logcat récupérable sans débogage sans fil apparié.
- Correction (`30cdec03`, côté utilisateur en parallèle) : les
  workflows restaurent le keystore persistant depuis le secret
  `DEBUG_KEYSTORE_B64` et vérifient le certificat épinglé
  (`vars.DEBUG_CERT_SHA256`), l'`applicationId` et le `versionCode`
  après assemblage. La variable pointait initialement sur la mauvaise
  empreinte (`3a5ebf4c…`) alors que le secret signe en `1e6263c7…`
  (prouvé par le run 49525111877 en échec) ; corrigée le 15/12.
- **Ce que la clé persistante ne change pas** : elle diffère toujours
  de `72cfc655…`. L'installation par-dessus l'app actuelle restera
  refusée. La transition se fait donc en une fois, sans perdre de
  données : sauvegarde complète du guest déjà réalisée et vérifiée
  (`Download/debai-backup-20261215/rootfs.tar.zst`, SHA-256
  `28ebff83…`, `zstd -t` OK, contient rootfs + binds
  widgets/thèmes/style + config gh/ssh/mise), désinstallation de
  l'ancienne app, installation du nouvel APK (signé `1e6263c7…`),
  setup Linux frais, restauration par
  `Download/debai-backup-20261215/restore-rootfs.sh` dans le nouveau
  terminal, redémarrage de l'app. À partir de là, toutes les
  futures mises à jour (CI ou locales) s'installent sur place.
- **Build local sur le téléphone** (préparé le 15/12) : JDK 25+17
  (mise), SDK 37.1/build-tools 37.0.0 dans `/root/android-sdk`,
  aapt2 x86_64 sous qemu-user-static (multiarch amd64), zipalign
  arm64 Debian, sherpa-onnx 2.0.3 officiel en `app/libs`, jniLibs
  précompilées extraites de l'APK de secours (aucun diff C/patches
  depuis `286b28a2`), build natif désactivé localement (à revert).
  `:app:processFossDebugResources` passe sur l'appareil.
  `Download/debai-signing/build-local.sh` assemble et vérifie
  l'empreinte ; il attend le fichier `debug.keystore` correspondant
  au secret, à déposer dans `Download/debai-signing/`.
- Correctif du même jour (`fdec4de3`) : restaurer le keystore dans
  `~/.android/` ne suffit pas, AGP 9 ignore ce fichier resté à
  l'emplacement par défaut et génère un certificat éphémère à chaque
  run (`1e6263c7…` puis `9fd0e0d0…` sur deux runs, même secret). La
  variable avait été « corrigée » sur le premier de ces certificats
  éphémères, à tort : l'empreinte du fichier restauré, imprimée par
  le step de restauration, est bien `3a5ebf4c…` — la valeur
  d'origine. Une `signingConfig` explicite (`stableDebug`, fichier
  explicite ou `DEBAI_DEBUG_KEYSTORE`) force l'usage du fichier ;
  le run de validation 49533378162 signe alors en `3a5ebf4c…` et
  passe la vérification. APK artifact déposé en
  `Download/debai-launcher-foss-debug-fdec4de3.apk`
  (SHA-256 `11307a07…`).
- Migration unique préparée le 15/12 avant désinstallation :
  sauvegarde complète du guest déjà vérifiée deux fois
  (`Download/debai-backup-20261215/rootfs.tar.zst`, SHA-256
  `28ebff83…`, 63 307 entrées, contenu audité : Debian, dpkg 732,
  mise/node/OpenCode, gh, widgets/thèmes/style, clone du dépôt) et
  script de restauration audité (`restore-rootfs.sh`, exclusion du
  bind fichier CJK). Le document de reprise complet vit à côté de
  la sauvegarde (`REPRISE.md`, indépendant de l'app) : procédure,
  branches d'échec, vérifications post-restauration, hygiène des
  secrets. La désinstallation et l'installation du nouvel APK sont
  manuelles côté utilisateur ; après restauration, reprise des
  vérifications (Debian, Debup, Omnish, OpenCode, GitHub, Geany/Kate)
  puis du chantier Firefox (§10).
