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

Suite, sur l'APK `b737503b` : le même type de crash subsistait à un autre
endroit, `ShellGuestFiles.existing` levant `IOException: UML stopping`
depuis un `LaunchedEffect` qui rafraîchissait le catalogue du tiroir pendant
l'arrêt. `LinuxAppCatalog` garde désormais sa liste précédente quand le
backend échoue, et le chargement des icônes ne peut plus tuer l'UI
(`dbb23f85`). Aucune trace ne permet de corréler la taille de RAM au crash :
les deux sens de changement (4 vers 2 et 2 vers 4) produisent la même
exception, et l'app ne journalise ni `mem=` ni la préférence. Le changement
de RAM n'est donc pas la cause démontrée.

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

## Lot 3 - audit de performances UML

Même banc dans la session PRoot et dans le guest UML (copie isolée, 2 Gio,
64 Mio de données, même image de test) :

| Mesure | PRoot | Guest UML | Rapport |
|---|---|---|---|
| CPU, sha256 de 64 Mio | 320 ms | 740 ms | 2,3x |
| 100 fork+exec | 1254 ms | 4183 ms | 3,3x |
| Écriture 64 Mio, fsync | 323 ms | 790 ms | 2,4x |
| Lecture 64 Mio | 64 ms | 90 ms | 1,4x |
| Réseau DNS/connexion/total | 0,16/0,26/0,55 s | 0,21/0,25/0,47 s | équivalent |

Le coût dominant est la création de processus (12,5 ms à 41,8 ms par
fork+exec), puis le CPU (un seul vCPU, UML interprété sur ARM64). Le réseau
n'est pas en cause. Ces surcoûts viennent du noyau UML : aucun correctif de
code ne les démontre sans changer le noyau ou le chantier multicœur, hors
périmètre.

Démarrage d'OpenCode : il n'est pas installé dans l'image de test. Les
facteurs mesurés (3,3x sur les forks, 2,3x sur le CPU) expliquent un
démarrage lent, mais « Restarting service… » demande les journaux
d'OpenCode sur le disque réel du propriétaire. Aucune correction à
l'aveugle.

Widgets : les commandes périodiques sont dédupliquées à une seconde et
coûtent au pire un processus invité toutes les 5 s, sous 1 % d'un vCPU.
Aucun surcoût démontré.

Aucun correctif de code n'est justifié par ces mesures.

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
