# Ruraam-UML — message K-A1bis (exécution sur i7-860, GO de Rom)

GO de Rom le 2026-12-22 : hôte = son PC i7-860 (x86-64, machine de
référence), CI x86-64 en témoin croisé seulement, avec trois
garde-fous ajoutés (indépendance réelle des builds, conservation des
résultats bruts, traçabilité de l'hôte). Aucune optimisation
Ruraam-UML tant que cette référence n'est pas solidement établie.
Envoi par Rom non confirmé.

```text
SubQ, session Kernel, lot K-A1bis : exécuter la reproduction K3-4
sur un hôte Linux x86-64, suite de l'échec d'environnement K-A1
(branche feat/k-a1-reproduction, 584aff4, rapport
docs/K-A1-REPRODUCTION.md). GO explicite de Rom, avec trois
garde-fous ci-dessous. Périmètre inchangé : K3-4 uniquement,
K5/G2/optimisations/intégration DebAI hors périmètre, aucune
campagne matérielle, aucune fusion sur main, aucun tag ni release
sans accord séparé de Rom. Aucune optimisation de Ruraam-UML tant
que cette référence n'est pas solidement établie.

Hôte : le PC i7-860 de Rom (x86-64, machine de référence du projet)
pour les deux compilations indépendantes, avec scripts/build-k3.sh
tel que livré en K-A1 — toute correction du script est documentée et
justifiée, jamais silencieuse. Un run GitHub Actions x86-64 peut
servir de témoin croisé ; il ne remplace pas les deux builds locaux
et la dépendance à GitHub Actions reste interdite comme condition de
réussite.

Garde-fous de Rom :
1. Indépendance réelle des builds : deux répertoires sources et de
   compilation distincts, sans réutilisation d'objets ni de cache
   (ni ccache, ni artefacts du premier build dans le second).
2. Conservation des résultats bruts : toute normalisation
   (horodatage, chemins, Build ID…) produit des artefacts
   supplémentaires, sans jamais écraser les binaires originaux ;
   hashes des bruts et des normalisés rapportés séparément.
3. Traçabilité de l'hôte : relever et joindre au manifeste le noyau
   Linux de l'hôte, la distribution, les versions des outils de
   compilation (make, binutils hôte, pahole, python…), la locale
   et le parallélisme utilisé (-j), pour les deux builds.

Verdicts séparés, comme en K-A1 :
a) reproductibilité entre les deux builds i7-860 : SHA-256 entiers
   comparés, sources de non-déterminisme documentées (horodatage,
   chemins absolus, utilisateur, hostname, Build ID, ordre des
   objets), normalisation étudiée sans changer code ni config et
   sans écraser les bruts (garde-fou 2) ;
b) fidélité au binaire historique 63a15406…a0c9 : identité binaire
   si possible, sinon config octet pour octet (6cb0aed8…1ddb),
   readelf, symboles, chaînes de version, écart d'horodatage isolé
   et prouvé ; un écart de taille < 1 % est un indice, pas une
   preuve ;
c) équivalence fonctionnelle : protocole seulement, aucune
   revendication avant validation matérielle séparée.
Toolchain NDK 27.0.12077973 épinglée et intégrité revérifiée avant
build ; dépendances de compilation épinglées dans le manifeste ;
aucune modification implicite du système hôte de Rom (pas
d'installation silencieuse : prérequis listés, accord avant tout
changement). Artefacts bruts et normalisés, provenance.json complets
des deux builds, rapport mis à jour sur la même branche.
Décision finale à Rom.
```
