# Matrice de tests — par phase et par risque

> Statuses : **TESTED** = exécuté dans cette phase (avec l'environnement
> indiqué) · **PLANNED** = à exécuter à la phase indiquée, sur appareil
> réel, avant de pouvoir dire « validé ». Aucun test PLANNED ne doit être
> présenté comme passé.

## 0. Tests déjà exécutés (Phase 0)

| ID | Test | Environnement | Résultat | Statut |
|---|---|---|---|---|
| T-00a | Clones + commit exacts des deux dépôts | hôte x86_64 | HEAD = commits API | TESTED |
| T-00b | 7 suites Debup amont (`tests/*.sh`) | hôte Debian x86_64, `curl` mocké | 7/7 PASS | TESTED (logique, mocks) |
| T-00c | Index Debian trixie arm64 parsé (noms/versions) | réseau | liste §ROOTFS §6 établie | TESTED |
| T-00d | Build mmdebstrap trixie arm64 | hôte x86_64 + QEMU user | interrompu (timeout, ~184 paquets) | **BLOCKED** (hôte) — à refaire en CI arm64 natif |

## 1. Phase 1 — rootfs Debian bootable

| ID | Test | Critère d'acceptation |
|---|---|---|
| T-01 | Premier boot PRoot Debian sur appareil arm64 réel (2 appareils de générations différentes visés) | Terminal intégré : `cat /etc/os-release` → Debian 13, `dpkg --print-architecture` → arm64, id = uid 0 |
| T-02 | Download+SHA-256+extract (happy path + reprise) | Installation complète sans intervention ; reprise après kill réseau ; **tarball altéré (1 octet) → refus avant extraction, aucun `files/debian/`** (S-01′) |
| T-03 | Extraction hostile | Tarball avec membre `../../evil` et symlink→parent → refus complet (S-03′) |
| T-04 | `apt-get update && apt-get install -y <paquet simple>` (ex. `hello`) sous PRoot | Succès, signature du dépôt vérifiée, aucun sandbox `_apt` laissé actif |
| T-05 | Reprise dpkg | Kill au milieu d'un `apt-get install` volumineux → relance → `dpkg --audit` vide après reprise automatique journalisée, pas de paquet half-configured persistant |
| T-06 | `dbp help` dans le terminal intégré | Debup installé par l'étape `debup-1`, checksum vérifié (log) |
| T-07 | Une app graphique (`foot`) en fenêtre Wayland | Fenêtre = tâche Android, Recents, clavier/IME, fermeture propre |
| T-08 | Bridges au premier boot | `omalauncher version`, `xdg-open https://…` ouvre le navigateur Android, audio Pulse audible, `busctl`/D-Bus session répond |
| T-09 | Non-régression launcher sans Linux | Sans install Debian : home, thèmes, widgets sans commande, apps Android inchangés ; l'installation Arch existante (si présente) n'est **pas** touchée |
| T-10 | `remove()` Debian | `files/debian` supprimé, données launcher (thèmes/widgets/style) intactes, réinstallation possible |

## 2. Phase 2 — gestion de paquets Debian

