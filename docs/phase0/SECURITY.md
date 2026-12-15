# Sécurité — modèle de menace et exigences (Phase 0)

> Statut : **AUDITED** pour l'existant, **PLANNED** pour les exigences de la
> cible. Ce document liste les risques et les contrôles requis ; il ne
> prétend pas qu'un contrôle est en place tant qu'il n'est pas testé
> (matrice dans `TEST-MATRIX.md`).

## 1. Modèle de menace (rappel factuel)

- Le guest tourne **sans root Android**, sous PRoot : un processus guest
  compromis reste confiné par le bac à sable Android de l'app (uid app,
  SELinux `untrusted_app`), **mais** il a accès à tout ce que l'app peut
  voir : son `filesDir` (dont la totalité du rootfs et les données
  bindées), le réseau du téléphone, et — via les bridges — les
  fonctionnalités que l'utilisateur a accordées au launcher
  (localisation, calendrier, dossiers choisis, notifications…).
- « Root » dans le guest = uid simulé 0 par PRoot (`-0`) : il signifie
  « peut écrire partout dans le guest », **pas** « échappe à Android ».
- Les processus guest meurent avec l'app (`--kill-on-exit`, service
  foreground) ; ils ne survivent pas à un redémarrage du téléphone sans
  relance du launcher.

## 2. Constats sur l'existant (à corriger ou à conserver en connaissance de cause)

