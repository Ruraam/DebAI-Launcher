# Audit — blocage agent après probe Wayland long (2026-12-27)

## Périmètre et provenance

- Base imposée : `Ruraam/DebAI-Launcher@68a85ad531e7ad532271f0af1e11e4a4b80878a1`.
- Branche isolée : `audit/agent-probe-blockage-2026-12-27`.
- Runtime/config noyau/protocole : inchangés.
- Aucun push APKarchy, aucune CI, aucun accès appareil, aucun déploiement rootfs.
- Rootfs non accédé.

## Séquence matérielle reçue

1. Probe 8 : PASS, globals et 8 frames présentées, déconnexion propre.
2. Probe 10000 suivant : `globals-timeout`, aucune frame et aucun `get_registry` en 5 s.
3. Probe 8 suivant : aucun résultat, journal figé et activité `release_wait` arrêtée.

Cette séquence est un constat matériel rapporté, pas une reproduction locale indépendante.

## Audit du code

### Acceptation et lecture client

Dans `guest/debai-wl/agent.c` :

- `client_read()` traite `EAGAIN/EWOULDBLOCK` comme absence temporaire de données (retour 0), et EOF/erreurs comme fermeture. Lot 1 est bien présent.
- La boucle prend `polled_clients = nclients` avant `poll()`, ne traite que les entrées présentes dans ce snapshot, puis accepte les nouveaux clients après le traitement des clients déjà pollés. Le défaut antérieur de lecture d'un `revents` non initialisé pour un client accepté dans la même itération est corrigé.
- `client_close()` libère les mappings/fds des pools encore présents, les mappings de pools retirés et le socket, puis remplace l'entrée par le dernier client. La boucle traite les clients en ordre décroissant, ce qui rend ce swap compatible avec le parcours de l'instantané.
- Réserve non liée directement au blocage observé : `keyboard_id`, `pointer_id`, `pointer_surface` et `focus_surface` sont globaux et ne sont pas invalidés dans `client_close()`. Un client suivant peut donc hériter d'identifiants d'objets d'entrée périmés. C'est un défaut d'isolation d'état plausible, mais il n'explique pas à lui seul l'absence de réponse au `get_registry`, qui ne dépend pas de ces objets.

### Chemin de blocage le plus sérieux

- `tx_poll_release()` appelle directement `ioctl(tx.fd, DEBAI_WL_IOC_WAIT_RELEASE, ...)`.
- La boucle principale appelle `tx_poll_release()` au début de chaque tour, avant `poll()`, avant la lecture des clients et avant l'acceptation d'un nouveau client.
- Ainsi, toute attente dans `WAIT_RELEASE` suspend le traitement Wayland sur le thread unique de l'agent. Un client peut être connecté et avoir déjà envoyé `get_registry`, mais l'agent ne le lira pas tant que l'ioctl n'aura pas rendu la main.
- Sous charge, des slots peuvent rester occupés en attente de releases. Le chemin de l'agent ne multiplexe donc pas l'attente de release avec les sockets Wayland.

**Qualification de preuve :** le blocage du traitement des clients pendant l'appel synchrone est prouvé par le flot de contrôle. Le fait que cet appel soit précisément resté bloqué pendant la fenêtre matérielle de 5 s, et qu'il soit la cause unique de l'arrêt du flux `release_wait`, reste une hypothèse forte mais non démontrée : il manque une trace simultanée de l'état de l'ioctl/driver et de la pile du processus au moment du blocage.

Le test de capture local ne peut pas valider ce chemin : en mode capture, `tx_open()` échoue sans périphérique et `tx_poll_release()` retourne immédiatement lorsque `tx.fd < 0`. Il vérifie la logique Wayland/client, pas l'attente réelle du driver ni le chemin de releases du transport.

## Reproduction locale

- Tentative de récupération d'un checkout local pour compiler et exécuter l'agent : échec réseau, résolution DNS de `github.com` indisponible dans l'environnement d'exécution.
- Le script existant `scripts/test-debai-wl-client-idle.py` n'est pas la reproduction demandée : il teste l'acceptation, `get_registry`, EAGAIN injecté et l'idle 60 s/10 min. Il ne génère ni 10 cycles de probes Wayland 8 frames ni un probe 10000 frames avec transport actif.
- Aucun résultat de reproduction avant/après n'est donc revendiqué. Aucun test n'a été exécuté ici.

## Décision corrective

Aucun changement agent n'est appliqué.

Le correctif apparent consistant à déplacer ou à ignorer ponctuellement `WAIT_RELEASE` ne rendrait pas l'attente non bloquante. Une attente dans un thread secondaire n'est pas sûre sans évolution de la sérialisation ioctl : les autres commandes du même fd peuvent être bloquées derrière le verrou du driver. Le correctif complet exige une notification release asynchrone/pollable ou un mécanisme équivalent qui permette de multiplexer les releases et les sockets.

Cela élargit le périmètre au Lot 2 transport/driver, explicitement hors mandat. Conformément à la clause d'arrêt du mandat, je m'arrête avant cette évolution et demande un mandat distinct si Rom souhaite l'ouvrir. Je ne masque pas le défaut avec une modification agent partielle qui ne traiterait pas la séquence observée.

## Résultat de branche

- Branche : `audit/agent-probe-blockage-2026-12-27`
- Base : `68a85ad531e7ad532271f0af1e11e4a4b80878a1`
- Aucun changement de code agent ; seul ce rapport d'audit est ajouté.
- Qualification matérielle : non exécutée, appareil interdit par le mandat.
- Pour la suite matérielle, il faudra d'abord un correctif de transport/driver séparément autorisé, puis la séquence de validation demandée : 10 probes 8 avec déconnexion propre, probe 10000, puis probe 8 sans redémarrage de l'agent.
