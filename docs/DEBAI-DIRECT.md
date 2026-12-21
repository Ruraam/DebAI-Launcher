# DebAI Direct

Un APK autonome qui démarre directement dans la Debian UML, sans launcher :
terminal natif plein écran, disque propre à l'app, service au premier plan.
Aucun PRoot, aucun Wayland, aucun widget, aucune voix, aucun thème.

Ce lot livre l'APK de qualification et le protocole matériel. Il n'installe
rien sur le S24+ : Rom autorise l'installation et la validation séparément.

La séquence de l'étape 5 n'est pas close ici : le rapport matériel complet en
6 étapes n'a pas été livré dans cet environnement, et je ne le déclare pas
terminé par absence de trace. Il reste dû. Aucune installation Direct avant
l'arbitrage de Rom.

## Point de départ

- Dépôt `Ruraam/DebAI-Launcher`, branche `feat/linux-runtime-experimental`.
- Tête au moment du départ : `c9689f45` (`Record the qualification APK and its provenance`),
  identique à la tête de référence connue. Rien à signaler sur les gardes
  PRoot, le repli ptrace ou le disque avant ce lot.
- Branche du lot : `feat/debai-direct`, créée depuis cette tête.

## D1 - Flavor et manifeste

Le flavor `direct` vit dans le même module `app`, dans la même dimension que
`foss` et `play` :

| Réglage | Launcher (`foss`, `play`) | Direct (`direct`) |
|---|---|---|
| applicationId | `dev.debailauncher` | `dev.debailauncher.direct` |
| versionName | `1.22.0` | `1.22.0-direct` |
| catégorie HOME | oui | **non** |
| activité principale | `MainActivity` (+ HOME) | `DirectActivity` (+ LAUNCHER seulement) |
| service au premier plan | `LinuxService` | `DirectService` |

Le manifeste direct remplace entièrement l'élément `<application>` : aucune
activité, aucun alias, aucun widget, aucun service Wayland ou de notification,
aucun provider du launcher. Les seules composantes de l'APK direct sont
`DirectActivity` et `DirectService`.

Permissions présentes dans l'APK direct et leur justification :

