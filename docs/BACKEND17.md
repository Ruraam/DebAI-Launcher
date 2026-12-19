# Backend17 — commandes et paquets dans le runtime sélectionné

[Backend16](BACKEND16.md) reste la référence installée. PRoot est le choix
initial. Le réglage expérimental de Backend16 est conservé. Une sélection
UML existante s’applique désormais aussi aux paquets du centre Debup.
Cette sélection ne transfère aucun paquet, compte ni fichier.

## Parcours

1. Dans Linux, choisir le démarrage à la demande UML. Si l’image manque,
   passer par le panneau UML existant pour l’installer. La sélection seule
   ne démarre pas le noyau.
2. Démarrer depuis Linux, le terminal Ghostty ordinaire ou le centre Debup.
   Une session opérationnelle expose la version de Debian, uname et df.
   À l’arrêt, la taille indiquée est celle du disque virtuel.
3. Dans le centre Debup, vérifier le libellé UML. Les onglets All, APT et
   Debup, les détails et les confirmations restent ceux du launcher.
   L’état de mise à jour du centre provient de la cible. La mise à jour
   globale qui inclut les outils PRoot n’est pas proposée pour UML.
4. Attendre la fin des opérations de paquets, arrêter UML puis revenir
   explicitement à PRoot. Le panneau expérimental existant donne accès
   aux journaux et à l’agrandissement hors ligne de Backend15.

## Contrats

Runtime conserve LinuxEngine pour les appels qui nécessitent les fichiers
ou processus Android de PRoot. LinuxCommands associe une cible fixe aux
requêtes. ProotCommands utilise GuestShell, la lecture directe de status
et les jobs PRoot existants. UmlCommands rejoint le même UmlRuntime que
TerminalWindows. Le changement de cible recrée le contenu Compose des
paquets. Chaque cible possède son propre Apt, son cache, sa révision et
son verrou. Les opérations UML ne rafraîchissent pas le catalogue de
fichiers du bureau PRoot. Un échec UML ne lance aucune commande PRoot.

Le contrat accepte commande, environnement, répertoire et entrée texte
finie. ShellResult sépare les sorties et le code de retour. Le code 124
signale un délai dépassé. Les PTY utilisent toujours InteractiveSession
pour les octets, les événements Ghostty et le redimensionnement. Le
superviseur v1 n’a pas changé. Les sorties privées des commandes UML
évitent le journal de diagnostic partagé. Les fragments UTF-8 sont
réassemblés avant décodage. La limite est de 8 Mio par sortie capturée
ou 1 Mio par ligne de progression. Une annulation de requête UML envoie
kill pour le seul identifiant concerné. Sur PRoot la commande reste
soumise au délai de GuestShell. La disponibilité du noyau est observée
par StateFlow, indépendamment de celle de l’installation PRoot.

Les travaux suivis utilisent le verrou de la cible, OutputTail et JobState.
Une transaction commencée continue si sa fenêtre disparaît. La limite
d’un job UML est de 30 minutes. Les verrous natifs apt/dpkg continuent
de protéger les opérations lancées depuis un terminal. Ne jamais enlever
un verrou dpkg pour contourner une erreur. Après une interruption,
examiner dpkg --audit et le journal avant de relancer. Le verrou du
disque reste acquis pendant le boot et jusqu’à la fin du processus.

## Portée des essais

Les essais ADB utilisent une copie de la sauvegarde de 1 Gio, vérifiée
par SHA-256. Le disque actif de 2 Gio et ses sessions sont restés à part.
Le programme Android de test utilise les composants natifs de Backend16,
un chemin privé de test et le code Kotlin d’amorçage. Une commande et un
PTY concurrents ont partagé le même boot_id. Entrée UTF-8, environnement,
répertoire, stderr, sortie 42 et expiration 124 ont été observés.

Le paquet hello était déjà présent au premier passage. Après purge sur
copie, un deuxième passage a confirmé la recherche, le téléchargement,
le dépaquetage et la configuration de hello 2.10-5, la progression, la
persistance après redémarrage puis la purge. apt-get update en HTTPS et
dbp doctor ont rendu zéro. La recherche APT locale a fonctionné une fois
vec0 désactivée. Les quatre arrêts ont rendu un ext4 propre.

PSS Android relevée par dumpsys meminfo une fois par PID de la copie
avec un PTY. Noyau 37 782 Kio, trois processus invités 5 240 Kio,
relais 328 Kio, deux passt 22 774 Kio, soit 66 124 Kio (64,57 Mio).
La session installée concurrente, le launcher et le programme de test
sont exclus. Les conditions diffèrent de Backend16.

Rejeu ADB du 2026-12-18 sur le S24+ avec l’APK Backend17 installée
(`0c6a6e44`, SHA-256
`e244f71819895f4b83daf5c10a80ee5ec468426dfccbd43bedaedc54767b1c72`, identique
au fichier livré dans Download) : le harnais sur copie a de nouveau rendu
`APK_B17_OK` (base dpkg lue, paquet retiré, recherche hors ligne après
`vec0` désactivée, arrêt ext4 propre). Le SHA-256 du disque actif de 2 Gio
(`4bba0716284f15716f54a5ed9aec0526a87e2850b68b1801d37b27f4a4633069`) est
inchangé avant et après installation et essais : le disque d’origine n’a
pas été modifié. Le processus du launcher est resté vivant sans exception
fatale pendant ces contrôles.

Ces essais ne prouvent pas le parcours tactile du sélecteur et du centre
de paquets dans l’interface installée, une mise à niveau complète, les
mutations de dépôts tiers, la restauration après coupure ni une nouvelle
mesure de l’agrandissement. Voir [la matrice](PARITY-MATRIX.md) pour les
limites des autres composants.
