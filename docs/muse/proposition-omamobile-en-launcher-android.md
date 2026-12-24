# Omamobile, mais en launcher Android — proposition porte 0

Date : 2026-12-23. Statut : idée de Rom, rien lancé, rien transmis à SubQ.
Source lue : github.com/omamobile/omamobile (main `f3aeb4b`, README + docs/ROADMAP.md, lus le 2026-12-23).

## Ce qu'est Omamobile

Omarchy natif sur téléphone : Arch Linux ARM + Hyprland + paquets Omarchy,
directement sur le matériel avec un noyau mainline, Android remplacé
(bootloader déverrouillé, slot B, `userdata` effacé, Pixel 7 Pro de
référence). Leur shell téléphone : barre de statut, écrans d'accueil
balayables avec apps et widgets (support OWL fusionné), réglages rapides
19 tuiles éditables, lanceur, sélecteur de tâches, écran de verrouillage
PIN + empreinte, clavier squeekboard, dictée vocale vers un agent IA dans
le terminal, dock, pilule d'accueil.

Le prix : l'essentiel de leurs ~1 600 commits part dans le matériel —
modem, caméras, suspend (312 mA en s2idle, ~16 h de veille contre
32–50 mA en deep sleep Android), audio, capteurs, empreinte. Appels
d'urgence non fonctionnels, apps Android (Waydroid) pas encore lancées.

## L'inversion launcher

En launcher Android, tout ce combat matériel disparaît : Android garde
modem, caméra, batterie, suspend, empreinte, paiements, apps. Le launcher
ne fournit que l'expérience : le shell façon Omarchy/Omamobile par-dessus,
avec Debian UML dessous au lieu d'Arch natif.

Et le point de départ existe déjà : DebAI-Launcher est un fork
d'Omalauncher — même famille, widgets OWL des deux côtés — avec drawer,
voix, compositeur Wayland, Debian 13 (PRoot aujourd'hui, UML K3-4),
Debup/APT, terminal Ghostty, détection des apps Debian dans le drawer.
Ce n'est donc pas un nouveau projet : c'est une direction produit pour
DebAI-Launcher.

## Correspondance Omamobile → launcher

| Omamobile | Équivalent launcher | État chez Rom |
|---|---|---|
| Écrans d'accueil + widgets OWL | Pages + widgets OWL | Existe (Omalauncher) |
| Dock, pilule d'accueil | Dock + gestes | À faire / partiel |
| Lanceur d'apps | Drawer unifié Android + Debian | Existe, à unifier visuellement |
| Réglages rapides 19 tuiles | Panneau maison : torche, panneaux système, tuiles Debian (UML on/off, RAM, Debup) | À faire ; limites Android ci-dessous |
| Barre de statut | Barre maison dans le launcher | À faire (pas la barre système) |
| Sélecteur de tâches | Récents Android + fenêtres Linux du compositeur | Partiel |
| Dictée vocale → agent terminal | Voix → OpenCode/agent dans Debian | Briques présentes |
| Hyprland (tuilage) | Fenêtres Linux tuilées par le compositeur mutualisé ; BubbleWM côté invité à terme | G2 en cours, première fenêtre pas encore prouvée |
| Thèmes Omarchy | Moteur de thèmes du launcher + terminal + Debian synchronisés | À faire |
| Verrouillage PIN/empreinte | Reste Android (keyguard non remplaçable) | Hérité, pas un manque |
| Appels, SMS, caméra, NFC, GPS | Restent Android | Hérité — c'est l'avantage |
| Mises à jour pacman | Debup/APT + ULPM | Existe |
| Arch Linux ARM | Debian 13 UML (Arch = rootfs alternatif Ruraam-UML plus tard) | Debian validée, Arch non |

## Limites honnêtes d'un launcher

- Pas de remplacement de l'écran de verrouillage, de la barre système ni
  du panneau de notifications système (hors Device Owner / root, exclus).
  Un panneau maison peut s'y ajouter (listener de notifications avec
  permission explicite), pas s'y substituer partout.
- Réglages rapides : certaines bascules exigent des privilèges système ;
  repli honnête = panneaux système Android + tuiles propres au launcher
  (torche, Debian, agent, thèmes).
- Pas de tuilage des apps Android elles-mêmes : le tuilage concerne les
  fenêtres Linux du compositeur ; les apps Android restent plein écran
  (split-screen Android possible, pas piloté finement par le launcher).
- Gestes système (retour, accueil) : Android les garde ; le launcher
  compose avec, il ne les remplace pas.

## Trois routes

**A. Shell natif façon Omarchy dans DebAI-Launcher (recommandée).**
Le launcher Android devient l'équivalent du shell Omamobile : pages,
dock, widgets OWL, drawer unifié, panneau rapide, thèmes synchronisés
launcher/terminal/Debian, voix vers l'agent. Debian UML dessous,
fenêtres Linux via le compositeur mutualisé au fil de G2/G3. Rapide à
livrer par lots, zéro risque pour l'usage quotidien (PRoot intact),
fonctionne sur le S24+ sans flash.

**B. Hyprland/Omarchy authentique dans l'invité UML.**
Arch ARM + Hyprland plein écran via VirtIO. Le plus fidèle, le plus
lourd : Hyprland veut un GPU/DRM, donc dépend de G3/G4 (Xclipse),
touch/clavier/batterie à prouver, apps Android hors du bureau.
Objectif long terme possible, mauvaise première étape.

**C. Hybride (A maintenant, B en horizon).**
A comme produit, B comme mode « bureau » optionnel quand G3/G4 le
permettent, BubbleWM comme compositeur invité maison plutôt que
Hyprland importé. C'est la route cohérente avec l'écosystème :
mutualiser, ne pas importer une pile entière pour son esthétique.

## Porte 0 proposée (si Rom valide la direction)

1. Audit lecture seule de l'existant DebAI-Launcher côté shell :
   pages/widgets/drawer/voix/thèmes actuels, écarts avec la cible
   Omamobile ci-dessus. Aucun code.
2. Maquette des écrans (accueil, drawer unifié, panneau rapide, thèmes)
   avant tout lot.
3. Lot 1 candidat : thème + dock + drawer unifié, sans toucher au
   moteur Linux ni aux sessions PRoot/OpenCode.
4. Critère de réussite mesurable : usage quotidien sur S24+ une semaine
   sans retour au launcher Samsung, consommation du launcher mesurée,
   aucune régression PRoot/UML.

Rien de ceci ne lance de développement : direction, nom et séquence
restent à valider par Rom. Le chantier graphique G2 (première fenêtre
Wayland réelle) reste le chemin critique commun, quelle que soit la route.
