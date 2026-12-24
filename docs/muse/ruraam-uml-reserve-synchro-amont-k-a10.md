# Ruraam-UML — réserve synchro amont (futur lot K-A10)

Réserve documentée le 2026-12-22, à la demande implicite de Rom (lien envoyé
dans le fil noyau UML). Aucune action dans K-A1bis ni avant l'établissement
de la référence K3-4 reproduite : monter de base avant d'avoir prouvé la
reproduction changerait deux variables à la fois.

## Point de repère daté

- Build kerneltests.org (buildbot de Guenter Roeck),
  `upstream-arm64-master` #388, lancé le 2026-12-22 à minuit, réussi 4/4
  en 40 minutes : https://kerneltests.org/builders/upstream-arm64-master/builds/388
- Master amont à `v7.4-819-ga3e4404bbb72`, changement en tête : merge
  `kbuild-7.5-1` (vitesse de build : descripteurs de modules générés en
  assembleur, finalisation batchée, rebuild no-op allmodconfig x86-64 de
  plus de 10 s à moins de 2 s ; correctifs Kconfig, dont deux bugs mémoire
  trouvés par fuzzing). Chiffres tels que lus dans le build le 2026-12-22,
  non remesurés sur notre matériel.
- Ce n'est pas de l'UML : master compilé en arm64 natif. Notre base reste
  `zalexdev/linux-um-arm64` à `32e5e10b8` (Linux 7.2.0-rc4), environ deux
  versions derrière ce master au 2026-12-22.

## Pourquoi c'est en réserve, et pour quand

- Les gains kbuild de la 7.5 touchent directement nos temps de compilation,
  notamment sur l'i7-860 de Rom : argument pour une politique de synchro
  réelle dans `UPSTREAM.md`, pas décorative.
- Chaque montée de version amont sera un lot mesuré séparé (reproduction
  d'abord, benchmarks ensuite), jamais un rebase sauvage — c'est le lot
  K-A10 du backlog du rapport K-A0.
- Conditions avant d'ouvrir ce lot : référence K3-4 reproduite et validée
  (K-A1bis), variance de benchmarks figée (K-A2), décision explicite de Rom.
