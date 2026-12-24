# Backend19 — protocole de retest d'arrêt UML (S24+ réel)

APK à tester : `DebAI-Launcher-1.22.0-UML-Backend19-exp-a4db098.apk`
(commit `a4db09833ffce191f12bf5cd06ef2b2cbaebd46b`, branche `feat/linux-runtime-experimental`)
Taille : 65 423 773 octets. SHA-256 :
`8dc3ce376391c1e9ac226ef9a35cc07b1d2f65155590ce1cc6e939887d2c6f53` — vérifier avant installation.
Certificat de signature (SHA-256) : `3a5ebf4cbaea6348b949fa317b4ff3fc91bdc05210d48f14e3af2f49d56b02f2`,
identique à celui de l'APK `b737503b` : installation par-dessus, sans désinstaller.

Objectif : vérifier que le second site de crash à l'arrêt (`dbb23f85`) est corrigé sur matériel
réel. Les plans ne changent pas (PRoot temporaire, suppression à parité fonctionnelle), mais
au quotidien les sessions OpenCode de Rom vivent sous PRoot, qui est aussi son environnement
de test indépendant pendant qu'UML se démarre à la demande : le retest ne doit donc ni
casser, ni migrer, ni rendre inaccessibles ces sessions et cet environnement.

## Le retour PRoot (vérifié dans le code)

Écran **linux** des réglages, carte de choix du backend : `[PRoot]` / `[À la demande · UML]`,
statut `UML · …` en dessous, boutons `arrêter` / `Démarrer Debian` selon la phase.

Comportement exact de la bascule (`Runtime.selectUml`) :

- Bascule vers PRoot autorisée seulement si UML est **arrêté** (phase `Idle`, affichée
  « installé · arrêté ») ou en **échec** (phase `Error`), et si aucun travail n'est en cours
  (agents, APT/Debup, vérification de mises à jour). Sinon le tap sur `[PRoot]` affiche
  « en attente » en rouge et ne bascule pas.
- UML **en marche ou en démarrage** : taper `arrêter` d'abord, attendre le statut
  « installé · arrêté », puis taper `[PRoot]`.
- UML **en échec de démarrage** : taper directement `[PRoot]`, aucune donnée à effacer ;
  le disque Debian UML et le rootfs PRoot sont séparés, la bascule ne touche ni l'un ni l'autre,
  les sessions OpenCode PRoot doivent se retrouver telles quelles.
- UML **bloqué en « Arrêt en cours »** : écart connu, voir « Limite connue » plus bas.
- Après un crash du launcher : au redémarrage, UML est arrêté (phase initiale) mais reste
  sélectionné si la préférence « à la demande » est active ; ouvrir l'écran linux et taper
  `[PRoot]` suffit à retrouver l'environnement PRoot.

Vérification concrète après bascule : l'écran linux montre l'état PRoot installé, les
sessions OpenCode existantes sont retrouvées (liste des agents/sessions comme avant
l'essai), un terminal PRoot s'ouvre et l'environnement de test répond (par exemple
`ls ~` et le contenu d'un fichier marqueur créé avant l'essai). Aucune réinstallation
ne doit être proposée.

## Préparation

1. Noter l'état de départ : backend sélectionné, RAM UML configurée, un fichier marqueur
   côté PRoot et un côté UML (nom + contenu).
2. Si un PC est disponible, brancher l'USB et lancer la capture de journaux (voir plus bas)
   avant l'installation ; sinon, noter l'heure exacte de chaque étape pour le rapport de bug.

## Étapes

### a. Installation par-dessus
Installer l'APK par-dessus la version actuelle, sans désinstaller. Ouvrir le launcher :
les widgets et l'écran d'accueil doivent être intacts. Ouvrir l'écran linux : vérifier
immédiatement que le disque Debian UML (taille affichée) et les sessions PRoot sont
toujours là, **avant** tout démarrage UML. Si Android refuse l'installation pour signature
différente : s'arrêter, ne pas désinstaller, rapporter le message exact.

### b. Démarrage UML à 2 Gio
Régler la RAM sur 2G si ce n'est pas déjà le cas (le réglage vaut pour le prochain
démarrage), sélectionner `[À la demande · UML]`, taper `Démarrer Debian`, attendre
« UML · Opérationnel ». Ouvrir le tiroir d'applications jusqu'à catalogue chargé
(applications Debian visibles). Contrôle rapide : gestionnaire de fichiers, `/root` et
« Système » non vides.

### c. Arrêt avec tiroir ouvert (le cas du crash)
Tiroir ouvert, catalogue chargé : déclencher si possible un rafraîchissement du catalogue
(rouvrir le tiroir), puis arrêter Debian (écran linux → `arrêter`) sans fermer le tiroir
avant. Critères : le launcher reste vivant, aucun dialogue de crash, le catalogue garde sa
liste précédente ou se vide proprement, le statut passe à « installé · arrêté ».
Noter le temps d'arrêt approximatif. **Puis basculer `[PRoot]` et vérifier que les sessions OpenCode et l'environnement
de test sont retrouvés, avant de resélectionner UML pour le cycle suivant.**

### d. Trois cycles démarrage/arrêt à 2 Gio
Répéter b+c trois fois au total. À chaque cycle : réussi/échoué, temps d'arrêt, et retour
PRoot vérifié après l'arrêt.

