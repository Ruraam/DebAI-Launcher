```text
Nouveau lot validé par Rom : DebAI Direct, un APK autonome qui boote
directement dans la Debian UML, sans launcher. Terminal d'abord, pas de
bureau graphique dans ce lot.

SÉQUENCE — À RESPECTER AVANT TOUT
Ne commence ce lot qu'après avoir terminé et rapporté la checklist
matérielle de l'étape 5 en cours. N'interromps ni cette checklist ni un
travail en cours pour DebAI Direct. Si la checklist révèle un rouge sur
les gardes PRoot, le repli ptrace ou le disque, rapporte-le et attends
l'arbitrage de Rom avant de commencer ce lot.

POINT DE DÉPART
- Dépôt Ruraam/DebAI-Launcher, branche feat/linux-runtime-experimental.
- Tête de référence connue : c9689f45 (étape 5 K3-4). Pars de la tête
  réelle au moment où tu commences et annonce-la dans ton rapport ;
  si elle a bougé depuis c9689f45, dis ce qui a changé.
- Crée une branche feat/debai-direct depuis cette tête. Commits séparés
  par tranche ci-dessous. Aucune fusion, aucun rebase de la PR #8,
  aucune publication, aucune release.
- N'installe rien sur le S24+ dans ce lot : tu livres l'APK de
  qualification avec taille et SHA-256, Rom autorisera l'installation
  et la checklist matérielle séparément, comme pour l'étape 5.

OBJECTIF PRODUIT
Icône « DebAI Direct » → écran de boot minimal et honnête → terminal
Debian plein écran. Pas d'écran d'accueil, pas de drawer, pas de
catalogue d'applications Android, pas de widgets, pas de voix, pas de
thèmes, pas de boutique graphique, pas de PRoot. UML uniquement.

TRANCHE D1 — FLAVOR ET MANIFESTE
- Nouveau flavor produit `direct` dans le même dépôt (pas un fork, pas
  un nouveau dépôt), applicationId distinct : dev.debailauncher.direct.
  L'APK doit coexister avec le launcher installé, sans le remplacer.
- Manifeste du flavor direct : aucune catégorie HOME, l'app ne doit pas
  pouvoir être choisie comme launcher par défaut ; une seule activité
  principale (boot/terminal) ; permissions réduites au strict
  nécessaire (Internet, service au premier plan, notifications).
  Toute permission supplémentaire doit être justifiée dans le rapport,
  sinon retirée.
- Le flavor launcher existant doit rester inchangé en comportement :
  mêmes tests verts, gardes PRoot intactes (redémarrage sur PRoot après
  crash, UML sur demande explicite, sessions OpenCode intactes).

TRANCHE D2 — POINT D'ENTRÉE DIRECT, SANS RÉÉCRIRE RUNTIME
- Runtime.kt mélange launcher, widgets, voix, thèmes, Wayland PRoot et
  runtime UML. N'essaie pas de le réécrire dans ce lot.
- Introduis un point d'entrée direct qui n'initialise que le
  sous-ensemble nécessaire : runtime UML (K3-4), disque, réseau/DNS,
  terminal natif, service au premier plan. Aucune initialisation
  launcher/widgets/voix/thèmes/Wayland dans le flavor direct, et
  prouve-le (journal de démarrage ou test, pas une affirmation).
- Si ce découplage exige plus qu'un lot borné, arrête-toi, rapporte la
  carte précise des couplages bloquants et le plus petit découpage
  suivant. N'élargis pas le périmètre de ta propre initiative.

TRANCHE D3 — BOOT, TERMINAL, ARRÊT, REPRISE
- Défauts figés sur l'acquis validé : noyau K3-4, ncpus=4, seccomp=on,
  RAM 4 Gio. Pas de mode ptrace dans ce lot, et aucun repli silencieux :
  si seccomp ou le SMP échoue, écran d'erreur/reprise explicite avec
  journal, jamais un démarrage dégradé présenté comme réussi.
- Écran de boot : état du disque, noyau, RAM et vCPU effectifs affichés
  (valeurs transmises au noyau, pas seulement réglages), journal lisible
  en cas d'échec.
- Premier lancement : création du disque ext4 propre à l'app et
  installation Debian par le bootstrap existant, avec progression et
  reprise après échec. Disque neuf : aucun accès, aucune migration,
  aucun partage avec le disque du launcher. Taille par défaut : reprends
  celle du launcher actuel, ne l'invente pas, et dis-la dans le rapport.
- Contenu invité : conserve ce que le bootstrap actuel installe déjà
  (dont Debup s'il y est). N'ajoute pas ULPM dans ce lot s'il n'est pas
  déjà provisionné par le bootstrap ; dis dans le rapport ce qui est
  réellement préinstallé. Aucun catalogue d'agents, aucune application
  graphique préinstallée ajoutée pour ce lot.
- Session terminal : reprends le modèle de session UML actuel, sans
  changer le modèle utilisateur de l'invité dans ce lot.
- Panneau réglages minimal : RAM 2/4 Gio, vCPU 1/2/4, arrêt propre,
  redémarrage. Redimensionnement du disque seulement si le mécanisme
  existant est réutilisable tel quel en sécurité ; sinon, rapporte la
  limitation au lieu de construire un nouveau mécanisme.
- Service au premier plan + notification avec action « Arrêter
  Debian ». Bouton retour Android : ne tue jamais Debian en silence
  (réduit l'app ou demande confirmation).
- Arrêt non propre : au lancement suivant, écran de reprise explicite
  (démarrer / voir le journal / réinitialiser), jamais de boucle de
  boot automatique.

TRANCHE D4 — APK DE QUALIFICATION ET PREUVES
- APK direct de qualification : même keystore debug persistant que les
  APK de test précédentes, taille et SHA-256 rapportés, applicationId
  et permissions vérifiés sur l'APK construite (dump du manifeste),
  absence de catégorie HOME prouvée sur l'artefact, pas sur le source.
- Comparaison honnête des tailles : APK launcher actuelle vs APK
  direct, en disant ce qui reste embarqué mais désactivé (le code
  launcher non encore extrait). Ne présente pas une baisse de taille
  que l'artefact ne montre pas.
- Protocole de checklist matérielle prêt à dérouler après autorisation
  de Rom : coexistence avec le launcher et sessions PRoot intactes,
  premier boot et arrivée au shell, nproc=4, RAM vue ≈ 4 Gio, noyau
  K3-4 identifiable, apt update, persistance après arrêt propre,
  arrêt via notification et via réglages (durées chronométrées),
  arrêt non propre simulé puis écran de reprise sans boucle.

HORS PÉRIMÈTRE, À NE PAS FAIRE DANS CE LOT
Bureau graphique Wayland/GPU/audio, extraction en module partagé,
export/import du disque du launcher, nouveau dépôt, changement de
noyau ou d'options noyau, mode ptrace, PRoot, publication, fusion,
installation sur le S24+.

RAPPORT ATTENDU
Tête de départ réelle et commits par tranche ; compteurs de tests
réels avant/après (exécutés, échoués, sautés) pour les deux flavors ;
CI verte ou rouge dite telle quelle ; preuves D1/D2/D4 ci-dessus ;
contenu invité réellement préinstallé ; limitations restantes dites
honnêtement, y compris ce qui reste embarqué mais désactivé. Aucun
résultat matériel ne doit être affirmé : la validation S24+ viendra
après, sur autorisation de Rom.
```
