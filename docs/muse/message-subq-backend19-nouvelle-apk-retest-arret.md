# Message à SubQ — DebAI-Launcher Backend19 : nouvelle APK et retest d'arrêt

Préparé le 2026-12-20, validé par Rom pour préparation ; transmission à SubQ non confirmée.
Point embarqué à signaler : la journalisation `mem=`/transitions d'état est une recommandation de Muse ajoutée au périmètre ; coller le message tel quel vaut validation de ce point.

```text
Backend19 : on ne clôt pas la validation 0/7 avec l'APK b737503b. La branche feat/linux-runtime-experimental est à 1f8cede3, deux commits après cette APK : dbb23f85 corrige le second site de crash à l'arrêt d'UML (ShellGuestFiles.existing levant IOException: UML stopping depuis le rafraîchissement du catalogue du tiroir ; LinuxAppCatalog garde désormais sa liste précédente et le chargement des icônes ne peut plus tuer l'UI), et 1f8cede3 documente le cas. Le changement de RAM n'est pas la cause démontrée : même exception dans les deux sens (4 vers 2 et 2 vers 4 Gio), et l'app ne journalise ni mem= ni la préférence.

Périmètre strict de ce lot : livrer une nouvelle APK testable et le protocole de retest d'arrêt. Pas de lot 4, pas de modification du noyau UML, pas de changement de rootfs/disque Debian, pas de suppression ni de migration des sessions PRoot, pas de rebase ni de fusion de la PR #8, pas de release publique. Stabilité avant vitesse, comme d'habitude.

1. Point de départ figé
- Pars de feat/linux-runtime-experimental à 1f8cede3 exactement. Si la tête a bougé entre-temps, arrête-toi et rapporte les commits supplémentaires au lieu de les embarquer silencieusement.
- Vérifie et rapporte le diff exact par rapport à b737503b : il ne doit contenir que dbb23f85, 1f8cede3, plus le point 2 ci-dessous.

2. Journalisation minimale de diagnostic (seul ajout de code autorisé)
- Journalise, sans donnée sensible : la RAM demandée (mem= et la préférence lue), et les transitions d'état du backend UML (démarrage, arrêt en cours, arrêté, échec avec le type d'exception).
- Objectif : si le crash réapparaît au retest, on doit pouvoir corréler RAM, état et exception au lieu de deviner. Aucun autre changement de comportement.
- Commit séparé, message explicite.

3. Vérification du correctif dbb23f85
- Le commit ne modifie que LinuxAppCatalog.kt, sans test. Ajoute un test de régression si l'architecture le permet raisonnablement : backend qui échoue pendant rescan() et pendant le chargement des icônes, le catalogue conserve sa liste précédente, aucune exception ne remonte à l'UI. Si un test unitaire exige un refactor disproportionné, dis-le et propose le plus petit test possible au lieu de forcer.
- Point d'attention : les runCatching ajoutés avalent aussi CancellationException, alors que le lot 1 avait justement choisi de la laisser remonter pour préserver le sens de l'annulation. Vérifie ce point, corrige si nécessaire (relancer CancellationException), et rapporte ta conclusion dans les deux cas.

4. Build et livraison de l'APK
- Construis l'APK depuis la tête finale du lot et nomme-la sur le même schéma : DebAI-Launcher-1.22.0-UML-Backend19-exp-<sha-court>.apk.
- Même applicationId et même signature que l'APK b737503b et que la version installée : installable par-dessus, sans désinstallation, sans perte du disque Debian ni des sessions PRoot. Vérifie l'empreinte de signature et rapporte-la en la comparant à celle de b737503b.
- Rapporte : SHA-256 et taille de l'APK, sha exact du commit construit, état exact de chaque CI (ci, guest deb, UML probe APK), nombre de tests exécutés/échoués/sautés. Aucun compteur approximatif.
- Si une CI échoue, rapporte l'échec tel quel avec le lien ; ne contourne pas en livrant une APK locale non vérifiée sans le dire explicitement.

5. Protocole de retest d'arrêt à me retourner avec l'APK
Je ferai l'essai sur le S24+ réel. Prépare le protocole pas à pas, dans cet ordre :
a. Installation par-dessus, puis vérification immédiate : disque Debian et sessions PRoot intacts avant tout démarrage UML.
b. Démarrage UML à 2 Gio, tiroir ouvert jusqu'à catalogue chargé, contrôle rapide gestionnaire de fichiers (/root et Système).
c. Arrêt de Debian avec le tiroir ouvert, en déclenchant si possible un rafraîchissement du catalogue juste avant l'arrêt : le launcher doit rester vivant, le catalogue garder sa liste précédente ou se vider proprement, aucun dialogue de crash.
d. Trois cycles complets démarrage/arrêt à 2 Gio.
e. Un cycle après passage 2 vers 4 Gio, un cycle après retour 4 vers 2 Gio, en suivant le comportement réel de l'interface si le changement exige un redémarrage.
f. Retour PRoot : sessions existantes intactes. Redémarrage UML : persistance des données vérifiée.
g. Pour chaque cycle : réussi/échoué, temps d'arrêt approximatif, réglage RAM. Règle d'arrêt : au premier crash, on s'arrête, on capture les journaux et l'exception exacte, on ne réessaie pas à l'aveugle et on n'efface aucune donnée.
Précise dans le protocole comment je récupère les journaux utiles (commande ou écran exact) sans root.

Rapport attendu : sha de départ et sha final, diff résumé par rapport à b737503b, conclusion sur CancellationException, tests ajoutés et compteurs exacts, CI par CI, APK (nom, taille, SHA-256, empreinte de signature comparée), protocole de retest, limitations restantes. Aucune fusion, aucun rebase de la PR #8 et aucune publication sans ma validation explicite.
```