### e. Cycles après changement de RAM
Passer la RAM de 2G à 4G (écran linux, choix de mémoire ; le changement vaut pour le
prochain démarrage, l'interface affiche la mémoire active et la configurée), démarrer,
arrêter tiroir ouvert, retour PRoot vérifié. Puis retour 4G → 2G, même cycle.
Rappel : le changement de RAM n'est pas la cause démontrée du crash ; ces cycles servent à
le confirmer avec la journalisation `mem=` désormais en place.

### f. Retour PRoot et persistance
Basculer `[PRoot]` : sessions OpenCode existantes retrouvées, environnement de test
fonctionnel, fichier marqueur PRoot inchangé. Resélectionner UML, redémarrer Debian : fichier marqueur UML
inchangé (persistance du disque ext4).

### g. Cas « UML ne démarre pas » (à tester si un échec survient, sinon à simuler en lecture)
Si un démarrage échoue (statut d'échec) : ne rien effacer, taper `[PRoot]`, vérifier que
les sessions OpenCode et l'environnement de test sont retrouvés. Si la bascule affiche « en attente »,
noter la phase affichée et ce qui tournait (APT, agent, mise à jour), attendre la fin du
travail, retaper `[PRoot]`.

### h. Redémarrage sur PRoot après crash
Exigence : après un crash pendant une session UML, le launcher redémarre sur PRoot,
sans relancer UML automatiquement. Test manuel : UML démarré et « Opérationnel »,
forcer l'arrêt du launcher (Paramètres Android → Applications → DebAI-Launcher →
Forcer l'arrêt ; cela simule la mort du processus, pas un arrêt propre d'UML),
relancer le launcher. Critères : écran linux sur `[PRoot]` sélectionné, sessions
OpenCode PRoot retrouvées, environnement de test fonctionnel, UML non démarré tout
seul (statut arrêté, pas de boot en arrière-plan). Ensuite seulement, resélectionner
`[À la demande · UML]` et vérifier qu'un démarrage manuel de Debian reste possible
et que le fichier marqueur UML est intact. Dans logcat, la ligne
`UML did not stop cleanly last time; starting on PRoot` doit apparaître au redémarrage.
Si un vrai crash survient pendant les cycles c-e, ce test remplace la simulation :
constater le redémarrage sur PRoot avant toute autre manipulation.

## Règle d'arrêt

Au premier crash du launcher, ou si les sessions OpenCode PRoot / l'environnement de test
deviennent inaccessibles : **s'arrêter là**. Capturer les journaux et l'exception exacte,
noter l'étape, la phase affichée, le réglage RAM et l'heure. Ne pas réessayer à l'aveugle,
ne pas effacer de données, ne pas désinstaller.

## Récupérer les journaux sans root

La nouvelle journalisation part dans logcat, tags `uml` et `runtime` :
transitions `UML phase … -> … mem=…M configured=…M`, `UML stop requested in phase …`,
`UML start failed …` avec l'exception, et `UML memory preference …` côté `runtime`.

- Avec un PC (débogage USB activé, aucun root) :
  `adb logcat -s uml runtime` pendant l'essai, ou après coup
  `adb logcat -d -s uml runtime > debai-retest.log`.
- Sans PC : Paramètres Android → Options pour les développeurs → « Prendre un rapport de
  bug » juste après l'incident, puis partager le rapport ; les tags `uml`/`runtime` y sont.
- Le journal de la sonde UML reste dans le cache de l'app (`share/uml-probe.log`) ; il
  n'est pas directement lisible sans PC, logcat est la voie principale.

## Limite connue (écart à valider par Rom, non corrigé dans ce lot)

Si UML reste bloqué en phase « Arrêt en cours » (le processus invité ne finit pas), il
n'existe **aucune voie de retour PRoot** : la bascule est refusée tant que la phase n'est
pas `Idle` ou `Error`, et l'écran ne propose aucun bouton pendant `Stopping` (ni forcer
l'arrêt, ni basculer). Le seul recours actuel est de tuer le launcher (ou redémarrer le
téléphone), après quoi la phase repart à arrêté et `[PRoot]` redevient accessible, sans
perte de données mais sans garantie sur l'état du disque ext4 UML si l'invité écrivait.

Plus petit correctif possible (proposé, non implémenté) : un chien de garde d'arrêt —
si la phase reste `Stopping` au-delà d'un délai (par exemple 60 s), forcer `finish(failed = true)`
côté runtime et tuer le processus UML, ce qui rend la bascule PRoot possible ; ou, plus
petit encore, autoriser `selectUml(false)` en phase `Stopping`/`Error` en laissant le
processus UML finir en arrière-plan. Le premier est plus sûr pour le disque. À valider
par Rom avant implémentation, car cela dépasse le périmètre strict de ce lot.

## Grille de résultats à rapporter

| Cycle | RAM | Démarrage | Arrêt tiroir ouvert | Temps d'arrêt | Retour PRoot | Notes |
|---|---|---|---|---|---|---|
| 1 | 2 Gio | | | | | |
| 2 | 2 Gio | | | | | |
| 3 | 2 Gio | | | | | |
| 4 | 2→4 Gio | | | | | |
| 5 | 4→2 Gio | | | | | |
| Persistance | 2 Gio | | — | — | | marqueurs PRoot/UML |

Verdict Go/No-Go : Go seulement si les 5 cycles passent **et** les sessions OpenCode
PRoot et l'environnement de test sont retrouvés après chaque cycle.
