# Ruraam-UML

Projet indépendant : un noyau Linux User-Mode Linux (UML) ARM64
optimisé pour exécuter Linux sur Android, destiné à l'ensemble des
développeurs. Vrai noyau Linux complet en espace utilisateur, sans
root, sans KVM, sans modification du système hôte.

DebAI Direct et DebAI Launcher sont ses premiers utilisateurs, mais
le noyau ne dépend pas de ces applications pour fonctionner : tout
besoin spécifique à un consommateur passe par un mécanisme générique
documenté, ou reste dans l'application.

## Objectifs

- Indépendance vis-à-vis des distributions Linux : compatibilité
  ARM64 multidistribution, logiciels Linux standards sans
  recompilation des applications.
- Android sans root, sans KVM, sans modification du système hôte.
- Portabilité Exynos, Snapdragon, MediaTek et Tensor, étudiée et
  validée progressivement — jamais annoncée avant mesure.
- Performances par watt, faible consommation mémoire, faible latence
  des appels système.
- Optimisation du stockage et du réseau.
- Périphériques VirtIO optionnels et modulaires : le noyau démarre
  et fonctionne sans backend graphique.

## Références et honnêteté des affirmations

Référence matérielle actuelle : Galaxy S24+ (Exynos 2400, Android
16). Référence logicielle : Debian 13 ARM64. Ce sont les seules
configurations validées à ce jour ; toute autre combinaison
(distribution, SoC, version d'Android) est un objectif tant qu'elle
n'a pas été mesurée sur l'appareil. Les documents distinguent
toujours fait mesuré, fait lu dans le code et hypothèse.

## Philosophie

Faire davantage avec les ressources existantes. La meilleure
optimisation reste le calcul qu'on n'a pas besoin d'effectuer :
configuration sobre, options activées seulement si un usage est
démontré, aucune optimisation sans baseline mesurée.

## État

- **K3-4** : noyau de référence (SMP 1/2/4 vCPU, `seccomp=on`
  indispensable au SMP, `PREEMPT_VOLUNTARY`, `HZ=100`), K2 en secours.
- **K5** : noyau expérimental minimal du chantier graphique
  VirtIO/vhost-user (sans DRM/GPU/audio), en validation.
- Dettes connues et documentées : comptabilisation CPU K1ter,
  répartition user/sys biaisée par la livraison des ticks par signal
  (mesurer au temps total et mural).

## Contrat avec les consommateurs

L'interface publique du noyau — binaire, paramètres de démarrage,
modèle de périphériques (stockage, réseau, console, hostfs,
VirtIO optionnel) — est documentée et versionnée. Les consommateurs
épinglent une version exacte par hash, jamais une référence
flottante. Aucun raccourci spécifique à une application dans le
noyau.

## Structure du dépôt

- `configs/` — configurations noyau versionnées, une par variante.
- `patches/` — patches locaux, un par fichier, avec but et risque
  en en-tête ; candidat amont signalé quand c'est le cas.
- `docs/` — audits, mesures, protocoles de benchmark, limitations.
- `provenance/` — manifeste de chaque build : base amont épinglée,
  patches appliqués, configuration, hash de l'artefact.

Le code source complet du noyau n'est pas vendoré ici : la base
amont est épinglée par commit et les écarts vivent dans `patches/`.

## Règles

- Aucune optimisation sans mesure avant/après sur le matériel de
  référence, protocole écrit avant les chiffres. L'énergie est
  rapportée en proxy mesuré (temps CPU, décharge, thermique),
  jamais en watts inventés.
- Chaque release publie : binaire, configuration, patches,
  manifeste de provenance et limitations connues.

## Licence

Le noyau Linux est sous GPL-2.0 ; les patches et configurations de
ce dépôt sont publiés sous la même licence. Les scripts et la
documentation sont sous licence MIT sauf mention contraire.
