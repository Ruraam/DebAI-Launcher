# Audit Debup — Phase 0

> Statut global : **AUDITED**. Tests amont exécutés sur hôte x86_64 :
> **7/7 PASS** (scripts mockés — ce n'est pas une validation PRoot/ARM64,
> voir §9). Aucune modification du code Debup n'est proposée : la stratégie
> est d'utiliser Debup **upstream tel quel**, épinglé par version/commit
> (voir §2), et de n'adapter que l'intégration dans le launcher.

Commit audité : `5e8d069ab8b5342ef5ba141b69727c9b1266baba` (2026-12-14,
« chore(catalog):sync deb-get catalog »), branche `main`,
dépôt `Ruraam/debup`, GPL-3.0 (`LICENSE`, en-têtes des scripts 21-32).
Dernière release stable publiée au moment de l'audit : **v4.2.1**
(assets `debup_4.2.1_all.deb` + `SHA256SUMS`). Attention : le
`debup-pkg/DEBIAN/control` du dépôt déclare encore `Version: 4.1.0`
relevée en clair (l.2) ; la version réelle du `.deb` publié est injectée
par CI depuis le tag (`/.github/workflows/release-deb.yml:68-70`). Pour
le rootfs, il faut donc épingle**r la release publiée** (ex. v4.2.1) et
son SHA-256, pas construire depuis `main` sans contrôle.

## 1. Vue d'ensemble

Debup (`dbp`/`debup`, deux copies **identiques octet pour octet** dans le
paquet — md5 vérifié `ed63e587…`) est un CLI Bash (~1 782 lignes) qui unifie :

- la recherche APT (`apt-cache search`) et GitHub (`search/repositories` +
  catalogue curaté synchronisé depuis deb-get, `curated_db.txt`, 585 entrées) ;
- l'inspection d'une release GitHub (métadonnées, assets `.deb` compatibles,
  scripts maintainer du `.deb` téléchargé) ;
- l'installation **native** (pas de bac à sable : README l.34, USER_GUIDE l.18)
  via `apt-get install <fichier.deb>` après validation stricte ;
