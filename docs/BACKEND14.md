# Backend14 — exploitation de Debian UML

## Clôture et validation matérielle par l’utilisateur

**Backend14 (`3df86bf2`) devient la référence expérimentale sur Galaxy S24+
dans le périmètre testé.** PRoot reste le moteur stable par défaut.

Le rootfs Debian initial ne contenait pas `e2fsprogs`. L’utilisateur a
installé manuellement la version `1.47.2-3+b12` avec `apt install e2fsprogs`,
puis agrandi le disque ext4 de 1 à 2 Gio. Le paquet et les modifications
de permissions ont persisté. Après redémarrage, Ghostty fonctionne,
`dpkg --audit` ne signale aucune anomalie et `dbp doctor` réussit ses
huit contrôles.

**Fichier témoin absent.** Sa création préalable reste à confirmer.
Ce constat ne permet de conclure ni à sa persistance ni à sa perte.

Pendant l’installation, le déclencheur `mandb` a signalé des erreurs de
permissions. Le cache `/var/cache/man` appartenait à `root:root`. Après
la correction manuelle `chown -R man:man /var/cache/man`, `mandb` a indexé
1 622 pages de manuel. L’origine des propriétaires incorrects reste à établir.

L’utilisateur a relevé la séquence d’arrêt suivante.

```text
UML_BACKEND_STOP_OK
UML_SUPERVISOR_REAPED
UML_TASKS_DRAINED
UML_READ_ONLY
Ext4State(valid=true, needsRecovery=false)
UML_BACKEND_POWERDOWN_OK
EXIT=0
```

Les sections suivantes conservent les essais antérieurs sur copies.
Les [priorités de Backend15](RUNTIME-ROADMAP.md) restent à réaliser.

## Référence et portée

L’utilisateur a validé Backend13 (e267f804) sur le Galaxy S24+ dans Ghostty.
Debian 13.8 ARM64, glibc 2.41 et Linux UML 7.2.0-rc4 fonctionnent sans
root Android ni PRoot dans UML. Deux terminaux partageaient le même
`boot_id`, avec `/dev/pts/0` et `/dev/pts/1`. Installation automatique de
debai-uml-init 0.1.0 et debai-uml-supervisor 0.1.6, périphériques standard,
substitution de processus Bash, Fastfetch, APT, HTTPS, DNS IPv4 et Debup
validés. Les huit contrôles de `dbp doctor` étaient verts. La mesure de
26,92 Mio concerne la vue interne Debian à cet instant.

Backend14 laisse PRoot par défaut. Le démarrage expérimental reste manuel
dans les paramètres Linux. Le Runtime du launcher possède un UmlRuntime
commun aux fenêtres Ghostty. Les états Idle, Starting, Ready et Stopping
empêchent une deuxième publication et retirent les sessions de la sélection
pendant l’arrêt. Seul un shell interactif sans agent ni commande est routé
vers le client prêt. Fermer une fenêtre libère son PTY. L’arrêt du système
reste indépendant. La sonde conserve le lancement du noyau, les transferts
et le suivi du processus. Le redémarrage après destruction du processus
Android et le démarrage automatique à la demande restent à faire.

## Mesures et tests sur le S24+ SM-S926B

Tests ADB sur des copies privées du disque arrêté, avec les binaires Android
de Backend13, le protocole série et le superviseur 0.1.7. Le banc envoie les
trames du superviseur et lit les réponses. La validation ultérieure de Ghostty après
redémarrage est consignée en tête de ce document.

- Trois cycles hors ligne sans route invitée, deux PTY simultanés, fermeture
  du premier puis ouverture d’un troisième dans le même boot. Chaque cycle
  a conservé le fichier du HOME, la configuration et les paquets. Le boot
  suivant a reçu un nouvel identifiant.
- Le test de référence a reproduit un Ctrl+C ignoré pendant `sleep 30`.
  La commande de fond du superviseur transmettait des signaux ignorés aux
  enfants. La version 0.1.7 restaure leurs dispositions et leur masque.
  Ctrl+C, Ctrl+U, `top` suivi de q et le passage de 32×90 à 36×102 ont réussi.
  Le pilote PTY transmet SIGWINCH au groupe de premier plan.
- Avec deux shells ouverts, quit, bye, wait du superviseur, récolte par
  PID 1, sync, remontage en lecture seule et extinction réussis. Chaque
  superbloc examiné avait l’état valide 1 et le bit RECOVER à zéro.
  Le filtre de shutdown.pl exclut PID 1, les zombies et les tâches portant
  PF_KTHREAD. Les traces montrent UML_TASKS_DRAINED et UML_READ_ONLY.
