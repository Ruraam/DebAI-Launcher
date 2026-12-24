```text
Lot 1 DebAI Direct terminal matériellement validé 9/9 (tap notification
confirmé par Rom). Rom ouvre le spike bureau Wayland borné, dans la
séquence arrêtée le 2026-12-21 : Wayland natif via proxy type waypipe
vers le compositeur Android existant, VNC écarté comme fondation.
C'est un spike mesuré avec verdict Go/No-Go de Rom, pas un lot bureau.

DÉPART ET GARDES
- Branche feat/debai-direct-spike depuis feat/debai-direct (84bcda1d).
  Le lot 1 validé ne doit pas régresser : graphique derrière un
  interrupteur expérimental éteint par défaut, terminal inchangé.
- Aucune fusion, aucune publication, rebase PR #8 interdit.
- Gardes PRoot/OpenCode du launcher intactes, vérifiées avant/après
  comme à l'étape 9. Arrêt immédiat si une garde casse.
- Noyau K3-4 inchangé. Si le transport exige un changement de config
  noyau, arrête et rapporte : c'est un arbitrage de Rom, pas un détail.
- Aucune exposition réseau au-delà de l'appareil : le transport
  graphique ne doit écouter ni sur le Wi-Fi ni sur la 5G, prouvé par
  les adresses d'écoute rapportées.

ÉTAPE S0 — PRÉALABLES, RAPPORT AVANT TOUT CODE GRAPHIQUE
1. Disque : il ne reste que 115 Mio libres sur le disque Direct de
   1 Gio. Rejoue l'agrandissement hors ligne UmlGrowth vers 2 Gio sur
   l'appareil (Debian arrêtée), avec sauvegarde et vérification ext4,
   puis boot et valeurs effectives revérifiées. C'est aussi la
   première validation matérielle de UmlGrowth, jamais rejouée.
2. Inventaire transport, faits seulement : vsock présent ou non dans
   la config K3 (CONFIG_VIRTIO_VSOCKETS / VSOCKETS), TCP invité vers
   l'hôte via passt (10.0.2.2) joignable ou non, protocole backend
   existant réutilisable ou non pour des buffers. Pour chaque option :
   disponible sans changer le noyau, débit mesuré en local, surface
   d'exposition.
3. Inventaire compositeur : ce que le compositeur Android existant
   (wayland/, wlbridge.c) attend d'un client (socket, SCM_RIGHTS,
   formats de buffers shm), et ce que waypipe sait transporter
   (paquet Debian 13 ARM64, version, dépendances, taille installée).
Rapport S0 à Rom avant S1 si un préalable échoue ou exige le noyau ;
sinon enchaîne.

ÉTAPE S1 — PREUVE
- waypipe (ou équivalent justifié) dans l'invité Debian, connecté par
  le transport retenu au compositeur Android, dans le flavor direct.
- Première application : foot, déjà dans l'image invitée. Fenêtre
  Android native, texte lisible, saisie clavier, tactile.
- Puis une application graphique non terminale légère déjà
  installable sans gros téléchargement, au choix justifié par la
  taille (pas de Firefox dans le spike).
- Redimensionnement et rotation sans crash ni image figée ; fermeture
  de la fenêtre sans tuer Debian ; arrêt propre de Debian avec une
  fenêtre graphique ouverte, ext4 propre ; reprise après arrêt non
  propre avec le graphique éteint par défaut.

ÉTAPE S2 — MESURES, SEUILS FIGÉS AVANT MESURE
Protocole écrit avant les chiffres, mesures brutes rapportées :
- Latence d'entrée (tap/clavier → pixel) médiane et p99 :
  Go si médiane < 50 ms et p99 < 100 ms.
- CPU hôte + invité au repos fenêtre ouverte : Go si < 5 % d'un cœur
  en régime établi ; sous charge (défilement continu) rapporté tel
  quel, Go si < 50 % d'un cœur côté hôte.
- RAM supplémentaire totale (hôte + invité) vs terminal seul :
  Go si < 300 Mio.
- Taille : APK et disque invité avant/après, paquets ajoutés listés.
- Arrêt propre chronométré avec fenêtre ouverte : Go si < 10 s.
Hors spike : audio, GPU, presse-papiers, glisser-déposer, bureau
complet, catalogue d'applications.

RAPPORT
S0, S1, S2 avec sorties brutes, captures, mesures et écarts aux
seuils. Verdict proposé Go/No-Go argumenté, décision à Rom. Si le
transport est le mur, dis-le franchement avec la preuve : un No-Go
propre vaut mieux qu'un bureau bancal. Le rapport étape 5 et la
porte 0 restent ouverts et ne sont pas clos par ce spike.
```
