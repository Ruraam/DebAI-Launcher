Rom autorise explicitement l'installation de l'APK de qualification
étape 5 et le déroulement de la checklist matérielle, dans cet ordre
et avec ces gardes-fous.

APK autorisé, et lui seul : probe-k3.apk, 65 867 637 octets,
SHA-256 50d989c4953445dc3a6c90b0e89823470d9f0b6d135c589a40b559e6d3c50df0,
applicationId dev.debailauncher,
signé avec le keystore debug persistant, mise à jour par-dessus sans
désinstallation. Vérifie le SHA-256 avant installation ; si l'APK a
changé, arrêt et rapport, pas d'installation d'un autre binaire.
Retour arrière connu : APK précédent 124ae279… ou version actuelle
de Rom, à garder sous la main avant de commencer.

Checklist, chaque étape avec sortie brute, arrêt immédiat et rapport
si une garde casse :
1. Mise à jour de l'APK, puis démarrage : le launcher repart sur
   PRoot par défaut, sessions OpenCode de Rom retrouvées intactes.
   Si ce point échoue, on s'arrête là, retour arrière, rapport.
2. Démarrage UML manuel, SECCOMP, nproc=4 lu dans l'invité, valeurs
   effectives journalisées conformes au réglage. Bascule 1/2/4 vCPU
   au prochain démarrage, ptrace plafonné à 1 avec avertissement.
3. RAM 2 et 4 Gio dans les deux sens, persistance des marqueurs
   disque entre cycles.
4. Gestionnaire de fichiers, puis cycle ULPM/LPK rootless depuis
   l'APK installée : install, run, remove, code de sortie propagé.
5. Arrêt propre, ext4 valide, retour PRoot, sessions toujours là.
6. Incident sur copie isolée uniquement, jamais sur le disque
   original : arrêt non confirmé ou crash simulé, redémarrage sur
   PRoot, aucun retour automatique à UML, pas de boucle de
   redémarrage, démarrage UML manuel ensuite.

Périmètre : aucune fusion, aucune publication, PR #8 reste en draft,
disque original et sessions PRoot intacts. La porte 0 ne sera
déclarée franchie que sur le rapport complet, pas avant.
Rapport avec sorties brutes, écarts et limites honnêtes, mise à jour
de BACKEND19.md.
