# Backend18 — mise et agents dans le runtime partagé

## Périmètre et audit

Référence installée et confirmée par le propriétaire [Backend17-fix](BACKEND17-FIX.md),
e4af969e. PRoot reste le moteur par défaut. Aucun changement de noyau.

| Point audité | PRoot | Sélection UML |
|---|---|---|
| AgentStore et Bootstrap | lit les shims avec NOFOLLOW_LINKS, le marqueur Hermes et la préférence du HOME Android, écrit les entrées desktop | même classe, inventaire dans le guest avec mise which, marqueur Hermes, préférence Android UML distincte |
| AgentsScreen et Runtime | trackedJob et mutex du store | LinuxCommands, file d'attente et verrou commun avec Apt, mise à jour par agent, inventaire après transaction |
| Paramètres et accueil | liste des programmes du rootfs Android | menu agents à la demande, choix du défaut et entrées du tiroir issues de l'inventaire invité |
| TerminalWindows | TerminalSession et environnement proot | sélection mémorisée à la création de fenêtre, BackendTerminalSession et PTY du superviseur partagé, mêmes commandes et arguments |
| Provisionnement | bwrap de substitution et configuration Codex sans sandbox ni daemon | ces contournements PRoot ne sont pas déployés dans UML |
| SystemUpdates | maintenance globale incluant mise | bilan APT et Debup indépendant, action de mise à jour de chaque agent dans le menu |
| VoiceSession et AgentLink | processus hôte et fichiers Android | pas de transport vocal UML. Ne pas utiliser le lien PRoot comme secours |

Les 21 entrées d'AGENTS restent la source de vérité. Claude Code, OpenCode,
Codex, Grok, GitHub Copilot, Crush, Cursor CLI, Antigravity, Pi, Hermes,
Oh My Pi, Ori, Muse Code, Kimi, Qwen Code, MiniMax Code, Kiro CLI, Kilo,
Devin CLI, Amp et Command Code. Les recettes npm, GitHub, HTTP et les
options de compilation ou de préversion restent attachées au catalogue.
Hermes conserve son installateur indépendant. La présence d'une recette
ne garantit ni la disponibilité ARM64 chez l'éditeur ni le fonctionnement
de la TUI.

## Maintenance et stockage

