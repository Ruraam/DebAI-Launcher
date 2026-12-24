# DebAI Direct — bureau graphique : réserve et recommandation

Date : 2026-12-21. Statut : analyse Muse à la demande de Rom
(« Un bureau ? », « C'est quoi le mieux ? »), rien transmis à SubQ.
Décision de Rom le 2026-12-21 : lot 1 terminal inchangé, bureau
Wayland en spike borné ensuite (voir section Décision plus bas).

## Fait technique qui décide de tout

Aujourd'hui le graphique du launcher est côté PRoot : les applications
invitées se connectent à un socket Unix Wayland situé dans un système de
fichiers partagé avec Android (`Proot.waylandSocket`), et passent leurs
buffers mémoire partagée par `SCM_RIGHTS` au compositeur Android existant
(~2 800 lignes dans `wayland/`, pont natif `wlbridge.c`).

Sous UML, l'invité a son propre noyau et son disque ext4 isolé : pas de
socket fichier partagé, et un descripteur de fichier invité ne peut pas
être passé tel quel à Android. Le graphique UML exige donc un transport
hôte↔invité qui n'existe pas encore (réseau passt, vsock à vérifier dans
la config K3, ou relais par le protocole backend existant). C'est un
chantier, pas un réglage.

## Les trois routes

1. **VNC dans l'invité (bureau XFCE/LXQt + serveur VNC, client intégré).**
   Le plus rapide à prouver : un vrai bureau plein écran, Firefox compris.
   Mais rendu logiciel, compression d'image, souris émulée au tactile,
   latence et consommation CPU/batterie. Bon comme preuve jetable,
   mauvais comme fondation produit et contraire à la sobriété Ruraam.
2. **Wayland natif via proxy type waypipe vers le compositeur Android
   existant.** Les applications Debian deviennent des fenêtres Android
   natives : tactile, clavier et cycle de vie Android, réutilisation du
   compositeur déjà écrit, chemin vers BubbleWM. C'est la bonne fondation,
   mais le transport des buffers entre noyau invité et Android est le
   risque technique principal, à lever par un spike borné et mesuré
   (latence, CPU, RAM sur S24+) avant tout engagement.
3. **Compositeur dans l'invité (labwc/BubbleWM) + flux d'images maison.**
   Bureau autonome plein écran façon D-Droïd, mais on réinvente VNC/RDP
   en moins mature. Écartée sauf si le spike Wayland échoue et que VNC
   prouve un usage réel.

## Recommandation Muse

- Lot 1 terminal inchangé : c'est le socle (boot, disque, reprise,
  arrêt propre) dont le bureau aura de toute façon besoin.
- Ensuite, un **spike borné Wayland/waypipe** avec critères figés avant
  mesure (une application graphique réelle, latence d'entrée, CPU au
  repos et sous charge, RAM), verdict Go/No-Go de Rom.
- VNC seulement si Rom veut voir un bureau vite, en sachant que c'est
  une preuve jetable, pas le produit.
- Audio et GPU : chantiers séparés, après le transport d'affichage.
  Ne jamais promettre « bureau complet » avant ces mesures.

C'est, en fait, la naissance de D-Droïd : DebAI Direct terminal est le
socle, le bureau Wayland natif en est l'étage.

## Décision de Rom (2026-12-21)

Séquence arrêtée : lot 1 terminal inchangé, bureau Wayland en spike
borné ensuite. Rien transmis à SubQ pour le bureau à ce stade.

## Grille du spike, à figer avec Rom avant lancement

Questions à trancher par le spike, dans l'ordre :
1. Transport disponible sans changer le noyau K3-4 : vsock présent dans
   la config, TCP via passt vers l'hôte, ou relais par le protocole
   backend existant ? Aucune exposition réseau au-delà de l'appareil.
2. Proxy Wayland type waypipe disponible et fonctionnel en Debian 13
   ARM64 dans l'invité, connecté au compositeur Android existant ?
3. Une application graphique réelle affichée en fenêtre Android native,
   entrée tactile et clavier fonctionnelles, redimensionnement et
   rotation sans crash ni image figée.

Mesures exigées, seuils à arrêter par Rom avant le spike :
latence d'entrée médiane et p99, CPU hôte + invité au repos et sous
charge graphique, RAM supplémentaire, comportement à l'arrêt propre et
à la reprise. Audio, GPU, presse-papiers et glisser-déposer hors spike.
Verdict Go/No-Go de Rom sur mesures, pas sur impression.
