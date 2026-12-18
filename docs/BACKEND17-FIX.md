# Backend17-fix — centre Debup et mises à jour système

## Reproduction sur Galaxy S24+

Sur Backend17 installé, le propriétaire a installé tree 2.2.1-1 depuis Ghostty,
obtenu 8/8 au diagnostic, 591 entrées et une transaction sans échec.
Ces résultats CLI ne valident pas l'interface.

Reproduction ADB sur une copie de 2 Gio, disque original arrêté.
La sélection UML masque le bloc de mises à jour dans les paramètres.
Le centre affiche « Opérationnel » puis un code 124. Certains compteurs
arrivent tardivement (332 paquets dpkg, 105 installés dans la vue filtrée).
Le journal du runtime confirme la disponibilité du superviseur et du réseau.
Logcat seul ne permet pas d'attribuer le délai à une commande précise.

Sur une autre image de test, les commandes non interactives concurrentes
atteignent 59,7 s pour les statistiques et 65 s pour le diagnostic.
Liste et catalogue dépassent 90 s (124). En série, les mêmes lectures
liste et catalogue terminent en 7,3 et 59,7 s avec le code 0.
L'ancien budget de 60 s pour le catalogue était donc déjà limite à vide.
Les lectures en double et la vérification réseau au chargement ajoutaient
de la contention. Compose assimilait des résultats manquants à une
lecture toujours en cours. Aucun défaut de Debup CLI n'a été établi.

## Correctif e4af969e

- Sérialiser les lectures UML dans Apt, partager la configuration dans
  le centre, lire les compteurs localement et distinguer attente et échec.
  Le menu utilise le dernier bilan disponible. Le catalogue JSON a un délai
  de 300 s et les lectures du tableau de bord un budget de 150 s.
- Supprimer la condition qui excluait UML du bloc des paramètres.
  Runtime sélectionne une instance de SystemUpdates par moteur.
  Les fichiers updates.json et updates-uml.json sont indépendants.
  L'ouverture passive ne lance pas UML. Vérifier utilise le runtime partagé.
- Pour UML, contrôler le code de sortie et le bilan JSON de Debup,
  demander à APT de signaler les erreurs de téléchargement, bloquer
  l'application d'un bilan incomplet et revérifier après mise à jour.
  L'opération protégée utilise dbp -u -y. Mise reste réservé à PRoot.

## Conditions de clôture

Sur copie isolée, vérifier les deux moteurs, le démarrage à la demande,
les compteurs, le catalogue, les recherches et filtres, une installation
et sa suppression, l'historique, le diagnostic et la configuration.
Contrôler la vérification en ligne et hors ligne, l'application des mises
à jour et la séparation des caches. Distinguer une validation des classes
de l'APK sur Android d'un parcours de l'interface installée.

## GitHub Actions sur e4af969e

Trois exécutions réussies le 18 décembre 2026.
[Tests, compilation et lint](https://github.com/Ruraam/DebAI-Launcher/actions/runs/50222927837),
[paquets invités](https://github.com/Ruraam/DebAI-Launcher/actions/runs/50222927896)
et [APK UML](https://github.com/Ruraam/DebAI-Launcher/actions/runs/50222919437).
Ces workflows ne pilotent pas l'interface du S24+.