Le [programme d'installation officiel de mise](https://mise.jdx.dev/getting-started.html)
est téléchargé dans un fichier temporaire avant son exécution. Le HOME est
/root, les configurations et les données XDG restent dans l'ext4. Les shims
et ~/.local/bin sont prioritaires. Les outils npm utilisent npm. Node suit
node@lts lorsque Node ou npm manque. Les outils supplémentaires se gèrent
avec mise dans Ghostty. Les travaux du menu sont bornés par LinuxCommands.
Les outils déjà détectés n'entraînent pas d'installation à l'ouverture.

Le contrôle df estime l'espace libre avant installation. Les tailles réelles
varient selon les versions et les caches. En cas de manque d'espace,
arrêter UML et utiliser la croissance hors ligne existante sur autorisation.
Aucune croissance automatique. Après interruption, vérifier l'inventaire,
le système de fichiers et dpkg --audit avant de reprendre. Une installation
de paquet n'est pas une transaction de remplacement du disque.

## Mémoire du guest

Le gestionnaire Linux propose 256 Mio (défaut), 512 Mio, 1 Gio, 2 Gio ou
4 Gio de mémoire pour le guest UML, conservés dans les préférences `uml`.
Le choix n'est appliqué qu'au démarrage suivant, après un arrêt propre :
il est refusé pendant une session active. La taille par défaut du noyau
reste 256 Mio.

## Stockage du guest

Sous le réglage de mémoire, Paramètres > Linux affiche la capacité du
disque, l'espace utilisé et disponible lus dans le superblock ext4, et
l'espace libre côté Android. Les capacités 2, 4, 8, 16, 32 et 64 Gio ne
sont proposées que si elles agrandissent le disque : aucune réduction.
La croissance exige un disque propre (ext4 sans needsRecovery), ce qui
implique un arrêt propre d'UML, et le verrou `debian13.lock` refuse tout
processus qui utilise encore l'image. L'espace Android est contrôlé avant
la copie. La copie creuse est écrite dans `debian13.growing`, puis le
système de fichiers est vérifié et agrandi hors ligne avec e2fsck -fn,
e2fsck -fp et resize2fs avant un second e2fsck -fn. Une sauvegarde
complète `debian13.before-<taille>-*.ext4` est créée et comparée par
SHA-256 avant le remplacement atomique de l'image. En cas d'échec la copie
est supprimée et l'image d'origine reste intacte ; une interruption est
signalée par la présence de `debian13.growing`. La progression de la
copie s'affiche pendant l'opération. Pour récupérer après un remplacement
inattendu, renommer la sauvegarde vers le nom attendu après avoir arrêté UML.

## Connexion et limites

Les clés API, jetons GitHub et profils restent dans leur environnement.
Aucune copie entre HOME. Ne pas enregistrer de codes, URL de connexion,
jetons ou contenus de session dans les rapports. Le collage manuel utilise
le terminal existant. Préférer un code appareil si le fournisseur le permet.
Le navigateur Android et les callbacks localhost de l'invité ne partagent
pas la même boucle locale. Aucun port public, aucune redirection implicite.
Les scripts d'édition OWL, fichiers Android, voix et intégrations graphiques
nécessitent des ponts distincts. Aucune validation d'authentification ou de
requête IA ne découle d'une commande --version.

## Reprise du 18 décembre sur Galaxy S24+

La référence matérielle reste Backend17-fix `e4af969e`. La PR 8 reste en
brouillon. PRoot conserve ses installations et reste le choix par défaut.
Le banc utilise exclusivement le répertoire privé `cache/b18test`. Le
chemin historique `files/uml-probe/debian13.ext4` est absent. En production
le Runtime résout donc `files/uml-probe/debian13/debian13.ext4`. Ne pas
remplacer ce fichier pour tester une APK. Les identifiants du téléphone
et les empreintes des disques restent dans le rapport local.

### Mémoire

La préférence `uml/memoryMib` vaut 256 par défaut. Le démarrage capture
une valeur indépendante de la sélection observable. Un clic peut préparer
le prochain démarrage sans lancer, arrêter ni modifier un disque. L’alerte
compare le plafond demandé à la mémoire Android disponible au-dessus du
seuil de pression mémoire. La valeur active est la consigne du lancement
en cours. La mémoire utilisable par Linux et la PSS se mesurent séparément.

Mesures sur le banc existant, avant mise à jour des paquets invités.
Les colonnes sont en Kio, sauf la première. La PSS lisible inclut le
noyau, le stub et le relais. La PSS de passt était inaccessible.

| Consigne Mio | MemTotal | PSS noyau | PSS lisible |
|---:|---:|---:|---:|
| 256 | 252832 | 253027 | 257930 |
| 512 | 513696 | 354233 | 360074 |
| 1024 | 1035424 | 893628 | 899490 |
| 2048 | 2078880 | 364428 | 370230 |
| 4096 | 4165792 | 373432 | 379222 |

Le banc à 1 Gio avait déjà exercé Kilo. Les charges diffèrent. UML retire
`mem=` de la ligne exposée dans l’invité. À 1 Gio, le processus Android
indiquait `mem=1024M`. Les cinq lectures de `free -h` et de MemTotal sont
cohérentes avec les consignes. Chaque arrêt a rapporté un superbloc valide
sans récupération requise. Les empreintes du témoin, du statut dpkg et des
sources Debup sont restées identiques pendant ce cycle. Les mises à jour
ultérieures des paquets invités changent normalement le statut dpkg.

### Centre Debup

Sur la copie à 2 Gio, mesures ponctuelles via UmlCommands en millisecondes,
avec transport série et collecte des flux. La commande vide a pris 393 ms.
Aucun octet sur stderr pour les lectures ci-dessous.

| Lecture | ms | octets stdout |
|---|---:|---:|
| dpkg-query -W, contrôle indépendant | 422 | 9386 |
| apt-mark showmanual | 2625 | 1012 |
| dbp --json list | 10165 | 261 |
| état dpkg filtré | 476 | 42616 |
| inventaire groupé | 1238 puis 968 | 43702 |
| empreinte des métadonnées | 600, 690, 302 | 286 |

Le chemin précédent totalisait 13266 ms pour trois appels. Debup vérifie
les versions distantes par dépôt dans sa commande JSON. La liste installée
lit directement les associations locales de /etc/debup/sources.list et
revient au CLI pour un format inconnu. La nouvelle lecture froide demande
deux appels, 1838 ms au premier passage. À chaud, la liste mémorisée dans
l’instance Apt est disponible dès l’entrée dans la vue. Une lecture vérifie
le boot, les fichiers dpkg, APT et Debup. La révision invalide le résultat
après une opération du centre. Le contrôle des modifications du terminal
a lieu lors de la prochaine lecture. Aucun sondage permanent.

Sous PRoot, mesures directes hors Runtime sur un autre inventaire,
23 ms pour dpkg-query, 237 ms pour apt-mark et 15 ms pour awk. Ces
mesures ne permettent pas de calculer un facteur de ralentissement entre
moteurs. Le temps de parsing Kotlin, les recompositions et le délai jusqu’à
la première image Compose restent à instrumenter.

### Agents et retour du navigateur

Le paquet init 0.1.1 est demandé également sur une image existante. Il
active lo avec ip ou ioctl et complète les hôtes sans remplacer un fichier
personnalisé ni suivre un lien symbolique. Le superviseur 0.1.10 expose
xdg-open et x-www-browser via son PATH et définit BROWSER. Une socket Unix
privée transporte les demandes vers le canal du superviseur. Android
réutilise openUrl. Les sorties du terminal sont exclues du journal de sonde.

Le relais prend en charge les redirections HTTP IPv4 locales explicites
avec état unique, port non privilégié et code renvoyé en GET. Il écoute
uniquement sur 127.0.0.1, pendant trois minutes au maximum. Le chemin,
Host et state doivent correspondre. Le code passe sur stdin du processus
invité. Aucun transfert des cookies ou de la réponse du fournisseur.
Une redirection IPv6, un formulaire POST, une URL imbriquée ou un flux
sans état compatible nécessitent une validation distincte. Un code appareil
reste préférable quand il est proposé.

Les versions observées après redémarrage sont mise 2026.12.10, Node
26.15.0, npm 11.21.3, Git 2.47.3 et Kilo 7.9.0. Dans script, timeout
sans --foreground suspendait Kilo en état T. Au premier plan à 2 Gio,
21112 octets et les libellés de connexion, fournisseur et modèle ont été
observés. Ce test n’établit ni la cause unique des anciens échecs du
listener, ni la réussite de l’authentification. Aucun compte transféré.

### Validation du relais sur Android

Le premier essai du superviseur 0.1.9 a expiré sur le trajet Android vers
l’invité. Le superviseur ne référençait pas le descripteur stdin des tâches
sans PTY. L’arrêt a vidé les tâches et remis ext4 en lecture seule avec un
superbloc propre, mais l’acquittement du superviseur manquait. Cet essai
reste un échec. La version 0.1.10 enregistre et libère aussi cette entrée.
Le test scripts/test-uml-supervisor.py couvre le transport correspondant.

Le banc Android a ensuite ouvert le relais avec un état synthétique sur un
port éphémère. Le mauvais état a été rejeté. Le bon état a atteint le
serveur HTTP dans l’invité et le client Android a reçu HTTP 200. Le banc
remplace uniquement le lancement de l’activité navigateur par un signal
de synchronisation. Aucune connexion à un fournisseur n’a été effectuée.
Les tests de deux PTY simultanés, de redimensionnement de 31 × 91 à
38 × 116, d’interruption de sleep par Ctrl+C et de réouverture sous le
même boot_id ont réussi. Après fermeture, lire le résultat de la tâche
terminée car le tampon temporaire est libéré.

À 2 Gio, le PTY du Runtime a émis les libellés de connexion et de modèle
de Kilo après environ 40 secondes, puis 31773 caractères au total à 45 s.
Deux Ctrl+C n’ont pas suffi à constater la sortie dans les cinq secondes.
Le banc a demandé la fermeture de son PTY. Le shim Codex a persisté
après redémarrage, la version 0.178.0 a répondu et le PTY a émis l’écran
de connexion en cinq secondes. Le téléchargement de Codex seul a pris
environ 24 minutes à 143 ko/s. Un délai de banc de sept minutes a interrompu
le premier essai OpenCode 2.6.1 à environ 30 Mo sur 126 Mo. Ces mesures
portent sur les recettes du catalogue exécutées depuis le banc.

### Contrôle du code e554d7dc sur Galaxy S24+

Les workflows [CI](https://github.com/Ruraam/DebAI-Launcher/actions/runs/50334590861),
[guest deb](https://github.com/Ruraam/DebAI-Launcher/actions/runs/50334590900),
[rootfs](https://github.com/Ruraam/DebAI-Launcher/actions/runs/50334582114)
et [APK UML](https://github.com/Ruraam/DebAI-Launcher/actions/runs/50334582127)
ont réussi. Le manifeste et le certificat de l’APK de test concordent
avec l’application installée. Les vérifications locales incluent le
digest de l’archive, apksigner et la comparaison des scripts embarqués.

Le banc app_process a chargé les classes et les paquets invités de cette
APK sans remplacer l’application. La boucle de démarrage provient des
sources du même commit. Le banc utilise les bibliothèques natives déjà
installées. La section .text est identique. Les sections .data, .rodata et
.init.ramfs de libuml.so et l’identifiant de compilation de libterminal.so
diffèrent. La validation après installation Android reste à faire.

Le véritable appel Kotlin Apt.installed() a donné les résultats suivants
à 2 Gio sur les mêmes 105 entrées. Le temps inclut la collecte et le
traitement Kotlin, hors rendu Compose.

| Lecture | Durée | Liste renvoyée |
|---|---:|---|
| Première lecture | 3120 ms | nouvelle |
| Cache valide | 263 ms | même instance |
| Après touch sur les sources Debup du banc | 1057 ms | nouvelle |
| Nouvelle lecture | 288 ms | même instance |

Les deux PTY ont partagé le même boot_id. Le redimensionnement, Ctrl+C
sur sleep et la réouverture ont réussi. L’essai du callback local a de
nouveau rejeté le mauvais état et livré le bon au serveur invité.
OpenCode 2.6.1 a terminé son installation avec la recette existante après
environ 1413 secondes. Son exécutable a répondu après redémarrage et
le PTY a émis le libellé OpenCode après 55 secondes. Le test ne valide
pas un dialogue avec un modèle.