| ID | Constat | Gravité | Preuve |
|---|---|---|---|
| S-01 | Rootfs Arch téléchargé en **HTTP clair**, « latest » non épinglé, **aucune vérification cryptographique** avant extraction (seule la taille est contrôlée) | **Élevée** | `Bootstrap.kt:36,410,462` ; `usesCleartextTraffic=true` au manifest l.84 |
| S-02 | Miroirs pacman en `http://*.mirror.archlinuxarm.org` (l'intégrité reste assurée par les signatures PGP de pacman, mais métadonnées/trafic non confidentiels) | Moyenne | `Mirrors.kt:85` |
| S-03 | Extraction tar : filtrage par préfixes (`boot/`, firmware…), hardlinks copiés, mais **pas de contrôle explicite** « aucun membre ne sort de `files/arch` » (les noms `../` ne sont pas rejetés nommément — `removePrefix("./")` seul, l.480) ; les liens symboliques sont créés tels quels (l.486-489) | Moyenne | `Bootstrap.kt:465-511` |
| S-04 | `xdg-open` du guest écrit des URLs dans une FIFO lue par l'hôte : seules `http(s)://` sont ouvertes dans le navigateur, le reste est journalisé/ignoré | Faible (bien géré) | `OpenBridge.kt:51-65` |
| S-05 | PhoneBridge : aucun secret, réponses limitées aux permissions déjà accordées, chemins validés par `GuestFs` | Faible (bien géré) | `PhoneBridge.kt:49-55,163-190` |
| S-06 | Widgets OWL peuvent exécuter des commandes guest arbitraires (c'est leur fonction) après approbation store ; les `requires` et le journal existent | Moyenne (by design) | `WidgetEngine`, `market/Review` |
| S-07 | GPU : blobs tiers téléchargés au runtime, **SHA-256 épinglés** des deux côtés (paquet et bibliothèque), probe avant activation, repli software | Faible (bien géré) | `GpuDrivers.kt:149-152,165-170,227-267` |
| S-08 | CLIAMP : binaire GitHub streamé, SHA-256 épinglé vérifié avant installation | Faible (bien géré) | `Bootstrap.kt:563-590` |
| S-09 | Agents IA : installateurs tiers (`curl … \| sh` pour mise/Hermes) — surface héritée, inchangée par la migration | Moyenne (héritée) | `Agents.kt:82-99,281` |

## 3. Exigences pour la cible Debian (à implémenter en phases 1-3)

| ID | Exigence | Où | Contrôle |
|---|---|---|---|
| S-01′ | Tarball Debian servi en **HTTPS**, SHA-256 **épinglé dans le code**, vérifié **avant** extraction ; refus explicite (pas d'extraction partielle) en cas de mismatch. Le tarball externe pré-posé subit la même vérification | `Bootstrap`/`DebianRootfs` (phase 1) | Test T-S01 : tarball altéré → installation refusée, aucun `files/debian/` |
| S-02′ | Sources APT Debian officielles en **HTTPS**, vérifiées par signature du dépôt (`InRelease`), aucun `trusted=yes`, aucun miroir `http://` au socle | `sources.list.d` du tarball (§ROOTFS §3) | `apt-get update` sur guest réel + inspection des sources |
| S-03′ | Extraction durcie : rejeter tout membre dont le chemin résolu sort de la racine du rootfs (y compris via `..` et via symlink intermédiaire créé par un membre précédent), indépendamment du filtre actuel | Extracteur (phase 1) | Test T-S03 : tarball hostile (membre `../evil`, symlink→parent) → refus |
| S-04′ | Registre des téléchargements runtime à SHA-256 épinglé : tarball Debian, Debup `.deb`, blobs GPU, cliamp. Tout nouveau téléchargement ajouté au code doit suivre le même pattern (`Bootstrap.kt:72` cliamp comme modèle) | Phases 1,3,4 | Revue de code + tests |
| S-05′ | Debup : checksum **obligatoire** pour le `.deb` Debup lui-même (règle installer, §AUDIT-DEBUP D-02) ; pour les apps tierces via `dbp install`, l'absence de checksum publié par l'éditeur tier reste un **avertissement visible** (comportement amont conservé, affiché dans le Store phase 5) | Phase 1 (Debup), phase 5 (UI) | Test T-S05 |
| S-06′ | Aucun shim qui falsifie un service (`systemctl` no-op) : un service qui ne peut pas démarrer sous PRoot échoue **visiblement** | §ROOTFS §7 | Revue + logs d'install |
| S-07′ | Maintainer scripts : l'installation d'un `.deb` inconnu reste un acte root dans le guest. L'UI Store (phase 5) doit offrir l'inspection (`dbp inspect`) **avant** confirmation pour tout paquet GitHub nouveau | Phase 5 | Test d'UI |
| S-08′ | Token GitHub : jamais géré ni journalisé par l'app ; fichiers Debup existants (0600) inchangés | Phases 3,5 | Revue |
| S-09′ | `usesCleartextTraffic` : retirer en phase 1 **après preuve** qu'aucun flux ne dépend du clair (S-01/S-02 résolus). Si un flux légitime subsiste (appareils anciens ?), le conserver **avec justification écrite dans ce document**, pas par oubli | Manifest (phase 1) | Test T-S09 : boot + install Debian sans trafic clair |
| S-10′ | Backup Android : le nouveau dossier guest est exclu de l'Auto Backup comme `arch` aujourd'hui (restaur = réinstallation propre, pas de restauration de symlinks cassés) | `backup_rules.xml` (phase 1) | Revue |

## 4. Ce que la migration change à la surface d'attaque

**En bien** : suppression du vecteur HTTP « latest » (S-01) ; les mises à
jour du système deviennent vérifiées par signature Debian à chaque
`apt-get update` (SUBSTITUT strictement meilleur que le modèle pacman
actuel, où la signature existait aussi mais le tarball initial ne
bénéficiait d'aucune).
**En neutre** : modèle PRoot/bridges inchangé ; agents IA inchangés.
**En risqué (à surveiller)** : Debup installe des `.deb` GitHub tiers
dont les maintainer scripts s'exécutent en root guest — surface
**nouvelle** par rapport à « pacman + AUR compilé localement » (l'AUR
compilait depuis les sources sous l'utilisateur `builder`, un `.deb`
Debup binaire s'installe directement). Mitigations : chaîne de
validation Debup (§AUDIT-DEBUP §6), inspection avant install (S-07′),
refus des plans APT destructifs, et information claire dans le Store :
« un paquet GitHub n'est pas vérifié par Debian ».

## 5. Réponse aux incidents (exigence documentaire, pas de code nouveau)

- Un paquet suspect installé via Debup se désinstalle par
  `dbp remove <paquet>` (purge APT + untrack) ou depuis l'écran Paquets.
- Un guest jugé compromis ou irrécupérable se supprime depuis
  settings › Linux (`remove()`) : seul `files/debian` part, les données
  launcher (thèmes, widgets) survivent — propriété existante conservée.
- Aucune télémétrie nouvelle n'est introduite par le fork.

