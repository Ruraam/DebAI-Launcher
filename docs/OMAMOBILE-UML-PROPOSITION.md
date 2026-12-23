# Omamobile exact, sur noyau UML DebAI, en launcher Android — porte 0

Date : 2026-12-23. Décision de Rom : pas une imitation native, **exactement
Omamobile**, mais hébergé dans son noyau UML DebAI-Launcher au lieu d'être
flashé sur un Pixel. Rien lancé, rien transmis à SubQ.
Sources lues le 2026-12-23 : omamobile/omamobile (README, ROADMAP,
packages/omamobile-shell), zweck/omdroid (README).

## Pourquoi c'est crédible

- Le shell Omamobile n'est pas un fork : ce sont des plugins ordinaires du
  shell Omarchy (Quickshell/QML) plus un `shell.json` téléphone —
  bar, quicksettings, launcher, switcher, home (widgets OWL),
  keyboard/squeekboard, back, voice (Voxtype), access, update.
  Donc portable tel quel dans un invité, sans leur noyau ni leurs pilotes.
- Preuve d'existence voisine : Omdroid fait déjà tourner Arch ARM +
  Hyprland + shell Omarchy dans une app Android non rootée — mais en
  PRoot, sans systemd, via un serveur X embarqué + cage en parent de
  Hyprland, rendu pixman, et c'est le bureau Omarchy, pas le shell
  téléphone Omamobile, dans une fenêtre d'app, pas un launcher.
  Notre version diffère sur les quatre points : noyau UML réel (systemd
  PID 1, ext4, isolation), shell téléphone exact, transport debai-wl
  direct sans X, rôle launcher HOME.
- Hyprland sait tourner imbriqué : Aquamarine a un backend Wayland
  (en plus de DRM et headless). Il peut donc être le client plein écran
  de l'agent debai-wl, comme foot en G2, au lieu d'exiger un DRM.

## Architecture cible

```
Android (S24+, non rooté)
└─ APK launcher (flavor DebAI, applicationId distinct, HOME)
   ├─ surface plein écran + watchdog + écran de secours natif minimal
   ├─ pont hôte : apps Android, notifications, batterie, presse-papiers,
   │  fichiers partagés, torche/panneaux, micro, audio
   └─ noyau UML K3-4 (4 vCPU, seccomp=on, RAM 4–6 Gio, ext4 persistant)
      └─ Arch Linux ARM + systemd
         └─ Hyprland (backend Wayland imbriqué → agent debai-wl,
            buffers shm slots G1/G2, rendu logiciel d'abord)
            └─ shell Omarchy + plugins omamobile-shell inchangés
               + squeekboard + Voxtype + apps Arch (pacman)
```

- **Exact** = rootfs Arch ARM, paquets Omarchy + omamobile-shell,
  `hypr/phone.lua`, thèmes, widgets OWL, une app par workspace.
  Retirés : noyau mainline, paquets device/modem/caméra/empreinte/
  capteurs, verrouillage et sleep invités (Android garde keyguard,
  suspend, appels, caméra, paiements).
- **Ponts obligatoires** (sinon ce n'est pas un téléphone) : apps Android
  présentes dans le drawer/home invité (entrées générées, lancement par
  intent, retour HOME = retour au shell), notifications Android vers le
  shell, état batterie/réseau vers la barre, tuiles quicksettings vers
  les panneaux Android, presse-papiers bidirectionnel, fichiers partagés.
  Audio PipeWire→Android et micro Voxtype en lot ultérieur.
- **Sécurité d'usage** : APK coexistant, pas launcher par défaut avant
  qualification ; watchdog — si l'invité meurt, écran de secours natif
  avec relance et sortie vers le launcher précédent, jamais d'écran noir
  HOME ; sessions PRoot/OpenCode du launcher actuel intactes, disque
  invité séparé. Repli PRoot interdit présenté comme succès.
- **Distribution** : image rootfs versionnée, candidate naturelle au
  format LPK/ULPM ; mises à jour pacman dans l'invité ensuite.
  Licence MIT d'Omamobile/Omarchy : notices conservées ; le nom du
  produit ne peut pas être « Omamobile » sans accord — décision Rom.

## Les vrais risques, chiffrés avant de promettre

1. **Rendu logiciel** : Hyprland + Quickshell en pixman/llvmpipe sur
   1080×2340, 4 vCPU UML, fork+exec 3,3× plus lent. Fluidité inconnue —
   à mesurer, pas à extrapoler. Le GPU (G3/G4, VirtIO/Xclipse) est
   l'horizon, pas le lot 1.
2. **systemd dans UML** : cgroups, devtmpfs, logind/seat sans DRM ni
   evdev — config K3-4 à auditer, options noyau éventuelles à valider
   par Rom avant tout rebuild.
3. **Protocoles debai-wl** : l'agent G2 parle à foot ; Hyprland imbriqué
   exigera davantage (versions wl_compositor, xdg-shell, layer-shell
   côté shell, touch, fractional scaling, text-input pour squeekboard).
   Repli borné si insuffisant : cage comme parent dans l'invité (la voie
   Omdroid, sans X puisque debai-wl remplace la surface Android).
