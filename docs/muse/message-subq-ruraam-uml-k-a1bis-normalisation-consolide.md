# Message consolidé à coller dans la session Kernel — K-A1bis, normalisation

Préparé le 2026-12-22 après la décision de Rom (témoin CI accepté comme
preuve partielle) et son addendum en quatre points. Remplace les deux
messages séparés (message principal + addendum) par un seul envoi autonome.
Rien n'a été transmis par Muse.

```text
SubQ, session Kernel, décision de Rom sur K-A1bis : le témoin CI x86-64 est accepté comme preuve partielle, jamais comme condition de réussite du lot. L'i7-860 reste l'hôte de référence pour les verdicts finaux (a) et (b), en attente d'accès. État de départ : branche feat/k-a1-reproduction, dernier commit rapporté d0391a5, config cible 6cb0aed8… reproduite octet pour octet, stub_exe identique à l'historique, taille et sections exactement celles de la référence 63a15406…, identité binaire avec l'historique non atteinte (.text diffère encore de 353 octets après normalisation, non entièrement attribués).

Suite immédiate, sur feat/k-a1-reproduction :

1. Ajouter -ffile-prefix-map (et -fdebug-prefix-map si nécessaire) à la normalisation pour neutraliser les chemins absolus de build, valeurs documentées et paramétrables, résultats bruts toujours conservés sans écrasement.
2. Vérifier que les options de normalisation couvrent l'ensemble de la chaîne de compilation, y compris les objets UML spécifiques : aucun objet ne doit échapper à -ffile-prefix-map et équivalents, couverture prouvée, pas supposée.
3. Ne jamais supprimer ou forcer artificiellement le Build ID pour obtenir une identité binaire : l'identité doit résulter de la reproductibilité, pas d'un effacement.
4. Relancer la paire de builds normalisés via le témoin CI : comparer SHA-256 entre les deux builds, sections une à une, Build ID compris. Objectif : identité bit à bit entre les deux builds normalisés.
5. Attribuer les 353 octets de différence .text avec l'historique : cause nommée et prouvée, ou écart documenté comme non attribué avec les pistes écartées. Si la différence provient de la normalisation elle-même, le démontrer par désassemblage comparatif et localisation des symboles concernés, pas par hypothèse. Aucune identité avec l'historique revendiquée sans preuve.
6. Conserver les commandes de compilation exactes, les versions exactes des outils et les rapports de comparaison des sections ELF, joints au rapport du lot.
7. Mettre à jour le rapport : verdicts séparés inchangés, (a) et (b) en attente i7-860 avec témoin CI renforcé, (c) protocole seulement, aucune revendication d'équivalence fonctionnelle avant validation matérielle.

Périmètre inchangé : K3-4 uniquement, K5/G2/optimisations/intégration DebAI hors périmètre, aucune fusion sur main, aucun tag ni release sans validation de Rom. Aucune optimisation Ruraam-UML tant que la référence n'est pas solidement établie.
```
