# Contre-audit Iceman — rapport S0 Omamobile-UML

À envoyer à Iceman uniquement quand le rapport S0 de SubQ Savant est
poussé sur `feat/omamobile-uml-s0-audit` (Ruraam/DebAI-Launcher),
avec le head exact de la branche. Rien transmis pour l'instant.

```text
CONTRE-AUDIT INDÉPENDANT — RAPPORT S0 OMAMOBILE-UML, demandé par Rom.

Contexte : exactement Omamobile (Arch ARM + Hyprland + shell Omarchy +
plugins omamobile-shell) hébergé dans le noyau UML DebAI-Launcher K3-4,
présenté par un APK launcher Android, sans flash ni root, sans debai-wl
(tests réservés à DebAI Direct), transport de spike cage X11 dans
l'invité + serveur X embarqué dans l'APK. SubQ Savant a produit l'audit
S0 sur la branche feat/omamobile-uml-s0-audit de Ruraam/DebAI-Launcher,
fichier docs/OMAMOBILE-UML-S0-AUDIT.md, head à vérifier et à citer.

Mission : contre-audit indépendant, lecture seule, aucune modification
GitHub. Ne pas reprendre les conclusions du rapport sans les revérifier
dans les sources primaires épinglées par commit (omamobile/omamobile,
zweck/omdroid, config K3-4 de DebAI-Launcher). Chercher activement ce
que l'audit a manqué ou sur-promis, en particulier :
- dépendances cachées du shell et des apps (DRM, evdev, logind/seat,
  UPower, NetworkManager, BlueZ, GeoClue, ModemManager, libcamera) ;
- écarts systemd contre config K3-4 sous-estimés ou options noyau
  présentées comme triviales ;
- chaîne cage+X : licences, entrées, presse-papiers, copies, rotation ;
- estimations de taille d'image et de RAM sans méthode reproductible ;
- matrice apps intégrées : faisabilités annoncées sans preuve paquet ;
- cycle de vie launcher : drain, résidence, watchdog, boot à froid ;
- tout usage implicite de debai-wl ou Waypipe comme fondation.

Verdict attendu : GO / GO avec réserves / NO-GO pour le spike S1
(Arch + systemd dans UML), réserves numérotées et prouvées par fichier
et ligne, divergences avec le rapport S0 explicitées une à une.
Aucune performance affirmée sans mesure.
```

## Grille de lecture Muse, figée avant le rapport

- Branche depuis origin/main réel, un seul fichier ajouté, main intacte.
- Chaque affirmation sourcée par commit + fichier ; estimations avec méthode.
- Aucun debai-wl, aucun Waypipe-fondation, PRoot/Direct intacts.
- Écarts systemd nommés option par option, aucun rebuild décidé en douce.
- Matrice apps prouvée paquet par paquet, caméra/téléphonie non sur-promises.
- Seuils S2 proposés, pas fixés ; verdict S1 argumenté, limites honnêtes.