- Sur une autre copie, SIGKILL ciblé sur le noyau UML depuis Android après
  sync, vérification de RECOVER=4, redémarrage avec récupération du journal,
  nouveau cycle complet puis RECOVER=0. Cela couvre la perte abrupte du
  noyau. La destruction du launcher par le gestionnaire mémoire Android
  et la durabilité des écritures non synchronisées restent hors garantie.
- Après agrandissement, résolution IPv4, HTTPS vers deb.debian.org, paquet
  e2fsprogs installé par APT, contrôle des périphériques, Bash et
  `dbp doctor` 8/8. IPv6 reste facultatif.

### Mémoire

Mesure ponctuelle avec deux shells après fermeture de top, par
`adb shell dumpsys meminfo PID`, champ TOTAL PSS en Kio, une fois par PID.
Ne pas additionner RSS et PSS. La mesure couvre les processus du runtime
hors interface du launcher, cache du noyau Android et mémoire GPU.

| Groupe Android | PSS en Kio |
|---|---:|
| libuml.so | 52 839 |
| Quatre uml-userspace | 5 628 |
| libumlrun.so | 520 |
| Deux processus passt | 23 108 |
| Total | 82 095 (80,17 Mio) |

Le superviseur Perl affichait 9 152 Kio RSS et 4 896 Kio RssAnon dans
Debian. Il utilise la mémoire déjà comptabilisée côté hôte. Ces chiffres
ne s’ajoutent donc pas au total. Le journal de l’application distingue
désormais les PSS inaccessibles, notamment passt, du total lisible.
Il faut utiliser ADB pour compléter la mesure si Android limite /proc.

## Stockage

Dans Debian existant, vérifier `command -v e2fsck` et `command -v resize2fs`.
Si nécessaire, installer le paquet officiel par `apt install e2fsprogs`
avant l’arrêt. La recette des nouvelles images le prévoit. Dans les
paramètres expérimentaux UML, arrêter proprement Debian, sélectionner la
capacité en touchant le sélecteur (2, 4, 8 ou 16 Gio, uniquement au-dessus
de la taille actuelle), puis confirmer explicitement l’agrandissement.
Aucune opération automatique lors de la mise à jour.

1. Le verrou de Debian couvre démarrage, installation et maintenance.
   Un contrôle supplémentaire des lignes de commande visibles dans /proc
   refuse un noyau encore associé au disque. Vérifier l’état propre ext4
   et exiger l’espace libre pour la cible, la sauvegarde et 256 Mio.
2. Copier en sautant les blocs nuls. Le noyau de maintenance démarre
   la source en ubd0r, ro, rootflags=noload. Seule la copie ubd1 est
   modifiable. Aucun réseau ni service Android privilégié requis.
3. Vérifier la copie démontée avec e2fsck -fn puis -fp, exécuter resize2fs,
   synchroniser et refaire e2fsck -fn. Exiger les marqueurs de réussite,
   l’extinction, le code zéro, la nouvelle taille ext4 et un superbloc propre.
4. Sauvegarder la source sous debian13.before-TAILLE-IDENTIFIANT.ext4 dans
   son répertoire. Comparer les SHA-256, synchroniser puis remplacer le
   fichier actif par renommage atomique sur le même système de fichiers.
   Le fichier de version reste en place. Android a refusé la création d’un
   lien physique sur le S24+, ce qui motive la sauvegarde indépendante.

En cas d’interruption avant le renommage, l’original reste actif. Un fichier
debian13.growing résiduel bloque une nouvelle tentative. Arrêter UML, vérifier
l’absence de processus propriétaire et mettre le résidu de côté hors ligne.
Ne jamais le monter automatiquement. Une sauvegarde incomplète peut également
subsister après une coupure pendant sa copie. Vérifier les fichiers hors ligne
avant toute restauration. Après le renommage, conserver la sauvegarde et
vérifier le nouveau disque avec `df -h /`, `dpkg --audit` et les fichiers
attendus. Si une restauration est requise, préserver le nouveau disque,
vérifier la sauvegarde démontée avec e2fsck -fn puis restaurer une copie
par renommage atomique sous le même verrou. Pas de restauration automatique.

