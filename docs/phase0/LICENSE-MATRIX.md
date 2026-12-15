# Matrice des licences — fork DebAI-Launcher

> Phase 0. Sources : `LICENSE`/`THIRD_PARTY.md`/`LicensesScreen.kt` amont,
> `LICENSE` Debup, métadonnées des dépôts vérifiées par API GitHub le
> 2026-12-15. Ce document ne remplace pas un avis juridique ; il sert à ne
> rien distribuer par oubli.

## 1. Cadre

- Le code propre d'Omalauncher est **MIT** (`LICENSE` amont : « Copyright (c)
  2026 Simon Schubert and contributors »). Le fork peut le redistribuer sous
  MIT à condition de conserver l'avis de copyright et ce texte.
- Debup est **GPL-3.0** (`LICENSE` GPLv3 ; en-têtes « version 3 or (at your
  option) any later version », CLI l.21-24). Debup est distribué **tel quel**
  comme paquet `.deb` séparé installé dans le guest : son code n'est pas
  lié au code Kotlin/C du launcher (voir §3).
- Repo amont `Ruraam/omalauncher` : la mention API GitHub dit
  `NOASSERTION` (fork d'un repo MIT qui contient du tiers) — la référence
  juridique reste le `LICENSE` MIT du dépôt + `THIRD_PARTY.md`.

## 2. Composants embarqués (hérités d'Omalauncher — inchangés par le fork)

Source de vérité amont : `ui/settings/LicensesScreen.kt` (22 composants
listés, l'écran settings › licenses) + `THIRD_PARTY.md` (68 l.).
Le fork doit **conserver cet écran** et le mettre à jour pour Debup (§4).

| Composant | Rôle | Licence | Obligation fork |
|---|---|---|---|
| Omalauncher (code propre + artwork) | l'app | MIT | Conserver copyright + LICENSE ; ajouter le copyright du fork pour le code ajouté |
| PRoot (Termux 5.1.107.105 + patches) | moteur guest | GPL-2.0 | Offre de source = dépôt des patches (`patches/proot`) + `fetch-proot.sh` épinglant les sources — déjà fait amont, à conserver et repointer en phase 6 vers le fork |
| talloc 2.5.0 | dépendance PRoot | LGPL-3.0 (+ GPL pour les programmes) | Avis + source amont (lien dans LicensesScreen) |
| libandroid-shmem 0.7 | shm Android | BSD-3-Clause | Avis copyright conservé |
| Mesa 26.2.4 (bundle zink patché) | OpenGL guest | MIT (majoritairement) + licences sous `mesa/licenses/` | Source = `scripts/mesa/` + patches ; si rebuild trixie (phase 4 conditionnelle), publier le script et les patches correspondants |
| wayland-protocols (dans le bundle Mesa) | protocoles | MIT | Avis conservés |
| libghostty-vt vt-1.0.2 (+ simdutf MIT, Highway Apache-2.0, Wuffs Apache-2.0, uucode MIT, Unicode-3.0) | terminal intégré | MIT/Apache/Unicode | Écran licenses amont complet — inchangé |
| Omarchy (thèmes, configs) | look thème | MIT (D. H. Hansson) | Avis conservé ; indépendant d'Omarchy (pas d'affiliation) |
| Polices : Nerd Fonts (MIT), Weather Icons (OFL-1.1), Material Design Icons (Apache-2.0), Noto Sans Symbols subset (OFL) | glyphes | voir gauche | `res/font/*.ttf` : conserver les avis ; si le sous-ensemble nerd est copié dans le guest (ROOTFS §6), l'avis suit le fichier |
| Compose Multiplatform, Android Jetpack, Kotlin, Commons Compress, AndroidSVG, ZXing, JSON-java | libs Android/JVM | Apache-2.0 (JSON-java domaine public) | Avis amont conservés |
| Logos agents IA (21) | icônes | marques déposées des éditeurs ; dessins simple-icons CC0 / lobe-icons MIT / redessinés | Usage nominatif uniquement ; « not affiliated » (README amont l.168-169) conservé |
| Play In-App Updates (flavor play uniquement) | update in-app | Propriétaire Google (Play Core SDK Terms) | Flavor `foss` par défaut du fork ; si le fork publie un flavor play, mêmes conditions |

## 3. Debup dans le fork : analyse de séparation

- **Nature de l'intégration** : le launcher télécharge le `.deb` publié de
  Debup (GPL-3.0), le vérifie (SHA-256) et le fait installer
  **dans le guest** par APT. Le code du fork n'incorpore pas le code Bash
  de Debup (pas de copie de `debup-pkg/` dans le dépôt du fork), ne le
  lie pas dynamiquement (pas d'JNI, pas de source partagée), et
  communique avec lui uniquement par son interface CLI publique
  (`dbp install/upgrade/…`, fichiers `/etc/debup/sources.list`).
- **Conséquence classique** : distribution de deux programmes séparés
  sous leurs licences respectives (MIT pour le launcher, GPL-3.0 pour
  Debup), accompagnés chacun de leur texte de licence. Ce n'est **pas**
  un avis juridique sur le « combined work » : si le fork devait un jour
  intégrer du code Debup dans le launcher (copie de fonctions, fork du
  script), l'analyse changerait — c'est explicitement hors design
  (§ARCHITECTURE 7).
- **Obligations pratiques phase 1/3** :
  1. Livrer le texte GPL-3.0 de Debup dans l'app (écran licenses : ajouter
     une entrée Debup avec lien source `https://github.com/Ruraam/debup`
     + version/commit épinglés, comme les entrées PRoot/Mesa existantes).
  2. Ne jamais modifier le `.deb` Debup publié (recompression, repack) :
     on l'installe tel quel ; toute retouche = nouveau paquet = divergence
     (interdite par la demande).
  3. Conserver les en-têtes de copyright dans tout fichier Debup installé
     (ils voyagent dans le `.deb` amont).
  4. `curated_db.txt` Debup est synchronisé depuis deb-get (licence de
     deb-get : MIT) par le workflow amont — le fichier reste dans le
     paquet Debup amont, sous sa licence d'origine ; le fork n'a pas à
     le redistribuer séparément.
- **Debian guest** : les paquets du socle sont distribués sous les
  licences de leurs auteurs (majorité GPL/LGPL/MIT/Apache/BSD) par le
  dépôt Debian, qui en est le distributeur ; le fork distribue un
  **instantané** de ces paquets (tarball) avec le SHA-256 épinglé : il
  doit donc aussi livrer l'offre de sources correspondante — satisfaite
  par les sources publiques Debian (snapshot + `sources.debian.org` via
  les `deb-src`/pool publics) : à matérialiser en phase 1 par un lien
  « sources du système Debian » dans l'écran licenses pointant sur
  `https://sources.debian.org` + la suite `trixie` (preuve de
  disponibilité propre, pas d'hébergement des sources nécessaire).
  À valider avec la même rigueur pour le tarball exact livré (provenance
  = dépôt officiel signé, §ROOTFS §3).

## 4. Points d'attention phase 6 (renommage)

- Les liens « source » de l'écran licenses pointent aujourd'hui vers
  `github.com/SimonSchubert/omalauncher/tree/main/patches/proot` embauches
  GPL : le fork doit publier **ses** patches (identiques au départ) dans
  son propre dépôt et y repointer les liens — l'offre de source doit
  correspondre aux binaires livrés.
- Tout nouveau fichier copié dans le guest (shim bwrap, fastpath…) reste
  sous la licence de son dépôt d'origine ; les shims écrits par le
  launcher sont MIT avec le code amont.

## 5. Risques identifiés

| Risque | Gravité | Traitement |
|---|---|---|
| Distribuer Debup modifié (même par mégarde : recompression du `.deb`) | Moyenne | Installer l'asset publié vérifié, ne jamais reconstruire |
| Écran licenses amont incomplet pour le fork (Debup absent) | Moyenne | Entrée Debup dès la phase 1 (même commit que l'étape `debup-1`) |
| Tarball Debian sans offre de sources traçable | Moyenne | Provenance = dépôt officiel ; lien sources.debian.org + suite épinglée |
| Confusion MIT/GPL dans un même fichier copié | Faible | Un fichier = une origine = une licence ; en-tête quand le dépôt d'origine en a un |

