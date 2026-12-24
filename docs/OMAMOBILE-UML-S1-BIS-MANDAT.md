# Mandat S1-bis Omamobile-UML — APK profil S1 (Arch boot direct)

Validé par Rom le 2026-12-23 après audit Muse du rapport S1
(`feat/omamobile-uml-s1` à `a8648573`, NO-GO S2, R5 bloqué par le harnais
PRoot). Voie retenue : exécuter UML via le runtime de l'app, hors PRoot.

## Objectif

Variante de test « Arch boot direct », sur le modèle de DebAI Direct :
même moteur UML K3-4, terminal plein écran, mais boot du disque Arch
séparé avec systemd. Banc d'essai S1, pas un launcher : aucun rôle HOME,
aucun shell Omamobile, aucun transport graphique.

Gardes : UML uniquement, aucun PRoot dans le projet ; debai-wl hors
périmètre ; sessions PRoot/OpenCode, disque Debian, Direct/G2 intacts ;
applicationId distinct coexistant ; aucune fusion/PR/tag/release sans
validation de Rom ; **installation sur le S24+ seulement après rapport
d'artefact et autorisation distincte de Rom**.

## Travail

1. Image : re-vérifier ou reconstruire l'image Arch hors extraction
   PRoot fake-root (propriétaires, setuid, xattrs, capacités POSIX
   prouvés par échantillon documenté) ; masquer explicitement
   systemd-oomd et lister les unités des écarts noyau désactivées ;
   provenance et hashes épinglés, taille R7 re-mesurée.
2. Profil S1 codé : démarrage systemd sélectionnable (image/profil),
   canal de contrôle séparé du shell remplacé par exec systemd
   (con1 ou socket superviseur), arrêt propre, reprise anti-boucle,
   démarrage Debian/Direct inchangé et prouvé par tests. Compiler les
   variantes launcher et direct après modification partagée.
3. APK de qualification : artefact CI, taille, SHA-256, certificat,
   manifeste (permissions, zéro HOME) rapportés avant toute installation.
4. Après autorisation d'installation de Rom seulement : preuves S24+
   dans l'ordre — R5 par binaire (systemd, pacman, glibc, bash ;
   quickshell absent de la base, dit tel quel), boot systemd jusqu'à
   basic.target/prompt chronométré plusieurs runs, systemctl --failed,
   journal, RSS, arrêt propre, redémarrage/persistance, retour launcher
   PRoot/OpenCode intacts. Aucune performance sans mesure.

Branche `feat/omamobile-uml-s1` (head actuel a8648573), push autorisé,
rapport mis à jour sur la branche, verdict Go/No-Go S2. Relecture Muse
+ contre-audit Iceman, Go S2 à Rom.

Décisions embarquées par Muse : nom « profil S1 / Arch boot direct »,
applicationId distinct à proposer par SubQ et rapporter, porte
d'installation séparée, ordre image → code → artefact → matériel.
