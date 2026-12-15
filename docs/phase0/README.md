# DebAI-Launcher — fork Debian PRoot/Debup d'Omalauncher

Workspace **Phase 0** uniquement : audit et conception, aucune modification
fonctionnelle. Le dépôt Omalauncher d'origine n'est pas modifié ; les clones
d'audit sont dans `references/` (gitignorés).

Commits audités :

- Omalauncher (Ruraam) : `f63c53227095b58a3174246a8a152aa3c92a61ed`
- Debup (Ruraam) : `5e8d069ab8b5342ef5ba141b69727c9b1266baba`

Documents dans [`docs/`](docs/) :

| Document | Contenu |
|---|---|
| [AUDIT-OMALAUNCHER.md](docs/AUDIT-OMALAUNCHER.md) | Architecture, PRoot, rootfs, pacman/AUR/mise, Wayland/GPU, bridges, inventaire Arch (O-01…O-19) |
| [AUDIT-DEBUP.md](docs/AUDIT-DEBUP.md) | Dépendances, privilèges PRoot, APT/dpkg, sécurité, tests amont 7/7 (D-01…D-12) |
| [ARCHITECTURE.md](docs/ARCHITECTURE.md) | Architecture cible par phase, ce qui ne change pas, décision `requires` OWL |
| [ROOTFS-DESIGN.md](docs/ROOTFS-DESIGN.md) | Construction mmdebstrap trixie arm64, paquets vérifiés dans l'index, services PRoot |
| [COMPATIBILITY-MATRIX.md](docs/COMPATIBILITY-MATRIX.md) | Android, distributions, composants, canaux Android↔guest |
| [LICENSE-MATRIX.md](docs/LICENSE-MATRIX.md) | MIT/GPL-3.0 Debup, PRoot GPL-2.0, Mesa, polices, séparation des programmes |
| [SECURITY.md](docs/SECURITY.md) | Constats S-01… et exigences S-01′… pour la cible |
| [TEST-MATRIX.md](docs/TEST-MATRIX.md) | Tests exécutés en phase 0 et plan par phase (T-00…T-36) |
| [ROADMAP.md](docs/ROADMAP.md) | Phases 0→7, gates et critères de sortie |

Statut global : **AUDITED / PLANNED**. Rien n'est implémenté ni testé sur
appareil à ce stade — voir les limites explicites dans chaque document
(build hôte mmdebstrap interrompu, §ROOTFS-DESIGN §9).
