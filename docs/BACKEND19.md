# Backend19 — infrastructure Debian/UML native

## Objectif

Retirer progressivement les mécanismes hérités d'Arch et de PRoot, en gardant
Debian/UML comme environnement natif. PRoot reste l'environnement de
développement tant que UML ne peut pas le remplacer intégralement.

## Lot 1 — crash à l'arrêt d'UML et au changement de backend

Cause démontrée, relevée dans logcat sur le S24+ :

```
FATAL EXCEPTION: main
java.lang.IllegalStateException: UML stopping
    at dev.omalauncher.linux.UmlRuntime.request(UmlRuntime.kt:43)
    at dev.omalauncher.linux.UmlRuntime.terminal(UmlRuntime.kt:59)
    at dev.omalauncher.Runtime$umlCommands$1$1(Runtime.kt:252)
```

Une commande UML demandée pendant l'arrêt (par exemple une liste de
fichiers, un terminal ou une action de widget relancées par une
`LaunchedEffect` Compose) touchait `check(phase == Starting || Ready)` dans
`UmlRuntime.request`, et l'exception remontait non attrapée dans le
dispatcher Android de l'UI : le launcher était tué.

Contournement du propriétaire : changer la RAM UML avant l'arrêt évite de
provoquer l'arrêt pendant qu'une commande est en cours. Ce n'est pas un
correctif.

Correctif `0ee4fb86` : `UmlCommands.run` renvoie un `ShellResult` d'erreur
(code 1, message du runtime) quand la connexion échoue ou quand le travail
se termine exceptionnellement, au lieu de propager l'exception.
`CancellationException` continue de remonter pour que l'annulation garde son
sens. Couvert par `LinuxCommandsTest`.

## Lot 2 — gestionnaire de fichiers sous UML

Cause du `/root` et du « Système » vides : l'écran transformait toute erreur
de liste en liste vide (`runCatching { ... }.getOrDefault(emptyList())`),
donc un guest arrêté, un arrêt en cours ou une commande refusée
ressemblaient à un dossier vide.

Correctif : l'écran garde le `Result` de la liste, affiche le message
d'erreur du guest en rouge avec une action « retry », et ne montre plus
jamais une erreur comme un dossier vide. Le titre de la fenêtre distingue
désormais les deux systèmes (« Android · … » pour `phone:`, « linux · … »
pour Debian), sans nouveau repli vers PRoot : `Runtime.guestFiles` choisit
`ShellGuestFiles` dès qu'UML est sélectionné.

Couvert par `ShellGuestFilesTest` (échec de listing portant le message du
guest).

## Lots suivants
- Audit des performances UML/PRoot : LinuxEngine, superviseur, commandes
  concurrentes, E/S, démarrage d'OpenCode (« Restarting service… »).
- btop adapté aux terminaux mobiles, avec une implémentation Debian
  indépendante de PRoot.
- Intégration des configurations mobiles btop et Fastfetch dans les paquets
  système `.deb` existants.

## Contraintes

Noyau UML inchangé, PR #8 en draft, disque Debian et sessions utilisateur
préservés. Les tests sensibles se font sur des copies isolées.
