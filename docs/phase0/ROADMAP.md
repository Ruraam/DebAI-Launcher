# Feuille de route — du fork Arch au fork Debian/Debup

> Phase 0 = ce dossier. Chaque phase a un **critère de sortie** vérifiable ;
> on ne passe pas à la suivante avec un critère « à peu près ».

## Phase 0 — Audit, architecture, préparation du fork ✅ (ce dossier)

Livrables : les 9 documents `docs/`, clones de référence aux commits
épinglés (`f63c532…` Omalauncher Ruraam, `5e8d069…` Debup), inventaire
Arch chiffré, liste de paquets Debian vérifiée dans l'index officiel.

**Gate G0 (décisions à figer avant la phase 1)** :

1. Confirmer la base de fork : `Ruraam/omalauncher` @ `f63c532…`
   (divergence vs `SimonSchubert/omalauncher` @ `b7649a2…` à arbitrer :
   on repart du fork Ruraam tel quel, les futurs merges amont seront
   manuels et listés).
2. Hébergement du tarball Debian (GitHub Releases du fork, asset
   versionné) + première version du script de build
   `scripts/build-debian-rootfs.sh` (mmdebstrap, CI arm64).
3. Décision `dua-cli` / nerd-fonts (ROOTFS §6) : omission socle assumée
   en phase 1 (recommandé).
4. Décision `requires` OWL (ARCHITECTURE §6 : ajout `deb:` + traduction
   pacman, bump LEVEL) — à appliquer en phase 2, pas en phase 1.

## Phase 1 — Rootfs Debian ARM64 bootable

Contenu : nouveau dossier guest + journal, tarball Debian épinglé
(HTTPS+SHA-256), étapes `deb-*` (etc, forks, machine-id, packages,
debup, keymap, cliamp), reprise dpkg, extraction durcie (S-03′),
retrait éventuel de `usesCleartextTraffic` (S-09′, seulement après preuve).

**Sortie** : T-01…T-10 verts sur appareil réel. Le launcher démarre,
`dbp help` répond, `foot` s'ouvre en fenêtre, les bridges répondent.
Aucun écran Paquets Debian encore (l'ancien écran pacman est désactivé
le temps de la phase 2 ou masqué proprement — pas de demi-fonctionnement).

## Phase 2 — Gestion Debian des paquets (remplace Pacman/AUR)

Contenu : `DebianPackages` (search/installed via dpkg status, install/remove
APT simulés), suppression AUR/yay/Mirrors + leurs assets, `aptInstall`
dans `Shell`, migration `DependencyCheck`/`WidgetEngine`, `requires { deb: }`
+ table de traduction + bump OWL LEVEL, chaînes UI toutes locales.

**Sortie** : T-11…T-16 verts ; écran Paquets fonctionnel en Debian ;
zéro appel `pacman` restant dans le chemin guest (recherche scriptée
= 0 hors historique/traductions mortes supprimées).

## Phase 3 — Intégration et validation de Debup

Contenu : arbitrage `SystemUpdates` (contrat updateAll préservé),
check des mises à jour Debian (APT + trackés lecture-seule), validation
D-08 (dépôt APT Debup) et D-09 (auto-update sous PRoot), `dbp` joignable
depuis le terminal intégré en première classe, documentation utilisateur
(README du fork : « installer une app GitHub : `dbp install owner/repo` »).

**Sortie** : T-17…T-24 verts, dont T-20 (auto-update) et T-22 (hors-ligne).

## Phase 4 — Graphique, GPU, agents, médias

Contenu : QA apps Debian (T-25), Chromium flags (O-13), GPU Debian
(constantes + lavapipe runtime + probe inchangée ; rebuild Mesa trixie
**uniquement** si échec prouvé), agents IA un à un (T-30), sshd
ComputerLink Debian (T-32), `inxi`/`fastfetch` sous ProcShim (T-31).

**Sortie** : T-25…T-32 verts sur Mali **et** Adreno ; repli software
démontré sur les deux.

## Phase 5 — Interface Debup Store