| Permission | Raison |
|---|---|
| `INTERNET` | téléchargement signé du disque Debian et réseau de l'invité |
| `ACCESS_NETWORK_STATE` | lire les serveurs DNS du réseau actif pour les passer à l'invité |
| `FOREGROUND_SERVICE` | garder la session UML vivante en arrière-plan |
| `FOREGROUND_SERVICE_SPECIAL_USE` | type du service de session |
| `POST_NOTIFICATIONS` | notification avec l'action « Arrêter Debian » |
| `dev.debailauncher.direct.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | permission signature générée par `androidx.core` pour ses receivers non exportés ; elle n'est jamais accordée à l'utilisateur |

Toutes les autres permissions du manifeste principal (stockage, micro, localisation,
calendrier, contacts, téléphone, Bluetooth, suppression de paquets) sont retirées
par `tools:node="remove"` et leur absence est vérifiée sur l'APK construit.

Le flavor launcher reste inchangé : le manifeste fusionné `fossDebug` est
identique octet pour octet à celui de `c9689f45` (diff vide), et les compteurs
de tests sont les mêmes (voir D4).

## D2 - Point d'entrée direct

`DirectRuntime` ne construit jamais `Runtime`. Il n'initialise que :

- `UmlRuntime` (noyau K3-4, mémoire, vCPU, SECCOMP) ;
- `UmlDisk` et son disque privé ;
- le DNS lu depuis `ConnectivityManager` ;
- le terminal natif (`NativeTerminalView` + `BackendTerminalSession`) ;
- `DirectService` (service au premier plan).

Le journal de démarrage écrit et affiche :

```
startup components=uml,disk,dns,terminal,foreground-service launcher=false widgets=false voice=false themes=false wayland=false proot=false
```

`App.onCreate` ne charge plus le noyau de rendu des widgets dans le flavor
direct (`BuildConfig.FLAVOR != "direct"`). `Runtime`, `Proot`, `WaylandServer`,
`WidgetEngine`, `ThemeStore`, `VoiceSession` et `StyleStore` ne sont ni
construits ni touchés par le code direct.

Preuves :

- test `DirectIsolationTest` : échoue si un source de `app/src/direct` nomme
  `Runtime`, `Proot`, `WaylandServer`, `WidgetEngine`, `ThemeStore`,
  `VoiceSession`, `StyleStore`, `AndroidAppCatalog`, `TerminalWindows`,
  `LinuxService` ou le chemin `uml-probe` ;
- le même test vérifie la ligne de journal ci-dessus ;
- `DirectActivity` n'hérite pas de `InstantActivity` (qui expose `Runtime`) et
  n'accède jamais à `App.runtime`.

Le manifeste direct fournit un `LauncherUpdates` sans effet : les classes du
launcher restent compilées dans l'APK (voir D4) et `Runtime.kt` nomme cette
classe de flavor. Le point d'entrée direct ne l'instancie jamais.

## D3 - Démarrage, terminal, arrêt, reprise

### Défauts

| Réglage | Valeur |
|---|---|
| Noyau | K3-4 (K3 SMP, SECCOMP, PREEMPT_VOLUNTARY, HZ=100) |
| vCPU | 4 (`ncpus=4`) |
| Mode utilisateur | SECCOMP (`seccomp=on`), pas de mode ptrace |
| RAM | 4096 MiB |

Les réglages ne changent qu'au démarrage suivant. Aucun repli silencieux :
après le démarrage, l'app lit dans l'invité `nproc`, `MemTotal`, le mode
utilisateur effectif et `uname`, et refuse la session si le vCPU demandé, la
RAM (à 10 % près) ou SECCOMP ne correspondent pas. L'écran d'erreur montre le
journal.

Prouvé sans matériel : la ligne de commande noyau construite est journalisée
avec les valeurs exactes (`mem=…M ncpus=… seccomp=on`), et
`directEffectiveProblem` est testé : une sortie invitée en mode PTRACE, avec
1 vCPU ou avec une RAM inférieure à 90 % de la demande est refusée
(`DirectPolicyTest`). Ce qui attend le matériel : la sortie réelle de
`dmesg` et de `/proc/meminfo` sur le S24+.

### Disque

- Répertoire privé : `filesDir/direct/uml` ; rien n'est lu, migré ou partagé
  avec `filesDir/uml-probe` du launcher.
- Premier lancement : le disque ext4 Debian est installé par le mécanisme
  existant `UmlDisk` (image signée ECDSA, manifeste vérifié, SHA-256 vérifié),
  avec progression et reprise du fichier `.part` après échec.
- Taille par défaut : celle du disque UML actuel du launcher, **1024 MiB**
  (`scripts/build-uml-image.sh`, `truncate -s 1024M`). Le rootfs PRoot du
  launcher, lui, n'a pas de taille fixe : c'est un répertoire. Le seul disque
  de taille fixe est l'image UML ; il n'y a donc pas d'autre « taille par
  défaut du launcher » à reprendre, et je n'en ai pas inventé.
- Au premier boot, l'utilisateur obtient cette image ext4 de 1 Gio, avec son
  contenu Debian déjà installé. L'espace libre réel est celui qu'ext4
  rapporte (`ext4Usage`) et que les réglages affichent (total / utilisé). Il
  n'y a **aucun agrandissement automatique** : la croissance est un réglage
  manuel, proposé seulement Debian arrêtée.
- Rôle exact de `UmlGrowth` hors ligne : il démarre une fois le disque arrêté
  en maintenance, vérifie l'ext4, installe `e2fsprogs` dans une copie si
  besoin, copie le disque en sparse vers un fichier plus grand, redimensionne
  la copie via `/dev/ubdb`, vérifie l'ext4, garde une sauvegarde SHA-256 de
  l'original puis remplace atomiquement. Les choix vont de 2 à 64 Gio ; le
  panneau direct propose la prochaine taille disponible.

### Contenu invité réellement préinstallé

L'image UML est construite par `scripts/build-debian-rootfs.sh` puis
`scripts/build-uml-image.sh` : Debian 13 trixie arm64 de base, les paquets du
script (foot, btop, fastfetch, neovim, git, curl, jq, tmux, etc.),
`debai-uml-supervisor` 0.1.10 et `debai-uml-init` 0.1.1.

Pas de Debup, pas d'ULPM, pas de catalogue d'agents, pas d'application
graphique ajoutée par ce lot. Rien n'a été ajouté au contenu invité.

### Écran de démarrage

Il affiche le noyau (K3-4), la RAM et les vCPU configurés, le mode SECCOMP, la
taille et l'état du disque, la progression d'installation, puis la ligne
« effectif dans l'invité » (`nproc`, `MemTotal`, mode, `uname`) une fois le
démarrage réussi. Le journal reste consultable en cas d'échec.

### Session terminal

Même modèle que la session UML du launcher : un pty du superviseur via
`BackendTerminalSession`, avec le script de session invité existant. Le modèle
utilisateur de l'invité (root) n'est pas changé dans ce lot.

### Réglages

RAM 2/4 GiB, vCPU 1/2/4, arrêt propre, redémarrage, agrandissement du disque,
état actif/configuration et journal.

### Service, notification, retour

- Service au premier plan pendant tout le démarrage et la session.
- Notification avec l'action « Arrêter Debian », qui demande l'arrêt propre.
- Retour Android : réduit l'app (`moveTaskToBack`) au lieu de tuer Debian ;
  dans les réglages, le journal ou la confirmation de réinitialisation, il
  revient à l'écran précédent.

### Arrêt et reprise

Les deux chemins d'arrêt appellent la même chose : la notification envoie
`ACTION_STOP` à `DirectService`, qui appelle `DirectRuntime.requestStop()` ;
le bouton des réglages appelle aussi `requestStop()`. Le runtime ferme alors
le pty, demande l'arrêt du superviseur, exécute `uml-shutdown.pl` (ou le
script de secours), attend la sortie du processus, puis valide l'ext4.

Le bouton retour passe par `BackHandler` : dans le journal, la confirmation
de réinitialisation ou les réglages il revient à l'écran précédent ; ailleurs
il fait `moveTaskToBack`, jamais un `finish()` qui tuerait Debian.

L'arrêt est déclaré propre seulement si le superviseur accuse l'arrêt, que
l'invité s'est éteint (`exit 0`, tâches drainées, racine remise en lecture
seule) et que l'ext4 est propre. Un marqueur persistant (« running ») reste
posé tant que ce n'est pas vérifié : au lancement suivant, l'écran de reprise
propose démarrer quand même, voir le journal ou réinitialiser, et ne démarre
jamais tout seul.

Prouvé sans matériel : la décision de lancement (`directLaunch`) est testée
pour arrêt non propre, journal ext4 à rejouer, disque absent et disque
illisible ; `validateUmlDisk` et la reprise du disque ont leurs tests
existants (`UmlDiskTest`). Ce qui attend le matériel : les durées réelles
d'arrêt par notification et par réglages, et la vraie sortie du processus UML.

## D4 - APK de qualification

Construit dans cet environnement avec :

```sh
ANDROID_HOME=/opt/android-sdk ./gradlew -Pandroid.aapt2FromMavenOverride=/tmp/bin/aapt2 \
  :app:assembleDirectDebug