- le suivi des sources GitHub installées (`/etc/debup/sources.list`,
  format `paquet|owner/repo`), la détection et l'application des mises à jour
  (APT via `apt-get dist-upgrade --no-remove` simulé d'abord, puis GitHub),
- les utilitaires : `pin/unpin` (`apt-mark hold`), `stats`, `clean`,
  `token` (PAT GitHub optionnel), `list`, `remove` (purge APT + untrack).

Commandes (USER_GUIDE §4, vérifiées dans le dispatch `debup:1529-1783`) :
`install/-i/-a`, `search/-s`, `info/-f`, `inspect/-I`, `update/-v` (et défaut
sans argument), `upgrade/-u`, `list/-l`, `remove/-r`, `pin/-p`, `unpin/-n`,
`stats/-S`, `token/-t`, `clean/-c`, `help/-h`, plus l'easter-egg `-Syu`
(l.1746-1750, « I use Debian btw »). Options globales **par commande** :
`-d/--dry-run`, `-y/--yes` (USER_GUIDE l.121-125 — important pour l'UI §8 :
toutes les commandes ne les acceptent pas toutes).

## 2. Dépendances système (vérifiées ligne à ligne)

`DEBIAN/control:7` déclare `Depends: bash (>= 4.0), curl, jq` —
**incomplet par rapport au runtime réel**, ce que la doc reconnaît
(USER_GUIDE l.24). Le CLI vérifie au démarrage (debup l.187-196) :
`curl jq dpkg dpkg-deb apt apt-get apt-cache apt-mark sha256sum awk`.
Tous présents dans un socle Debian trixie minbase + `ca-certificates`
(apt/dpkg essentiels ; `jq`, `curl` à ajouter — déjà dans la liste de
paquets de base du fork). `coreutils` (sha256sum/awk→mawk par défaut en
Debian : **awk Debian est mawk**, pas gawk — les scripts Debup utilisent
`awk` de façon POSIX ? `package_validation.sh:177-219` utilise des
fonctions awk étendues standards ; mawk suffit en principe, à prouver par
les tests upstream qui passent sur Debian hôte — voir §9, et par un test
PRoot en phase 3) et `gawk` n'est pas requis par le code audité.

Architecture : le paquet Debup est `Architecture: all` (control l.5).
La sélection d'asset GitHub lit `dpkg --print-architecture` (debup l.239-242)
et mappe les alias (l.244-252) : arm64 → `(arm64|aarch64|arm64v8|all)`,
amd64 → `(amd64|x86_64|x64|all)`, armhf, i386, sinon l'arch littérale.
**Pour notre cible arm64, le mapping est correct et testé**
(`tests/test_package_validation.sh`). Filtre anti-ambiguïté côté
installation : `filter_compatible_debs` (l.305-322) exclut les archs
étrangères restantes et les `-dbg/-dbgsym`.

## 3. Privilèges et faux root PRoot — le point central pour nous

Debup choisit son élévateur au démarrage (debup l.176-185) :

```bash
if [ "$(id -ru)" -eq 0 ]; then ELEVATE=""
elif command -v sudo …; elif command -v doas …; else exit 1; fi
```

Sous PRoot, `id -ru` vaut **0** (PRoot `-0` dans `Proot.command()`,
`Proot.kt:187`) : Debup tourne donc **sans sudo**, toutes les écritures
`/etc/debup`, `/var/lib/dpkg`, caches passent par `$ELEVATE` = vide.
C'est exactement le mode voulu — et c'est un mode déjà exercé par les
maintainers scripts du socle Debian sous PRoot pour tout le reste du
système. Points de vigilance PRoot-spécifiques (à prouver en phase 3,
**pas** supposés) :

- `apt-get` sandbox `_apt` : Debup n'y touche pas ; c'est la config du
  guest (O-04 de l'audit Omalauncher : `APT::Sandbox::User "root"`) qui
  doit la désactiver, sinon `apt-get update/install` échoue **avant**
  Debup. Test phase 1 obligatoire.
- Les **maintainer scripts** des `.deb` installés via Debup tournent en
  root PRoot : `postinst` qui appellent `systemctl` échoueront comme
  n'importe quel `apt install` (§5.6 audit Omalauncher). Debup ne peut
  pas les sandboxer et ne le prétend pas (USER_GUIDE l.259).
- `$HOME`/`$XDG_*` : sous PRoot ils valent `/root` et le cache API
  (`~/.cache/debup/api`, debup l.76) est dedans — cohérent.
- TTY : `prompt_read` (l.110-129) lit stdin si TTY, sinon `/dev/tty`,
  sinon défaut **`n`** (refus sûr) sauf `--yes`. Dans le terminal intégré
  du launcher, stdin est le PTY : les prompts fonctionnent interactivement.
  **Dans l'UI graphique future (§8), il ne faut jamais passer par les
  prompts du CLI** : utiliser `-y` après confirmation UI, ou mieux,
  ne pas piloter le CLI par son entrée interactive (voir §8).
- `mktemp -d` dans `${TMPDIR:-/tmp}` (debup l.66-74) : sous PRoot `/tmp`
  est le bind `files/tmp` du launcher, purgé à chaque démarrage — les
  téléchargements Debup y sont volatils, ce qui est voulu (pas de `.deb`
  résiduels, trap cleanup l.70-74).

Installation de Debup lui-même dans le guest (trois voies amont,
`installer.sh`) :

| Voie | Mécanisme | Verdict pour le fork |
|---|---|---|
| 1. Dépôt APT Debup | Clé GPG téléchargée depuis `ruraam.github.io/debup`, **empreinte primaire épinglée** `0F43E292…62AE2` vérifiée avant écriture (installer.sh l.9, 114-164), source `deb [signed-by=…] … stable main` (l.510), `apt-get install -y debup` | **Recommandée** si le dépôt Pages est effectivement publié et signé — la doc amont elle-même avertit qu'un CI vert ne prouve pas le déploiement Pages (README l.181, USER_GUIDE l.216). À **valider en phase 3** sur un guest réel avant de choisir. Alternative autonome ci-dessous. |
| 2. Release GitHub `.deb` | API latest → asset arch → **SHA-256 obligatoire** (`verify_sha256` refuse sans checksum, l.171-176) → `apt-get install` | **Voie de conception pour le rootfs** : télécharger `debup_<ver>_all.deb` + `SHA256SUMS` depuis la release épinglée, vérifier, installer dans le rootfs au premier boot (étape bootstrap `debup-1`). Aucune clé GPG à distribuer, checksum publié par la même release. |
| 3. Build source | `dpkg-deb --build --root-owner-group debup-pkg` (l.720) | Uniquement pour le développement amont ; ne **pas** utiliser dans le fork (divergence) |

Le `postinst` Debup (debup-pkg/DEBIAN/postinst:13-33) crée
`/etc/debup/sources.list` avec migration de l'ancien format et
`**debup|Ruraam/debup**` auto-tracké (auto-mise à jour via `dbp upgrade`) ;
`postrm purge` (postrm:8-18) ne supprime que ce fichier. Ces scripts
n'appellent ni systemd ni debconf : **compatibles PRoot tels quels**.
Le paquet ne contient ni service, ni unité systemd, ni hook rc.

## 4. Interactions APT/dpkg (le cœur de sécurité)

Fonctions vérifiées (lignes du CLI copié dans `usr/local/bin/debup`) :

- `install_apt_package` (l.543-574) et chemin GitHub (l.892-907) :
  **simulation d'abord** (`apt-get --simulate install`), refus si le plan
  contient `Remv`/`Purg` (`apt_plan_has_removals`, package_validation.sh:69-72),
  puis installation réelle avec `--no-remove`.
- `upgrade` système (l.1597-1612) : simule `dist-upgrade`, refuse les
  suppressions, puis `--no-remove dist-upgrade`. C'est **plus conservateur**
  que le `pacman -Syu` actuel du launcher (qui ne refuse rien) — divergence
  de comportement à assumer explicitement en phase 3 (voir O-09).
- Holds : `apt-mark hold/unhold/showhold` respectés aux deux endroits
  critiques (l.583, 830-840) — un paquet épinglé n'est jamais mis à jour
  silencieusement.
- Version déjà installée ≥ candidate → refus de downgrade silencieux
  (l.842-850, `deb_version_is_not_newer`).
- Tracking : écriture **atomique** de `/etc/debup/sources.list`
  (tempfile dans `$CONF_DIR` + `mv`, l.212-237) seulement **après**
  installation réussie (l.907-935) ; si l'écriture du tracking échoue,
  le paquet est installé mais l'erreur est signalée (pas de perte silencieuse).

Tout cela est **exactement** le semantique voulu pour le guest. Aucun
appel direct à `dpkg -i` : tout passe par APT (résolution de dépendances
des `.deb` GitHub incluse).

## 5. Recherche, inspection, téléchargement GitHub

- **Recherche** (`debup_search`, l.945-1198) : `apt-cache search` (5 premiers)
  + catalogue curaté (`search.sh:6-43`, awk sur `curated_db.txt`) +
  `search/repositories?q=<q> in:name&sort=stars&per_page=10`, puis
  **vérification par candidat** de la dernière release et de la présence
  d'un `.deb` compatible (l.1084-1134, max 5 GitHub affichés). Sélection
  interactive par numéros/plages (parse strict, `search.sh:64-107`).
  En échec réseau GitHub : repli catalogue seul, indiqué à l'écran (l.1074-1076)
  — jamais de résultat inventé.
- **Info** (`debup_info`, l.1200-1268) : métadonnées repo+release, assets
  compatibles filtrés par arch.
- **Inspect** (`debup_inspect`, l.426-541) : télécharge le `.deb`
  choisi, valide ses métadonnées (§6), extrait le contrôle avec
  `dpkg-deb -e`, affiche `preinst/postinst/prerm/postrm` et `dpkg-deb -c`.
  **Ne montre pas le contenu des données du paquet** (seulement la liste) —
  suffisant pour l'UI future qui affichera la même chose.
- **API** (`api_cache.sh:6-96`) : cache JSON par endpoint (clé SHA-256 de
  l'URL), TTL par appel (10 s search/inspect, 15-30 s update/install),
  écriture atomique, permissions 0700/0600, **fail-closed** : un échec
  réseau ne sert **jamais** de cache périmé (l.67-71) — sémantique
  importante : un Store UI ne doit pas afficher « mise à jour dispo »
  sur du cache mort. TLS forcé : `--proto '=https' --proto-redir '=https'`
  partout (`api_cache.sh:63`, `package_validation.sh:80`).
- **Téléchargement** (`download_file_atomic`, package_validation.sh:74-114) :
  fichier `.part` + `mv` atomique, refus des fichiers vides, timeouts,
  retry×2. URL validées `https://…` (et `https://github.com/…` pour les
  checksums dans le chemin install, debup l.755).

Limites connues (documentées amont, USER_GUIDE §11) : pas de bac à sable,
les scripts maintainer peuvent tout faire, le checksum publié dans la même
release ne prouve que la cohérence octets (pas l'identité du publieur).
Debup **ne signe pas** les releases GitHub tiers et ne peut pas le faire :
c'est une limite du modèle, à afficher dans l'UI (phase 5), pas à contourner.

## 6. Vérifications d'intégrité et de sécurité

Chaîne complète avant installation d'un `.deb` GitHub
(`check_and_update`, debup l.576-943) :

1. ID de release et asset épinglés dès la sélection (anti-TOCTOU entre
   search et install : `validate_release_asset_selection`,
   package_validation.sh:10-31 — l'asset doit exister exactement une fois
   dans la release dont l'ID a été vu).
2. Métadonnées du `.deb` téléchargé validées (`validate_deb_metadata`,
   package_validation.sh:116-164) : nom regex Debian, version
   `dpkg --validate-version`, architecture == arch hôte ou `all`.
3. Version du `.deb` ≥ version parsée du tag GitHub
   (`deb_version_matches_release_floor`, l.804-809) — refuse un asset
   plus vieux que sa release.
4. SHA-256 **si un asset checksum est publié** (`<deb>.sha256`,
   `<deb>.sha256sum`, ou `SHA256SUMS|sha256sums|checksums.txt` uniques,
   debup l.722-759) : `verify_deb_sha256` exige une entrée unique valide
   (package_validation.sh:166-238). **Si aucun checksum n'est publié,
   l'installation continue** avec un avertissement explicite
   (l.826-828) — différence notable avec `installer.sh` voie 2 qui, lui,
   refuse (installer.sh l.171-176). Pour Debup lui-même, la voie 2 du
   rootfs doit appliquer la règle stricte de l'installeur (checksum
   obligatoire), pas celle du CLI général.
5. Holds APT revérifiés (l.830-840), pas de downgrade (l.842-850).
6. Si interactif : avertissement « root scripts détectés » + proposition
   d'inspection avant confirmation (l.852-886).
7. Simulation APT + refus de suppressions (l.892-904), installation
   `--no-remove` (l.907).

Validation des entrées partout : regex sur `owner/repo`, sur les noms
d'assets, rejet des `..`, des URLs non-HTTPS, des JSON invalides
(`jq -e` type-checks avant usage). Le code est globalement plus durci
qu'un usage typique de scripts Bash — c'est un actif, pas un risque,
pour l'audit.

**Écart à signaler** : le token GitHub est stocké en
`~/.config/debup/token` (0600, dir 0700) et, si lancé en root,
`/etc/debup/debup.conf` (0600) — sous PRoot, « root » = notre guest,
les deux sont donc dans le rootfs. Le format du token est validé
(`^[A-Za-z0-9_]+$`, debup l.354) et jamais journalisé. Le Store UI ne
doit pas exposer le token ; il n'a d'ailleurs pas besoin de le gérer
(§8).

## 7. Mises à jour

- `dbp update` (défaut sans argument) : `apt-get update` + liste des
  upgradables APT + comparaison des versions trackées vs dernière
  release GitHub (l.1270-1368). Échecs partiels signalés, code retour 1
  si incomplet — **jamais de faux « tout est à jour »**.
- `dbp upgrade` : `dist-upgrade --no-remove` simulé-puis-réel, puis
  chaque source trackée via `check_and_update` (l.1576-1661). Debup
  lui-même est tracké (`debup|Ruraam/debup` au postinst), donc
  `dbp upgrade` met aussi à jour Debup — **attention en phase 3** :
  mettre à jour l'outil pendant son exécution via dpkg-remplacement du
  script en cours est classique en Bash (le descripteur reste sur
  l'ancien inode) mais doit être testé explicitement sous PRoot.
- Publication amont : release stable → build `.deb` → SHA256SUMS sur la
  release → workflow réutilisable `apt-repo.yml` publiant un dépôt APT
  signé GPG sur GitHub Pages (`.github/workflows/release-deb.yml:125-146`,
  `apt-repo.yml`). Empreinte épinglée côté client (installer.sh l.9).

## 8. Intégration future dans une UI Kotlin/Compose (« Debup Store »)

Debup est un CLI interactif (prompts, couleurs ANSI, sortie formatée).
**Il ne faut pas scraper sa sortie terminal pour construire l'UI.**
Options, par ordre de préférence (décision phase 5, pas phase 0) :

1. **Piloter le CLI en mode machine** : la sortie n'a pas de mode JSON.
   On peut néanmoins l'appeler avec `-y`/`--dry-run` et parser les codes
   retour (0 ok, 1 échec, 2 déjà à jour/retenu, 3 annulé — documentés par
   l'usage dans le code), en affichant le journal brut (OutputTail
   existant côté launcher) dans l'UI. C'est le chemin le moins intrusif
   et il préserve la validation de Debup. Limites : `search`/`info`
   sont interactifs (sélection par numéros) — inutilisables tels quels.
2. **Réimplémenter les lectures en Kotlin, déléguer les mutations à Debup** :
   recherche APT (`apt-cache` via GuestShell, ou lecture des listes),
   recherche GitHub (API REST depuis Kotlin/Android, comme `Aur.search`
   aujourd'hui pour l'AUR, `Aur.kt:15-27`), inspection des métadonnées
   par l'API, puis installation/inspection-sécurité déléguées à
   `dbp install owner/repo@<release-id>` / `dbp inspect`. Le risque est
   de dupliquer la logique de validation d'assets — à éviter : Debup
   re-valide tout à l'installation de toute façon (double filet acceptable).
3. **Forger Debup** (mode `--json`) : divergence à maintenir — **écartée**
   par la demande (« privilégier Debup upstream sans version divergente »).

Le terminal intégré reste le chemin de première classe : `dbp` y est
disponible dès le premier boot (étape `debup-1`), avec ses prompts
interactifs naturels. Le Store graphique (phase 5) est un consommateur
additionnel, pas un remplacement.

## 9. Tests amont — résultats réels de cette phase

Exécutés sur l'hôte de travail (Debian x86_64, `bash tests/*.sh`,
2026-12-15) :

| Test | Résultat |
|---|---|
| `test_api_cache.sh` | PASS |
| `test_cli_arguments.sh` | PASS |
| `test_cli_function_scope.sh` | PASS |
| `test_package_scripts.sh` | PASS |
| `test_package_validation.sh` | PASS |
| `test_search.sh` | PASS |
| `test_sync_catalog.sh` | PASS |

Ces tests mockent `curl`/`apt` (fixtures) : ils prouvent la logique
(validation, cache, parsing, scripts maintainer sur fichiers synthétiques)
**sur x86_64 hôte**. Ils ne prou thrompet rien sur ARM64, PRoot, le réseau
réel GitHub, ni les maintainer scripts Debian réels. Statut honnête :
**TESTED (hôte/x86_64/mocks)** pour la logique ; **PLANNED** pour tout le
reste. La CI amont (`.github/workflows/installer-validation.yml`) fait de
même sur ubuntu-latest — il n'existe à ce jour **aucun** test Debup sous
PRoot/Android : c'est un trou de couverture que le fork devra combler en
phase 3 (matrice dans `TEST-MATRIX.md`).

## 10. Problèmes numérotés (D-xx)

| ID | Fichier:lignes | Problème / observation | Adaptation pour le fork | Risque |
|---|---|---|---|---|
| D-01 | `DEBIAN/control:2` vs `release-deb.yml:68-70` | Version du dépôt (4.1.0) ≠ version publiée (4.2.1) | Épingler la **release** (tag + SHA-256 des assets), jamais `main` | Moyen |
| D-02 | `debup:826-828` vs `installer.sh:171-176` | CLI : checksum absent = warning + continue ; installer : refus sec | Pour Debup lui-même dans le rootfs : règle stricte (checksum obligatoire) | Faible |
| D-03 | `debup:187-196`, `control:7` | Dépendances déclarées incomplètes (apt/dpkg/sha256sum non déclarés car essentiels) | Socle Debian doit inclure `jq curl` explicitement (déjà au plan) | Faible |
| D-04 | `debup:176-185` | Sans sudo/root → exit 1 | Sous PRoot `id -ru`=0 → OK ; documenter que `sudo` n'est **pas** installé comme requis fonctionnel (il l'est comme paquet de base pour les usages guest, sans rapport) | Faible |
| D-05 | `api_cache.sh:67-71` | Échec réseau = pas de repli cache (fail-closed, voulu) | L'UI (phase 5) doit afficher « hors ligne / source inconnue », pas « à jour » | Faible |
| D-06 | `debup_search` interactif l.1155-1157 | Recherche couplée au TTY | UI phase 5 : lectures réimplémentées en Kotlin, mutations déléguées (§8) | Moyen |
| D-07 | Pas de mode `--json` | Sortie humaine/ANSI uniquement | Ne pas scraper ; codes retour + journal brut, ou lectures Kotlin (§8) | Moyen |
| D-08 | `README:181`, `USER_GUIDE:216` | Dépôt APT Pages : déploiement réel non prouvé par CI | Valider en phase 3 l'installation voie 1 sur guest réel ; sinon voie 2 épinglée | Moyen |
| D-09 | Aucun test PRoot amont | Maintainer scripts, `dpkg-deb --build`, verrous apt sous PRoot non couverts | Phase 3 : valider install/upgrade/remove/auto-update de Debup lui-même sous PRoot avant tout usage Store | **Élevé** |
| D-10 | `sources.list` format `pkg\|owner/repo` | Pas de champ version/arch : l'upgrade suit toujours `latest` | Accepté : c'est le modèle amont ; le pin `@tag` existe à l'install (l.592-595) mais n'est pas persisté — limite à connaître, pas à forger | Faible |
| D-11 | `curated_db.txt` (585 entrées, sync deb-get) | Catalogue tiers synchronisé automatiquement (`sync-catalog.yml`) | Accepté : Debup re-valide chaque asset à l'installation ; l'UI phase 5 affichera la provenance | Faible |
| D-12 | `debup:354` token regex `^[A-Za-z0-9_]+$` | Rejette les tokens contenant `-` (anciens PAT classiques avec tirets ?) | Hors périmètre fork ; noter que les fine-grained tokens GitHub (préfixe `github_pat_`) passent la regex | Faible |

## 11. Compatibilité Debian 13 ARM64 — résumé

- **Socle** : bash, curl, jq, apt, dpkg, dpkg-deb, apt-mark, sha256sum,
  awk — tous dans le plan de rootfs trixie arm64 (§ROOTFS-DESIGN §6).
- **Architecture** : détection `dpkg --print-architecture` (=`arm64`) +
  alias `aarch64/arm64v8/all` corrects.
- **Privilèges** : mode root natif requis, fourni par PRoot `-0`.
- **Scripts maintainer Debup** : triviaux, sans systemd/debconf → OK sous PRoot.
- **Inconnues résiduelles** (PLANNED, phase 3) : sandbox APT (_apt),
  `apt-get` sous PRoot avec `--link2symlink` et fastpath, auto-mise à jour
  de Debup pendant `dbp upgrade`, vitesse réseau GitHub depuis le téléphone.