Contenu : écran Store (§ARCHITECTURE 4.5) — recherche unifiée lecture-seule
en Kotlin, inspection déléguée à `dbp inspect`, mutations déléguées à `dbp`,
provenance/checksum affichés, jamais de prompt scrapé.

**Sortie** : T-33…T-36 verts.

## Phase 6 — Identité, renommage, `applicationId`

Contenu : nouvel `applicationId`/namespace/icône/nom (un seul commit de
renommage, tardif, pour ne pas casser les tests des phases 1-5 qui
référencent `dev.omalauncher`), repointage des liens licenses vers les
sources du fork, deep-links, `store/`/`fastlane/` régénérés ou retirés.

**Sortie** : installation côte-à-côte avec l'Omalauncher d'origine
possible sur le même appareil (ids distincts), écran licenses complet
(incl. Debup GPL-3.0 et sources Debian).

## Phase 7 — Optimisation, sécurité, releases

Contenu : bench fastpath sous Debian (`dpkg -l`, `apt-cache search`),
retirer `usesCleartextTraffic` si pas déjà fait, revue sécu complète
(SECURITY.md : tous les S-x′ vérifiés), CI arm64 pour le tarball
(signée/tagguée), politique de mise à jour du tarball (nouvelle version
= nouvel SHA épinglé + nouvel id d'étape, jamais d'overwrite silencieux),
release initiale `foss`.

**Sortie** : matrice de tests complète verte sur la grille d'appareils
(§TEST-MATRIX 6), notes de release listant explicitement ce qui n'est
**pas** supporté (AUR, VS Code sans `.deb`, `dua-cli`, widgets amont
non traduits).

## Risques majeurs et ordre de traitement

| # | Risque | Traité en | Mitigation déjà conçue |
|---|---|---|---|
| R1 | Tarball/APT sous PRoot (sandbox, verrous, scripts) | Phase 1 | `APT::Sandbox::User root`, `policy-rc.d`, reprise dpkg, S-01′/S-03′ |
| R2 | GPU régression sur Debian | Phase 4 | Probe existante + repli software ; rebuild seulement sur preuve |
| R3 | Maintainer scripts systemd hostiles (paquets tiers via Debup) | Phases 1,3 | Inspection avant install, échec visible, pas de shim mensonger |
| R4 | Widgets store (`requires pacman`) cassés | Phase 2 | Traduction + erreur claire, LEVEL bump |
| R5 | Auto-update Debup pendant `dbp upgrade` | Phase 3 | Test T-20 dédié avant tout usage |
| R6 | Dépôt APT Debup non publié (D-08) | Phase 3 | Voie release épinglée autonome par défaut |
| R7 | Taille/temps d'installation Debian | Phases 1,7 | Mesures §ROOTFS §6 (~608 Mio installés estimés) ; compression/opti en phase 7 seulement |


---

## Addendum Phase 1 (2026-12-15) — chantier indépendant Xclipse

Ajouté sur demande, **indépendant des phases 1 à 7 et non bloquant** :
portage de [Ruraam-Xclipse](https://github.com/Ruraam/Ruraam-Xclipse)
(`f8d3f4a6…`) vers Debian 13. Détail complet :
[`../XCLIPSE-DEBIAN-PORT.md`](../XCLIPSE-DEBIAN-PORT.md).

- Reconstruction RADV-Xclipse (pin `cc87fdf`) + Zink (pin Mesa
  `f390577d`) contre glibc ≤ 2.41 : le bundle Arch validé exige
  GLIBC_2.43 et ne peut pas tourner sous Debian 13.
- Patches WSI `wl_shm` et Zink conservés ; modes OFF / DIRECT / GLVND
  par processus ; staging isolé et réversible ; Mali/Adreno inchangés.
- Validation Vulkan/OpenGL/GLES/EGL sur S24+ SM-S926B réel, puis
  compatibilité avec les compositeurs imbriqués du Mode Desktop.
- Démarrage du chantier : après les gates GPU de la Phase 4.