| ID | Test | Critère |
|---|---|---|
| T-11 | Recherche APT dans l'écran Paquets | Résultats triés comme avant (exact > préfixe > contient), plafond 100, état « installé » correct via dpkg status |
| T-12 | Install/remove APT depuis l'écran Paquets | Paquet témoin (ex. `cowsay`) installé puis retiré ; `.desktop` apparaît/disparaît dans le drawer après `refreshApps` |
| T-13 | Paquet « core » non supprimable | `bash`/`debup`/socle affichés « requis », aucune action remove proposée |
| T-14 | Widget avec `requires { pacman: }` | Traduction ou erreur claire (pas de crash, pas d'install pacman tentée) |
| T-15 | Widget avec `requires { deb: }` | Installation automatique via APT sous verrou, widget actif après coup |
| T-16 | `DependencyCheck` (programmes manquants) | `bin …` détecté comme avant |

## 3. Phase 3 — Debup

| ID | Test | Critère |
|---|---|---|
| T-17 | `dbp install <owner/repo>` d'un projet témoin publiant un `.deb` arm64 avec checksum | Installé nativement, tracké dans `/etc/debup/sources.list`, app lançable |
| T-18 | `dbp install` d'un `.deb` **sans checksum publié** | Avertissement explicite visible (comportement amont), installation seulement après confirmation |
| T-19 | `dbp inspect` avant install | Scripts maintainer affichés ; install refusée si l'utilisateur annule |
| T-20 | `dbp upgrade` (APT + tracké) | Simulations refusant les suppressions ; auto-update de Debup lui-même sans boucle ni casse (D-09) ; fin en code 0 |
| T-21 | `dbp remove` d'un paquet tracké | Purge APT + ligne retirée de `sources.list` |
| T-22 | Hors-ligne pendant le check | `dbp update` en échec explicite, **aucun** « tout est à jour » sur cache (D-05) |
| T-23 | Voie dépôt APT Debup (option) | Si retenue : clé vérifiée par empreinte, `apt-get install debup` depuis `ruraam.github.io` fonctionne sur guest réel (D-08) |
| T-24 | `mises à jour système` de l'app (nouveau check Debian) | Pastille settings cohérente avec `apt list --upgradable` manuel ; `updateAll` ne casse pas le cleanup mise en cas d'échec APT |

## 4. Phase 4 — graphique, GPU, agents

| ID | Test | Critère |
|---|---|---|
| T-25 | Suite d'apps Debian (GTK4, GTK3, Qt6, foot, btop, micro, neovim) | Ouverture, rendu, redimensionnement, popups, clipboard Wayland |
| T-26 | Chromium Debian en root PRoot | Démarre avec les flags retenus (O-13), pas de page blanche |
| T-27 | GPU Mali (PanVK) | Probe OK (`vulkaninfo` PanVK + `eglinfo` zink), app Vulkan témoin en fenêtres correctes |
| T-28 | GPU Adreno 6xx+ (Turnip) | Idem Turnip ; si probe KO : repli software **visible**, aucun écran noir |
| T-29 | Lavapipe seul (GPU off) | `VK_ICD_FILENAMES` Debian résolu au runtime, Vulkan CPU fonctionne |
| T-30 | Agents IA (échantillon : Claude Code, OpenCode, Codex, Hermes) | Install mise OK sous Debian, lancement en terminal, prompt bar fonctionnelle |
| T-31 | `inxi`/`fastfetch`/`btop` sous ProcShim Debian | Pas de crash sur `/proc`/`/sys` masqués ; valeurs plausibles |
| T-32 | ComputerLink sshd Debian | Login SSH depuis un ordinateur lié, config générée, pas de service orphelin après arrêt |

## 5. Phase 5 — Debup Store

| ID | Test | Critère |
|---|---|---|
| T-33 | Recherche unifiée Store | Résultats APT + GitHub `.deb` arm64, provenance affichée, aucun asset d'arch étrangère |
| T-34 | Fiche paquet + inspection | Checksum publié : affiché ; scripts maintainer : inspectés via Debup avant confirmation |
| T-35 | Install/upgrade/remove depuis le Store | Délégués à `dbp`, journal visible, état final cohérent avec `dbp list` et dpkg |
| T-36 | Store hors-ligne | Erreurs explicites, aucun cache présenté comme vérité (D-05) |

## 6. Non-régression permanente (toutes phases)

- `./gradlew :owl:test :app:testFossDebugUnitTest :app:lintFossDebug :app:lintPlayDebug`
  (CI amont) — les tests JVM existants qui nomment pacman doivent être
  migrés, pas supprimés sans remplacement (`PacmanDbTest`→test dpkg status,
  `SystemUpdatesTest`, `MirrorsTest` supprimé avec Mirrors).
- `scripts/dev.sh exec '<cmd>'` sur appareil pour chaque étape guest.
- Build release `foss` + `play` : a minima compilation et tâche
  `checkPlay…Permissions` verte (aucune permission gagnée par le fork).
- `Sanitize C` (`scripts/sanitize-c.sh`) inchangé (aucun C touché prévu).
- Appareils : au minimum un Pixel récent (Mali + Kernel récent) et un
  Adreno 6xx/7xx ; un appareil Android 10/11 si disponible (contraintes
  ProcShim/fork les plus dures).

## 7. Traçabilité risque → test (extraits)

| Risque | Tests |
|---|---|
| S-01 tarball non vérifié | T-02, T-03 |
| dpkg cassé après kill | T-05 |
| Maintainer scripts/systemd | T-04, T-17, logs d'install phase 1 |
| GPU régression | T-27…T-29 (et repli software) |
| Debup auto-update casse l'exécution | T-20 |
| Widgets store cassés par `requires` | T-14, T-15 |
| Perte de données launcher au remove | T-10 |
