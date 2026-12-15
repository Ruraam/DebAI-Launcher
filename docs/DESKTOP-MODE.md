# Mode Desktop Wayland imbriqué — extension future (hors Phase 1)

> Statut : **PLANNED — conception seulement**. Aucun code, aucun paquet de
> bureau dans le rootfs minimal de Phase 1. Ce document fige les interfaces
> à préserver dès maintenant pour ne pas bloquer cette évolution.

## 1. Objectif

Deux modes partageant le même rootfs Debian PRoot, les mêmes paquets
APT/Debup et les mêmes données utilisateur :

- **Mode Launcher** (actuel) : le compositeur Kotlin du launcher sert
  chaque application Linux dans sa propre fenêtre/tâche Android.
- **Mode Desktop** (futur) : un compositeur Wayland complet tourne
  **dans le guest**, imbriqué, et s'affiche dans une activité Android
  plein écran (ou une fenêtre). Les applications Linux se connectent
  alors à *ce* compositeur, pas à celui du launcher.

Compositeurs envisagés, dans l'ordre de validation : Weston (validation
initiale), Sway, Labwc, Wayfire, KDE Plasma Wayland, BubbleWM à terme.
Tous existent en Debian 13 pour arm64 sauf BubbleWM (projet tiers :
via Debup seulement si un `.deb` arm64 est publié).

Aucun de ces paquets n'est installé dans le rootfs de Phase 1 : ils
s'installent à la demande via APT/Debup quand la fonctionnalité sera
implémentée, exactement comme les autres applications.

## 2. Isolation des sessions (exigence d'architecture)

Deux compositeurs ne doivent jamais partager un socket, un bus ou un
cycle de vie. Le point de départ est le code actuel :

- Le socket du launcher est fixe : `wayland-0` dans le runtime bindé
  (`Proot.kt:24-25`, `WAYLAND_DISPLAY=wayland-0` injecté l.217).
- Le runtime XDG est unique : `/run/user/0` → `files/xdg` (`Proot.kt:289`).
- Le bus de session unique : `unix:path=/run/user/0/bus` (`SessionBus.kt:57`).
- Les démons sont supervisés un par un (`SessionBus`, `AudioBridge`
  PulseAudio) avec backoff — pattern à réutiliser pour un compositeur imbriqué.

Design cible (à implémenter plus tard, pas en Phase 1) :

| Élément | Mode Launcher (actuel) | Mode Desktop (cible) |
|---|---|---|
| `WAYLAND_DISPLAY` | `wayland-0` | `wayland-1` (ou nom de session dédié) — **ne jamais réutiliser 0** |
| Socket imbriqué | — | Servi par le compositeur guest (Weston/Sway…) dans un sous-répertoire du runtime, ex. `/run/user/0/debai-wayland-1` |
| `XDG_RUNTIME_DIR` | `/run/user/0` | Sous-répertoire par session, ex. `/run/user/0/debai-desktop` (bind encore à décider : même bind racine avec sous-dossiers, ou second bind dans `files/xdg-desktop`) |
| Bus D-Bus | `/run/user/0/bus` (supervisé) | Bus **distinct** par session (`…/debai-desktop/bus`), supervisé par la même classe avec un paramètre path différent ; les deux bus ne se parlent pas |
| Env par processus | Construite en un seul endroit (`Proot.command()`) | Paramétrer la construction par environnement de session (display, runtime dir, bus address, `XDG_SESSION_TYPE`, backend) plutôt que de dupliquer la commande |
| Cycle de vie | Compositeur = le processus launcher lui-même (pas de process guest) | Compositeur guest = processus PRoot supervisé comme PulseAudio/D-Bus, avec `stop()` propre, redémarrage avec backoff, et kill de l'arbre à l'arrêt du mode |
| Entrées | `wl_seat` du serveur Kotlin, keymap compilée | À arbitrer : soit le compositeur imbriqué reçoit les entrées Android via le launcher (relais), soit via un protocole de bureau à distance/evdev virtuel. **Décision à ne pas prendre en Phase 1** ; l'exigence dès maintenant : rien dans `wayland/` ne doit supposer qu'il n'existe qu'un seul affichage guest |
| Sortie/affichage | `WindowRenderer` par fenêtre, `wl_output` | Une activité plein écran hébergeant la surface du compositeur imbriqué (via un client Wayland du launcher vers wayland-1, ou un rendu hors protocole — à prototyper) |
| Audio | PulseAudio unique (pipe-sink) | Partagé entre les modes (un seul daemon) : la session desktop doit utiliser le même serveur Pulse, pas en lancer un second |

## 3. Contraintes à préserver dès la Phase 1

1. **Ne pas graver `wayland-0` / `/run/user/0` / l'adresse du bus dans
   des dizaines d'endroits** : l'objectif est qu'ils passent par
   `Proot` (constantes déjà centralisées : `GUEST_RUNTIME_DIR`,
   `waylandSocket`, `SessionBus.ADDRESS`). Toute nouvelle fonctionnalité
   Phase 1+ qui a besoin d'un display doit demander un nom de session
   plutôt qu'ajouter un littéral.
2. **Ne pas installer de compositeur ni de session graphique dans le
   rootfs minimal** (paquets disponibles dans les dépôts, installables
   à la demande).
3. Le rootfs doit rester **sans dépendance à un compositeur** : `foot`,
   les apps GTK/Qt et Debup fonctionnent indifféremment contre
   `wayland-0` (launcher) ou `wayland-1` (desktop) par simple variable
   d'environnement.
4. Aucune application ne doit supposer que son socket Wayland est
   persistant entre deux modes.

## 4. Samsung DeX / écran externe (validation future)

- Objectif : fenêtre desktop sur écran externe (DeX ou affichage
  secondaire Android), clavier/souris physiques routés vers la session
  desktop, pas vers le launcher.
- Contraintes connues à investiguer le moment venu (aucune décision en
  Phase 1) : API Android d'affichage secondaire (`Presentation`,
  `DisplayManager`), routage des `KeyEvent`/souris par display,
  restrictions DeX (accès aux API selon version Android/UI), et le fait
  que le keymap XKB actuel est compilé pour un seul layout `us`.
- Critère de réussite futur (pas Phase 1) : la même session Debian,
  les mêmes apps ouvertes, vues en mode launcher (fenêtres individuelles)
  ou en mode desktop (compositeur imbriqué), sans réinstallation.

## 5. Ordre de validation envisagé (après Phase 5, hors feuille de route actuelle)

1. Weston headless/imbriqué minimal : prouver socket isolé + une app.
2. Sway ou Labwc : bureau utilisable au clavier/souris.
3. Wayfire / KDE Plasma : effets et intégration.
4. BubbleWM : quand un packaging arm64 propre existe.
5. DeX/écran externe sur un Galaxy S24+. **PLANNED** — aucun de ces
   jalons n'est engagé par la Phase 1.
