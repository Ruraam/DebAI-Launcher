# DebAI Direct — proposition d'APK Debian sans launcher

Date : 2026-12-21
Statut : proposition préparée par Muse, **rien transmis à SubQ, rien validé par Rom**.
Base relue : snapshot local `feat/linux-runtime-experimental` à `00c7974`
(antérieur à l'étape 5 K3-4 vérifiée sur GitHub à `c9689f45`) + état mémoire
Backend19 / K3-4. Les noms de fichiers ci-dessous sont ceux du snapshot local ;
SubQ devra les reconfirmer sur la tête réelle avant tout lot.

## Demande de Rom (2026-12-21)

« Toujours en se basant sur debai-launcher j'aimerai juste la debian intégré
dans mon launcher mais qui boot dans un apk direct sans launcher »

Interprétation retenue : une application Android autonome ; on tape son icône,
Debian UML démarre, on arrive directement dans Debian. Pas d'écran d'accueil,
pas de drawer, pas de catalogue d'applications Android.

## Recommandation : un flavor `direct` dans le même dépôt, pas un fork

Trois routes comparées :

1. **Flavor `direct` dans le dépôt DebAI-Launcher (recommandée).**
   Même code moteur (`linux/UmlRuntime`, `UmlBackend`, `UmlDisk`, `UmlNet`,
   noyau K3-4), même terminal natif, mais `applicationId` distinct
   (ex. `dev.debailauncher.direct`), manifeste sans catégorie `HOME`,
   une seule activité principale. L'APK coexiste avec le launcher :
   sessions PRoot/OpenCode et disque du launcher intacts, par construction
   (sandbox Android séparée). Les correctifs noyau/moteur profitent aux deux.
   Limite honnête : au premier lot, le code launcher reste dans l'APK
   (désactivé, pas encore extrait) ; la taille ne baisse que modestement.
   L'extraction en module partagé vient ensuite, une fois l'UX prouvée.
2. **Nouveau dépôt / fork allégé.** Propre à terme, mais duplication du
   moteur et divergence des correctifs noyau dès le premier mois. Écartée
   pour démarrer.
3. **Même `applicationId` que le launcher.** Partagerait le disque Debian
   actuel, mais remplacerait le launcher et mettrait en danger l'accès
   PRoot/OpenCode. Écartée : contrainte dure de Rom.

Conséquence de la route 1 à assumer : **disque Debian propre à la nouvelle
app**, installation neuve au premier lancement. Partager le disque actuel du
launcher est impossible entre deux `applicationId` (sandbox) ; un
export/import d'image disque via le sélecteur de fichiers Android pourra
venir plus tard, hors lot 1.

## Ce que contient l'APK direct (lot 1 proposé)

- Icône « Debian » (nom de travail : DebAI Direct) → écran de boot minimal
  et honnête : état du disque, noyau, RAM et vCPU **effectifs** affichés,
  journal de démarrage lisible en cas d'échec.
- Arrivée directe dans le **terminal plein écran** Debian (terminal natif
  existant, clavier + rangée de touches spéciales).
- Réglages par défaut figés sur l'acquis validé : noyau K3-4, 4 vCPU,
  `seccomp=on`, RAM 4 Gio. Un panneau réglages minimal (accessible depuis
  l'écran de boot / bouton discret) : RAM 2/4 Gio, vCPU 1/2/4, taille du
  disque, arrêt propre, redémarrage. Pas plus.
- Premier lancement : création du disque ext4 et installation Debian par le
  bootstrap existant, allégé (voir ci-dessous), avec progression et reprise
  après échec.
- Réseau/DNS, APT fonctionnel dans l'invité. Debup/ULPM préinstallés :
  **décision de Rom** (recommandation Muse : oui, c'est l'écosystème,
  mais « juste Debian » peut vouloir dire non).
- Service au premier plan + notification avec action « Arrêter Debian ».
- Bouton retour Android : ne tue pas Debian (réduit l'app ou demande
  confirmation), jamais d'arrêt brutal silencieux.
- Récupération après arrêt non propre : au lancement suivant, écran de
  reprise explicite (démarrer / voir le journal / réinitialiser) plutôt
  qu'une boucle de boot. C'est l'équivalent, pour l'app directe, de la
  garde « redémarrage sur PRoot » du launcher : ici il n'y a pas de PRoot,
  donc la garde devient « pas de boucle de crash ».
- Permissions réduites au strict nécessaire : Internet, service au premier
  plan, notifications. Ni contacts, ni calendrier, ni micro, ni téléphonie.

## Ce que l'APK direct ne contient pas (lot 1)

- Ni launcher, drawer, widgets, thèmes, voix, catalogue d'agents,
  boutique APT/Debup graphique, gestionnaire de fichiers graphique.
- Ni PRoot : UML uniquement. (Le secours, c'est l'écran de reprise.)
- Ni bureau graphique Wayland/GPU/audio : aujourd'hui Wayland est côté
  PRoot ; un bureau Debian graphique sous UML est un chantier séparé,
  à décider après la preuve terminal. Ne pas le promettre dans le lot 1.

## Point de vigilance technique (à confirmer par SubQ sur la tête réelle)

`Runtime.kt` (~977 lignes dans le snapshot local) est le point de couplage :
il instancie launcher, widgets, voix, thèmes, Wayland PRoot **et** le
runtime UML. Le lot 1 ne doit pas le réécrire ; il doit introduire un point
d'entrée direct qui n'initialise que le sous-ensemble UML + terminal +
service, et prouver que le flavor launcher est inchangé (tests existants
verts, comportement PRoot intact). Si ce découplage exige plus qu'un lot
borné, SubQ s'arrête et rapporte au lieu d'élargir.

## Critères d'acceptation proposés (matériel S24+)

1. Installation à côté du launcher, sans le remplacer ; sessions
   PRoot/OpenCode retrouvées intactes après installation et après usage.
2. Premier lancement : installation Debian complète, arrivée au shell.
3. `nproc` = 4, RAM vue ≈ 4 Gio, noyau K3-4 identifiable.
4. `apt update` fonctionnel ; fichier créé, arrêt propre, relance,
   fichier toujours là (persistance).
5. Arrêt propre depuis la notification et depuis les réglages.
6. Arrêt non propre simulé (tuer l'app) : relance sur l'écran de reprise,
   pas de boucle, disque sain.
7. Aucune permission superflue demandée ; aucune catégorie HOME ;
   l'app n'apparaît pas comme launcher par défaut possible.

## Décisions embarquées dans cette proposition (à valider par Rom)

- Nom de travail « DebAI Direct » et `applicationId` distinct.
- Terminal d'abord, bureau graphique plus tard (chantier séparé).
- Disque neuf propre à l'app ; pas de partage avec le launcher au lot 1.
- Debup/ULPM préinstallés ou Debian nue : à trancher.
- Lot 1 = flavor dans le même dépôt, extraction en module partagé ensuite.