```

| Artefact | Taille | SHA-256 |
|---|---|---|
| `app-direct-debug.apk` | **64 472 015 octets** | `ba329324a9dd59bd6349631f4187068bcebceb6d44708c430efea69d4658d1b2` |
| `app-foss-debug.apk` (même arbre, mêmes entrées natives) | 64 236 958 octets | `517ce7333f35be5d0cc9f1d4d48c6f9b002ec29ee4e7056a2886f474b6612d21` |

L'APK direct est **235 057 octets plus gros** (+0,37 %) que l'APK launcher :
le retrait des composantes du manifeste ne retire ni code ni ressources. Tout
le code du launcher reste embarqué mais désactivé (seule `DirectActivity` est
lancée), plus les ressources directes. Aucune baisse de taille n'est
revendiquée.

Manifeste de l'artefact direct (`aapt2 dump`) :

- `package: name='dev.debailauncher.direct' versionCode='62' versionName='1.22.0-direct'` ;
- permissions : `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`,
  `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`,
  `dev.debailauncher.direct.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` ;
- une seule activité lançable : `dev.omalauncher.direct.DirectActivity` ;
- **zéro** occurrence de `android.intent.category.HOME` dans l'APK.

Signature : clé debug locale `d4468b8f…b971395`. Le keystore debug persistant
des APK de test précédentes (certificat `3a5ebf4c…`) est un secret CI absent de
cet environnement : cet APK ne s'installera pas par-dessus l'APK de test
précédente sans désinstallation, ou doit être resigné avec la clé persistante
avant l'installation.

L'APK embarque les morceaux UML du probe K3 (libuml, libumlstub, libumlrun,
libumnet, libumpasst, supervisor.deb, init.deb) et `libterminal` construit
avec libghostty-vt.

### Checklist matérielle (après autorisation de Rom)

| # | Étape | Attendu |
|---|---|---|
| 1 | Sauvegarde du téléphone ; noter l'état de la session PRoot du launcher | launcher intact |
| 2 | Installer l'APK direct (applicationId `dev.debailauncher.direct`) | deux icônes, deux apps |
| 3 | Ouvrir le launcher, vérifier PRoot et une session | inchangé |
| 4 | Ouvrir DebAI Direct, premier lancement | progression du disque, reprise possible après échec |
| 5 | Écran de démarrage | K3-4, 4096 MiB, 4 vCPU, SECCOMP |
| 6 | Arriver au shell | terminal interactif |
| 7 | Dans l'invité : `nproc`, `MemTotal`, `uname -a`, mode utilisateur de `dmesg` | 4, ≈ 4 Gio, noyau K3, SECCOMP |
| 8 | `apt update` et `dpkg -l debai-uml-supervisor debai-uml-init` | fonctionne, paquets présents |
| 9 | Créer un fichier, arrêt propre par les réglages, redémarrer | fichier conservé |
| 10 | Arrêt par la notification, puis par les réglages | durées notées, ext4 propre, aucun processus UML |
| 11 | Arrêt non propre simulé (`am force-stop`), rouvrir | écran de reprise, aucun démarrage automatique |
| 12 | « Démarrer quand même », puis réinitialisation | journal rejoué, réinstallation propre |

Aucun résultat matériel n'est affirmé avant cette table.

## Vérifications locales (21 décembre 2026)

- `:owl:test` : 266 tests, 0 échec, 0 sauté.
- `:app:testFossDebugUnitTest` : 808 tests, 1 à 2 échecs selon
  l'ordonnancement, 1 sauté. L'échec constant est
  `WebSocketConnectTest.fallsBackQuickly` : dans cet environnement, la
  connexion vers 192.0.2.1 reste bloquée au lieu d'être refusée. Il échoue de
  la même façon sur `c9689f45`. `TerminalSessionTest.typesAndPressesKeys`
  échoue parfois sous la charge de la suite complète (2 échecs sur le run de
  référence) et passe quand on le relance seul.
- `:app:testDirectDebugUnitTest` : 812 tests, 2 échecs (les deux précédents),
  1 sauté.
- `:app:lintDirectDebug`, `:app:lintFossDebug`, `:app:lintPlayDebug` : verts.
- `scripts/test-uml-supervisor.py` : vert.
- Manifeste fusionné `fossDebug` : diff vide avec `c9689f45`.
- La CI GitHub distante n'a pas été lancée.

## Limites de ce lot

- Rien n'a été installé ni validé sur le S24+ : tout le matériel reste à faire.
- L'APK n'est pas signé avec la clé persistante des APK de test précédentes.
- L'APK a été assemblé dans cet environnement avec des entrées reconstituées :
  SDK Android téléchargé, `aapt2` x86_64 exécuté sous qemu, morceaux UML du
  probe K3, et un AAR sherpa de compilation (classes factices, bibliothèques
  natives du probe) car la vraie AAR ne se construit pas ici. Le direct
  n'utilise pas la voix ; un build CI avec la vraie AAR reste la référence.
- L'APK direct contient encore tout le code du launcher ; seule l'entrée
  (manifeste + activité) est directe. L'extraction en module partagé est hors
  périmètre.
- Le disque UML est l'image ext4 signée existante (1024 MiB), pas un disque
  fabriqué sur le téléphone : l'installation est celle du bootstrap UML actuel
  (`UmlDisk`), pas celle du bootstrap PRoot en répertoire.
- Pas de Debup ni d'ULPM dans l'image invitée actuelle ; ils ne sont pas
  ajoutés.
- L'agrandissement du disque réutilise le mécanisme du probe (démarrage de
  maintenance hors ligne) ; il n'a pas été rejoué sur l'appareil.
- La CI GitHub distante n'a pas été lancée depuis ce lot ; les équivalents
  locaux sont dans le rapport de session.