Essais matériels sur copies uniquement, 1 → 2 Gio puis 1 → 4 Gio sur une
autre copie. Le premier essai sans e2fsprogs a échoué sans publication.
Le contrôle en lecture seule seul ne mettait pas à jour la date de
vérification exigée par resize2fs. La passe -fp porte exclusivement sur
la copie. Sur 4 Gio, 1 082 520 Kio alloués physiquement avant redémarrage.
Le taux de remplissage est passé de 89 % à 22 % selon df. Les contrôles
JVM couvrent aussi le refus d’une taille incorrecte, le verrou concurrent,
le résidu après interruption et la conservation de la sauvegarde. Le code Kotlin de stockage a aussi été compilé en DEX et exécuté sous
ART via run-as sur le S24+. Un drapeau O_DIRECTORY indisponible a interrompu
le premier essai avant publication en laissant la source intacte. Après
correction, le parcours 1 → 2 Gio a validé le verrou, les deux fsync de
répertoire, le SHA-256, le remplacement atomique et les permissions 0600
de la sauvegarde et de la cible. L’utilisateur a depuis confirmé
l’agrandissement de 1 à 2 Gio sur son installation.

## Distribution et prochaines étapes

- Conserver les deux paquets indépendants debai-uml-init 0.1.0 et
  debai-uml-supervisor 0.1.7. Le bootstrap garde ses supports de secours
  dans l’APK pour un premier démarrage hors ligne. Les tests de version
  dpkg conservent les versions supérieures. Protocole v1 et trames
  historiques acceptés. Refuser une version de protocole incompatible
  avant de publier le runtime.
- Préparer un dépôt APT signé avec InRelease, trousseau dédié et Signed-By,
  publications versionnées, tests de compatibilité N et N−1 et rétention
  des versions précédentes. Avant une mise à jour incompatible, arrêter
  le runtime et sauvegarder le disque. Tester le nouveau paquet sur copie.
  Prévoir un retour explicite au paquet compatible ou à la sauvegarde.
  Aucun dépôt ni clé de production créé. Debup reste inchangé.
- Introduire debai-runtime comme métapaquet lorsque les dépendances seront
  stables. Extraire debai-network, puis debai-android-bridge et la gestion
  des services au fil de leur utilisation réelle. Réserver debai-wayland
  à la phase graphique. Garder côté hôte le noyau et les binaires Android.
- Backend15 devra déplacer le lancement à la demande vers Runtime en
  réutilisant UmlDisk.ensureInstalled et la vérification des manifestes.
  Adapter Shell, GuestShell et les tâches suivies à une interface commune
  d’exécution, d’annulation et de flux. Définir un accès aux fichiers
  invité pour les sauvegardes Time Machine et le partage Android. Une
  sauvegarde de disque doit être prise après arrêt ou gel cohérent.
- Reporter les agents dans UML, le compositeur Wayland existant, Zink,
  Mesa, Xclipse, audio, presse-papiers, fichiers avancés, capteurs de
  la version 1.22.0 et resynchronisation upstream. Retirer PRoot seulement
  après parité. Garder le protocole et les composants invités indépendants
  de l’écran du launcher pour une future application Debian plein écran.
  Aucun développement de cette application dans Backend14.

## Audit agents et mise

Runtime.terminal ouvre TerminalWindows pour le terminal intégré. Les agents
et commandes nommées conservent TerminalSession.guest et LinuxEngine.ptyCommand.
Proot.kt construit le chargeur natif, les variables PROOT_LOADER,
PROOT_TMP_DIR et PROOT_L2S_DIR et la correspondance hostFile/guestPath.
LinuxEngine.process alimente Shell et GuestShell. Le client UML dispose
déjà de exec avec cwd et environnement et de PTY indépendants.

Agents.kt définit AGENTS, agentInvocation et les installations, y compris
les installateurs propres à certains agents. Les vérifications lisent
proot.home/.local/bin/mise, .local/share/mise/shims et les sentinelles
des installateurs. Le choix est conservé dans proot.launcherConfig/agent.
Les entrées desktop passent par proot.applications, les tâches par
proot.trackedJob et la configuration système Codex par proot.rootfs.
Le HOME invité est /root, les deux répertoires de binaires et shims sont
dans PATH, XDG_RUNTIME_DIR vaut /run/user/0. Ces chemins ne rendent pas les
fichiers du disque ext4 accessibles comme fichiers Android.

Conserver les profils et authentifications dans leur environnement d’origine.
Prévoir des opérations invitées de lecture, existence et installation sous
le même contrat, avec migration explicite et réversible des seuls fichiers
autorisés. Ne pas journaliser de jetons. Ne pas transposer automatiquement
les réglages Codex spécifiques à PRoot.

La [documentation de mise](https://mise.jdx.dev/installing-mise.html)
décrit un dépôt APT via extrepo pour Debian. Valider sur ARM64 la provenance,
la version et l’emplacement réel du binaire en environnement de test. Vérifier
la coexistence avec ~/.local/bin/mise, les shims, la configuration globale
.config/mise/config.toml et les paquets Node avant tout changement. Éviter
de gérer le même binaire avec APT et mise self-update. Aucun changement de
l’intégration actuelle ni des agents.
