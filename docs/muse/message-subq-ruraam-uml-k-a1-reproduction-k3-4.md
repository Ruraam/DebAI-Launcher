# Ruraam-UML — message K-A1 (reproduction fidèle K3-4, GO de Rom)

GO explicite de Rom le 2026-12-22, avec quatre compléments intégrés
(reproductibilité double build, environnement épinglé et local,
traçabilité amont, trois critères de validation distincts).
Envoi par Rom non confirmé.

```text
SubQ, session Kernel, lot K-A1 : reproduction fidèle du noyau K3-4
depuis Ruraam-UML, indépendamment de DebAI-Launcher.
GO explicite de Rom. Rapport K-A0 validé dans son périmètre
(branche audit/kernel-uml, f485d4e). Ce lot suit son §12, limité à
K3-4 : K5, G2, optimisations et intégration DebAI hors périmètre.
La reproduction K5 attend la fin de G2 et la clarification de son
toolchain. Aucune optimisation dans ce lot.

Périmètre :
- Dépôt Ruraam/Ruraam-UML, branche dédiée feat/k-a1-reproduction
  (ou nom équivalent annoncé dans le rapport). DebAI-Launcher en
  lecture seule stricte, G2 et K5 non touchés, sessions
  PRoot/OpenCode intactes.
- Créer la structure minimale du dépôt selon la charte :
  configs/ (K3.config cible, fragments si naturels), patches/
  (0001-cpu-accounting-k1bis.patch), scripts/ (build reproductible),
  provenance/ (manifeste). Rien d'autre sans nécessité démontrée.
- Sources exactes du §12.1 : zalexdev/linux-um-arm64 à
  32e5e10b81d8882bdaf77b71e4106a941840c750, patch K1bis
  (SHA-256 56f5393b…fc40 à revérifier en entier), config cible
  6cb0aed8…1ddb. Toolchain du §12.4 : NDK 27.0.12077973, clang et
  LLD 18.0.1, wrapper clang-no-pie, mêmes assertions post-
  olddefconfig que le workflow actuel (SECCOMP, SECCOMP_FILTER,
  STATIC_LINK, LD_SCRIPT_STATIC, UML_NET_VECTOR, IPV6, HZ=100, SMP,
  NR_CPUS=4, CPUSETS) — un échec d'assertion arrête le lot.

1. REPRODUCTIBILITÉ (complément de Rom)
- Deux compilations indépendantes depuis des arbres propres, sans
  réutilisation des artefacts précédents ni du cache de compilation.
- Comparer leurs SHA-256 respectifs, indépendamment de la
  comparaison avec le noyau historique.
- Documenter les sources de non-déterminisme : horodatage, chemins
  absolus, utilisateur, hostname, Build ID, ordre des objets.
  Étudier si leur normalisation (sans changer code ni config) rend
  les deux builds bit à bit identiques ; résultat rapporté, pas
  appliqué en silence.

2. ENVIRONNEMENT DE BUILD (complément de Rom)
- Épingler et vérifier l'intégrité de la toolchain NDK et des
  dépendances de compilation (versions et sommes de contrôle dans
  le manifeste).
- Compilation locale sans dépendance obligatoire à GitHub Actions :
  le script de scripts/ doit fonctionner depuis un environnement
  propre, sans modification implicite du système hôte (aucune
  installation silencieuse, aucun réglage global touché). La CI
  peut servir de témoin, pas de béquille.

3. TRAÇABILITÉ AMONT (complément de Rom)
- Préserver licences, copyrights et attributions du noyau et de ses
  patches dans le dépôt.
- Documenter précisément chaque écart avec l'amont (UPSTREAM.md et
  en-têtes de patches).
- Séparer les patches fonctionnels des futurs patches
  d'optimisation (nommage et classement explicites dès maintenant).

4. CRITÈRES DE VALIDATION (complément de Rom) — trois verdicts
distincts, jamais confondus :
a) reproductibilité entre les deux nouveaux builds ;
b) fidélité au binaire historique 63a15406…a0c9 (identité binaire
   si possible ; sinon config identique, readelf, symboles, chaînes
   de version, écart d'horodatage isolé et prouvé) ;
c) équivalence fonctionnelle sur matériel, préparée en protocole
   (§12.8) mais non exécutée dans ce lot.
Un écart de taille inférieur à 1 % est un indice, pas une preuve
d'équivalence. Aucune équivalence fonctionnelle revendiquée avant
validation matérielle. Aucune campagne S24+, aucune installation
d'APK, aucun test sur l'appareil sans accord explicite séparé de
Rom ; si un point exige l'appareil, le décrire et s'arrêter là.

- Artefacts : linux, stub_exe, .config final et diff,
  provenance.json complet (champs du §12.6, hashes entiers, des
  deux builds), SHA256SUMS.
- Aucune fusion sur main, aucun tag, aucune release, aucun
  remplacement du noyau consommé par DebAI : les consommateurs
  restent sur leurs binaires actuels tant que Rom n'a pas validé
  la reproduction sur rapport.

Rapport du lot : provenance complète, hashes entiers des deux builds
et de la référence, les trois verdicts séparés (a/b/c ci-dessus,
c en attente matérielle), sources de non-déterminisme documentées,
limitations, et proposition du protocole matériel de validation en
lot séparé. Décision à Rom.
Si le budget de session s'épuise, rapport d'avancement honnête,
jamais une reproduction partielle présentée comme fidèle.
```