4. **Résidence permanente** : un launcher vit toujours. RAM invité,
   drain batterie écran éteint, gel/reprise de l'invité, survie au
   phantom process killer Android — mesures obligatoires, seuils à
   fixer par Rom.
5. **Démarrage** : boot Arch+systemd+Hyprland+shell à froid contre
   reprise d'un invité déjà chaud ; l'écran d'accueil ne peut pas
   attendre 30 s après un redémarrage du téléphone.

## Porte 0 proposée — spikes avec critères d'arrêt

- **S0 Audit (lecture seule)** : liste de paquets rootfs Omamobile,
  dépendances du shell, ce qui suppose DRM/evdev/logind ; config K3-4
  contre les exigences systemd/Hyprland ; écarts listés, aucun code.
- **S1 Arch dans UML** : rootfs Arch ARM minimal sur K3-4, systemd
  PID 1, pacman fonctionnel, réseau ; mesures boot/RAM/repos.
  Arrêt si systemd exige une refonte noyau.
- **S2 Shell exact à l'écran** : Hyprland imbriqué sur debai-wl (cage
  en repli documenté), plugins omamobile-shell inchangés, tactile,
  squeekboard, une app Arch ; mesures FPS/latence entrée→affichage/
  RSS/drain 30 min sur S24+. Arrêt si fluidité ou drain hors seuils Rom.
- **S3 Launcher** : HOME + watchdog + secours natif + pont apps Android
  minimal ; qualification une semaine d'usage réel avant tout défaut.

Chaque spike = Go/No-Go de Rom. G2 (première fenêtre debai-wl réelle)
reste le préalable commun : sans elle, S2 n'a pas de transport.

## Addendum 2026-12-23 — sans debai-wl, apps intégrées d'abord

Décisions de Rom : ne pas intégrer debai-wl pour l'instant (tests
réservés à DebAI Direct) ; préférer les apps intégrées Omamobile aux
apps Android quand c'est faisable.

### Transport d'affichage sans debai-wl

Le compositeur du launcher actuel sert le côté PRoot par socket partagé ;
l'invité UML est isolé, donc il faut un transport qui traverse la
frontière sans debai-wl. Options, par ordre de recommandation :

1. **Chaîne Omdroid dans l'invité** : cage (backend X11) parent de
   Hyprland imbriqué, serveur X embarqué dans l'APK launcher présentant
   la surface Android. Prouvée par Omdroid en PRoot ; chez nous cage et
   Hyprland vivent dans l'invité UML, seul le serveur X est côté Android.
   Entrées et presse-papiers par X. Rendu pixman, copies assumées.
2. **Hyprland headless + wayvnc** : plus simple, latence et qualité
   inférieures, tactile à mapper. Bon pour un spike jetable, pas un produit.
3. **Waypipe** : bande passante prouvée chez Rom (57,14 Mio/s) mais
   arrêté comme fondation le 2026-12-21 ; uniquement en témoin de
   comparaison, pas en transport du produit, sauf décision contraire.

debai-wl reste le transport cible quand DebAI Direct l'aura validé ;
le spike Omamobile-UML ne doit ni le tester ni en dépendre.

### Apps intégrées Omamobile contre apps Android

| App | Faisabilité invité | Condition |
|---|---|---|
| Fichiers, galerie (Loupe), terminal, éditeur, calculatrice, horloge, météo, réglages Omarchy, mises à jour | Oui, natives | Fichiers partagés Android↔invité pour la galerie |
| Navigateur (Chromium Arch) | Oui | Rendu logiciel, DRM vidéo limité, pas de paiements Android |
| Cartes (GNOME Maps) | Oui | Tuiles en ligne ; position via pont GPS→GeoClue |
| Contacts (vdir omatel) | Oui en local | Synchronisation Android/CardDAV en lot ultérieur |
| Voix (Voxtype) | Oui si pont micro | Audio PipeWire↔Android à construire |
| Caméra (omacam/libcamera) | Pas en exact au départ | Aucun accès capteur depuis UML ; pont Camera2 Android→caméra virtuelle invité = gros lot, qualité à prouver. Intérim : capture par intent Android, photo déposée dans l'invité |
| Téléphone / Messages (omaphone/omamessages/omatel) | Pas au départ | Exigent l'API ModemManager ; pont possible à terme si l'APK tient les rôles Android dialer/SMS par défaut et expose un faux ModemManager D-Bus dans l'invité — gros chantier, appels d'urgence et UI d'appel à garder côté Android, pas de RCS |
| NFC | Lecture partielle possible | Dispatch NFC Android → pont vers l'invité ; écriture/paiement non |
| Empreinte, verrouillage, paiements, banque | Android | Non remplaçables depuis l'invité |

Conclusion : le quotidien peut vivre dans les apps Omamobile/Arch ;
téléphonie, caméra exacte et NFC restent Android au départ, avec des
ponts possibles en lots ultérieurs, jamais promis avant mesure.
Les apps Android indispensables restent accessibles depuis le drawer
invité par le pont d'intents.
