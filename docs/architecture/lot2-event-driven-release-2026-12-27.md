# Lot 2 — transport événementiel des releases

Date : 2026-12-27  
Base : `68a85ad531e7ad532271f0af1e11e4a4b80878a1`  
Branche isolée : `feat/lot2-event-driven-release`

## État

Conception technique établie ; implémentation et reproduction non réalisées dans cette passe. Ce document ne constitue pas une preuve de correction. Aucun code runtime, driver, ABI ou backend n'est modifié ici.

## Constat source

Dans `guest/debai-wl/agent.c`, `main()` appelle `tx_poll_release()` avant le `poll()` des sockets Wayland. `tx_poll_release()` appelle `DEBAI_WL_IOC_WAIT_RELEASE`.

Dans `patches/uml/debai-wl-g1.patch`, le driver prend `ioctl_lock` et appelle `debwl_send_locked()` pour `WAIT_RELEASE`. Cette fonction attend la complétion VirtIO jusqu'à `DEBWL_TIMEOUT`. Le verrou sérialise également SEND et ACK. L'appel peut donc suspendre le thread qui doit accepter les clients et traiter `get_registry`, tout en empêchant les autres opérations transport d'avancer.

Dans `host/vhost/src/main.rs`, le lecteur du flux `release2` place les événements dans une `VecDeque`. Ils ne sont actuellement transmis au guest qu'en réponse à une commande `CMD_RELEASE_WAIT`.

## Architecture cible

1. Le backend hôte lit le flux `release2`, valide l'identité (slot, frame_seq), conserve l'événement dans une file bornée et signale un `eventfd`.
2. Un listener epoll du `VhostUserDaemon` consomme cet `eventfd` et publie les notifications de release sur la virtqueue d'événements déjà existante.
3. Si aucun descripteur guest n'est disponible, la release reste en tête de file. Le retour de nouveaux descripteurs par le guest réveille le traitement ; aucune release n'est supprimée pour cause de saturation.
4. Le driver reconnaît les notifications asynchrones dans son callback VirtIO, les place dans une file bornée par `DEBAI_WL_MAX_SLOTS`, puis réveille une waitqueue dédiée.
5. Le `file_operations.poll` du device annonce `EPOLLIN` lorsque la file contient une release. Un nouvel ioctl non bloquant extrait une release ; l'agent l'acquitte ensuite avec l'ACK existant.
6. La boucle principale ajoute le FD `/dev/debai-wl` à son `poll()`. Aucun appel à `WAIT_RELEASE` n'est effectué dans la boucle.

## ABI et compatibilité proposées

- Conserver les numéros et structures des ioctl ABI v2 existants, notamment SEND, ACK et WAIT_RELEASE, afin de ne pas casser l'ancien agent sur un nouveau driver.
- Ajouter une négociation explicite de capacités et un ioctl non bloquant de lecture de release. L'ABI événementielle est versionnée (v3) et annonce un bit de capacité dédié.
- Le backend et le driver échangent une version de protocole v3 ; une commande de négociation vérifie que le backend sait émettre les notifications asynchrones.
- Un agent v3 refuse de démarrer le chemin transport si le driver/backend n'annonce pas la capacité. Il ne retombe jamais silencieusement sur WAIT_RELEASE bloquant.
- L'ancien agent lot 1 garde le chemin legacy sur un ensemble cohérent driver/backend qui conserve WAIT_RELEASE. Le nouveau driver conserve cet ioctl pour compatibilité, mais l'agent v3 ne l'utilise pas.
- K5 reste le seul runtime. Aucun changement de `K5.config` n'est nécessaire ; seul le patch driver local appliqué pendant la compilation évolue.

## Invariants d'implémentation

- Une notification correspond à un couple unique (slot, frame_seq).
- Une release n'est marquée livrée côté hôte qu'après réservation effective d'un descripteur de virtqueue.
- L'absence de descripteur conserve l'événement en file ; le retour d'un descripteur relance le drain.
- La file driver peut contenir au plus une release en attente par slot vivant ; sa capacité couvre donc les 64 slots ABI.
- La lecture retire une entrée seulement après copie réussie vers l'espace utilisateur.
- ACK accepté une seule fois ; un ACK dupliqué ou périmé reste rejeté.
- Déconnexion client Wayland ne bloque ni la boucle transport ni le traitement des autres clients.
- Arrêt agent : FD listener fermé, aucune attente release en cours, slots détruits selon le chemin de fermeture existant.

## Tests requis avant toute qualification

- Tests unitaires driver : notifications simultanées, file pleine, poll avant/après notification, lecture non bloquante, copie utilisateur en échec, retrait device.
- Tests backend : notification avec descripteur disponible, absence temporaire de descripteur puis retour, release périmée, ACK unique, déconnexion du flux.
- Harnais agent : cycles répétés probe 8 / déconnexion, probe longue / probe 8 sans redémarrage, client connecté pendant releases, déconnexion pendant attente, arrêt propre.
- Mesure CPU idle avant/après sur une fenêtre identique, avec compteur d'appels WAIT_RELEASE attendu à zéro dans le mode v3.
- Vérifier que le nombre de releases publiées, lues et acquittées est identique et qu'aucun slot ne reste occupé après drainage.

## Limites de cette passe

Aucun compilateur/test local n'a été exécuté ; aucune reproduction n'a été effectuée. L'API exacte de création du listener et le comportement de drainage des virtqueues doivent être confirmés par compilation contre les versions épinglées `vhost-user-backend 0.20` et `vmm-sys-util 0.14`. Aucun résultat de performance n'est revendiqué.
