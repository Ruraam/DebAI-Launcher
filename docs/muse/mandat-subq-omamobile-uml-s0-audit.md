OMAMOBILE-UML — PORTE 0, SPIKE S0 AUDIT, validé par Rom le 2026-12-23.

Objectif : exactement Omamobile (Arch Linux ARM + Hyprland + shell
Omarchy + plugins omamobile-shell inchangés), hébergé dans le noyau UML
DebAI-Launcher (K3-4, 4 vCPU, seccomp=on), présenté par un APK launcher
Android HOME sur le Galaxy S24+, sans flash, sans root. S0 est un audit
en lecture seule, livré sur une branche séparée du dépôt
Ruraam/DebAI-Launcher : `feat/omamobile-uml-s0-audit`, créée depuis le
head réel d'origin/main vérifié au départ. Seul fichier ajouté :
`docs/OMAMOBILE-UML-S0-AUDIT.md` (le rapport). Push de cette branche
autorisé pour relecture ; aucun code, aucun build, aucune installation,
aucune fusion sur main, aucun tag, aucune release, aucune PR sans
validation de Rom. S1–S3 sur autorisations distinctes de Rom, Go/No-Go
à chaque porte.

Gardes absolues :
- debai-wl hors périmètre : ses tests restent réservés à DebAI Direct.
  Ne pas l'intégrer, ne pas le tester, ne pas en dépendre.
- Waypipe témoin de comparaison uniquement, jamais transport du produit.
- Sessions PRoot/OpenCode, disque Debian du launcher, DebAI Direct et
  son chantier G2 intacts. Aucun réglage Android modifié.
- Préférence de Rom : les apps intégrées Omamobile plutôt que les apps
  Android quand c'est faisable ; les écarts doivent être prouvés, pas
  supposés.

Sources à épingler par commit exact au départ (vérifier les heads réels,
ne pas reprendre les valeurs ci-dessous sans contrôle) :
- omamobile/omamobile (lu par Muse à f3aeb4b le 2026-12-23)
- zweck/omdroid, référence transport cage+X (lu à d5b981b)
- Ruraam/DebAI-Launcher : config noyau K3-4 et provenance de l'artefact
  qualifié, état du compositeur et du runtime UML côté launcher

Questions auxquelles le rapport doit répondre, preuves à l'appui
(fichiers et lignes, sorties brutes pour les configs) :

1. Rootfs Omamobile : listes de paquets (rootfs/), taille estimée de
   l'image Arch ARM résultante, ce qui est spécifique Pixel/Tensor
   (noyau, device, modem, caméra, empreinte, capteurs, audio) et
   retirable, ce qui reste. Dépôt pacman [omamobile] : utilisable tel
   quel, signatures, canal stable contre development, versions épinglées
   (Omarchy, Hyprland patché, Mesa). Licences et notices à conserver ;
   le nom Omamobile n'est pas réutilisable comme nom de produit.
2. Shell exact : plugins omamobile-shell et leurs dépendances réelles
   (Quickshell, hypr/phone.lua, squeekboard, Voxtype, portails, D-Bus,
   services systemd user). Pour chaque plugin : suppose-t-il DRM, evdev,
   logind/seat, UPower, NetworkManager, BlueZ, GeoClue, fprintd ?
   Classer : fonctionne tel quel en invité / pont hôte nécessaire /
   à désactiver honnêtement.
3. systemd dans UML : exigences (cgroups v2, devtmpfs, tmpfs, namespaces,
   seccomp, audit, etc.) confrontées option par option à la config K3-4
   réelle. Tout écart = option nommée, justification, risque ; aucun
   rebuild noyau dans S0, la décision revient à Rom.
4. Hyprland sans DRM : backend imbriqué Aquamarine et ses exigences de
   protocoles envers le parent ; chaîne retenue pour le spike = cage
   (backend X11) dans l'invité + serveur X embarqué dans l'APK launcher
   (voie Omdroid, à vérifier dans son code : licences, entrées tactile/
   clavier, presse-papiers, redimensionnement/rotation, copies pixman).
   Comparer honnêtement avec wayvnc en spike jetable. Rendu logiciel
   1080×2340 : ce qui est mesurable en S2, aucun FPS promis en S0.
5. Apps intégrées, matrice vérifiée paquet par paquet : fichiers,
   galerie, terminal, navigateur, cartes, contacts, voix, caméra
   (omacam/libcamera), téléphone/messages (omaphone/omamessages/omatel
   et leur dépendance ModemManager), NFC. Pour chacune : native invité /
   pont hôte (lequel, taille du chantier) / Android au départ, avec la
   preuve dans le code ou les PKGBUILD.
6. Ponts hôte-invité à prévoir, inventaire borné : apps Android depuis
   le drawer invité, notifications, batterie/réseau vers la barre,
   tuiles quicksettings vers panneaux Android, presse-papiers, fichiers
   partagés, GPS→GeoClue, micro/audio. Réutiliser le protocole
   hôte-invité DebAI existant quand il convient, sans framework nouveau.
7. Cycle de vie launcher : résidence permanente, RAM invité 4–6 Gio,
   drain écran éteint, gel/reprise, phantom process killer, boot à
   froid contre invité chaud, watchdog et écran de secours natif si
   l'invité meurt (jamais d'écran noir HOME), coexistence APK et
   applicationId distinct, pas launcher par défaut avant qualification.
8. Plan S1 proposé (Arch + systemd dans UML, rien d'autre) avec critères
   d'arrêt mesurables, et seuils S2 à proposer à Rom (fluidité, latence
   entrée→affichage, RSS, drain 30 min) sans les fixer à sa place.

Rapport attendu : verdict Go/No-Go argumenté pour S1, écarts bloquants
distingués des écarts contournables, estimations de taille et de RAM
avec leur méthode, limitations restantes dites honnêtement. Aucune
affirmation de performance sans mesure. Si une source contredit ce
mandat, le signaler au lieu de contourner en silence.
