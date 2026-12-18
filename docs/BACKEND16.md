# Backend16 — démarrage à la demande

La référence matérielle reste [Backend15](BACKEND15.md), e4cbe65f.
PRoot reste sélectionné par défaut. Dans les réglages expérimentaux UML,
choisir Debian 13 avec un disque installé puis basculer `À la demande · PRoot`
sur `À la demande · UML`. Ouvrir le terminal Ghostty habituel. Le choix persiste
après fermeture du launcher. Aucun noyau ne démarre à la lecture du réglage.
Le bouton Terminal · UML permet toujours un démarrage manuel. Pour revenir
à PRoot, arrêter explicitement UML puis désactiver la sélection automatique.
Les commandes spécialisées, les agents et leurs configurations restent sur
leur chemin existant.

## Cycle de vie

Le Runtime de l’application possède un seul UmlRuntime pour le disque
Debian actuel. Les démarrages manuel et automatique passent par le même
pilote et le même verrou UmlDisk.exclusive, conservé jusqu’à la fin du
processus. Le transfert et l’agrandissement conservent leurs protections.
L’ouverture de la vue des réglages n’est pas nécessaire.

| État | Demande de terminal UML |
|---|---|
| Idle | La première demande réserve le démarrage. |
| Starting | Chaque fenêtre attend le même résultat sans bloquer le fil Android principal. |
| Ready | Après HELLO, configuration réseau locale et PONG, chaque fenêtre ouvre son propre PTY. |
| Stopping | La demande échoue. Rouvrir après la fin de l’arrêt. |
| Error | Une nouvelle demande peut relancer après libération du verrou. |

Annuler une fenêtre annule son attente. Les autres fenêtres et le démarrage
partagé continuent. L’attente dure au maximum 180 secondes par demande.
En cas de dépassement pendant le démarrage, le runtime passe en arrêt.
Une erreur ferme la fenêtre en attente. Consulter le journal UML et Logcat.
La fermeture du dernier PTY conserve le noyau. Utiliser Arrêter dans les
réglages UML pour demander la sortie du superviseur, le drainage des tâches,
le remontage en lecture seule et la vérification ext4. Après interruption,
vérifier le journal et l’état du disque avant toute opération de stockage.

## Essais S24+ par ADB

Un programme de test sous app_process a exécuté le code Kotlin du runtime,
du superviseur côté hôte et du démarrage avec des chemins de test, les
bibliothèques natives installées de Backend15 et une copie dont le SHA-256
a été comparé sous verrou. Un premier essai sous dalvikvm seul a échoué
sur LocalSocket. L’arrêt était non confirmé, ext4 propre. Les essais suivants
utilisent les bibliothèques Android chargées par app_process.

- Deux demandes concurrentes, un seul démarrage, /dev/pts/0 et /dev/pts/1.
  Même boot_id après fermeture et réouverture d’un PTY, nouveau boot_id
  après arrêt complet. Arrêt avec PTY actifs et rejet pendant l’arrêt.
- Ctrl+C, Ctrl+U, stty 31 × 91 et top via PTY. dpkg --audit et dbp doctor 8/8.
- Agrandissement sur copie de 2 à 4 Gio, sauvegarde vérifiée, e2fsck,
  conservation des témoins Backend15 et Backend16. Démarrage refusé
  sous verrou concurrent, puis nouvelle demande réussie. Ouverture d’un
  PTY après désactivation de vec0 dans la copie.
  Après redémarrage, apt-get update avec IPv4 et HTTPS a réussi, puis
  dpkg --audit est resté silencieux. Les quatre cycles ont confirmé
  UML_BACKEND_POWERDOWN_OK et un ext4 propre.
- À confirmer dans l’APK installée : sélection persistante, animation et
  clavier Ghostty, rotation de l’activité, démarrage avec Android hors
  ligne et interruption du processus Android. Les essais sur copie ne
  changent pas le disque installé.

### Mémoire Android

Instantané avec deux PTY, TOTAL PSS en Kio via dumpsys meminfo une fois
par PID. Les processus Android du launcher et du programme de test sont
exclus. Le superviseur invité est déjà compté dans les processus UML.

| Groupe | Backend14 | Backend16 |
|---|---:|---:|
| Noyau | 52 839 | 40 732 |
| Quatre uml-userspace | 5 628 | 5 814 |
| Relais | 520 | 512 |
| Deux passt | 23 108 | 23 104 |
| Total | 82 095 | 70 162 |

Ces relevés de 80,17 et 68,52 Mio proviennent de sessions distinctes.
Le cache et la charge varient. Une réduction durable reste à mesurer.

Après apt-get update, le journal a relevé 248 178 Kio de PSS lisible
hors passt, dont 242 286 pour le noyau. Cette mesure partielle sous
charge ne se compare pas directement au relevé complet à deux PTY.

## APK installée sur le Galaxy S24+ par le propriétaire

La référence expérimentale est 37d70e9b pour les observations suivantes.
Deux terminaux Ghostty fonctionnaient avec le même boot_id sous Linux
7.2.0-rc4 UML ARM64. Le disque Debian de 2 Gio et le témoin Backend15_OK
étaient conservés. dbp doctor a réussi 8/8 dans chaque terminal. Le
terminal UML fonctionnait en mode avion. Le test ne précise ni le moment
du passage en mode avion par rapport au démarrage ni l’état des dépôts
réseau pendant les contrôles Debup. Il ne valide pas les futures actions
du gestionnaire graphique.
