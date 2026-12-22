# G2 · prototype graphique · état d'avancement

Complète [WAYLAND-G2-ENTRY.md](WAYLAND-G2-ENTRY.md) et [WAYLAND-G1.md](WAYLAND-G1.md).
Branche `feat/debai-direct-spike`, rien n'est fusionné ni publié.

## Fait et prouvé

### Agent Wayland invité (`guest/debai-wl/agent.c`)

Serveur Wayland minimal écrit à la main en C, sans bibliothèque Wayland : registre,
compositeur (surfaces, régions), `wl_shm` (pools, buffers), shell xdg (surface, toplevel,
configure/ack), siège (keymap XKB, clavier, répétition, modificateurs), sortie, sous-compositeur,
gestionnaire de data device.

Preuve locale (proot Debian, foot 1.21 standard non modifié) :

```
agent listening on /tmp/g2-wayland-0
frame surface=3 buffer=48 700x457 stride=2800 format=1 hash=d247b222c59da3c3
frame surface=3 buffer=51 700x457 stride=2800 format=1 hash=9572e77f73112879
```

La trame capturée montre le terminal rendu par foot (`root@localhost:~/work/debai-src#`), puis,
après injection clavier via le siège, `root@localhost:/tmp# echo hi`. foot émet ses
avertissements habituels pour les interfaces optionnelles absentes (presse-papiers primaire,
activation XDG, fractional scaling, curseurs serveur, icône de toplevel, text input) et
fonctionne.

### Côté Android

- Backend vhost-user : transmet sur socket de contrôle le fd de la RAM invitée, la traduction
  GPA → offset fichier hôte (`mmap_offset + (gpa - région)`) et chaque slot contigu avec son
  hachage invité.
- App : reçoit le fd, mappe la RAM, valide appartenance au slot, alignement 16 KiB,
  taille et commande, compare le hachage octet par octet avec celui de l'invité, puis présente
  le slot au compositeur existant comme un `wl_shm` dont le pool **est** le fichier de RAM
  invitée (`wl_shm_pool` sur le fd, offset du slot dans le pool), via un client Wayland in-app.
  Sur l'appareil, le fd et la traduction sont vérifiés (`image: guest RAM fd=139 gpa=0x8d0000
  len=4285726720 file_offset=0x8d0000 map=…`) ; la présentation effective de la fenêtre et le
  MATCH du hachage côté compositeur ne sont pas encore vérifiés (deux bugs corrigés depuis,
  dernière campagne interrompue par la mort du backend).
- Modifications mutualisées du compositeur, sans duplication : `mmap`/`munmap` en 64 bits,
  tailles et offsets de pool en 64 bits non signés, `storeCopy` en offset 64 bits.

## Reste à faire pour la preuve matérielle

1. Câbler la sortie de l'agent vers `debai-wl` : l'agent copie la région modifiée dans son slot
   et envoie la requête (la géométrie largeur/hauteur/stride voyage dans `flags`), au lieu
   d'écrire des PPM.
2. Entrée : transmettre clavier/tactile/souris du compositeur Android vers l'agent (via le
   superviseur ou le backend), et non plus par stdin.
3. Sur l'appareil : lancer foot dans l'invité contre l'agent, vérifier la fenêtre native,
   rotation/redimensionnement, arrière-plan/reprise, écran éteint/rallumé,
   fermeture/réouverture sans redémarrer Debian, deux clients, arrêt propre fenêtre ouverte.
4. Mesures et rapport G2 complets (protocole avant chiffres, seuils déjà définis).

## Limites connues

- Un seul client Wayland à la fois dans l'agent pour l'instant (`MAX_CLIENTS` > 1 mais l'entrée
  ne cible que `clients[0]`).
- Pas de presse-papiers fonctionnel, pas de décoration gérée, pas de fractional scaling, pas de
  text input : foot s'en passe, d'autres applications non.
- L'agent copie la trame de l'application vers le slot (une copie d'ingestion) ; le transport
  Debian → Android est à zéro copie, la composition et l'upload GPU suivent le compositeur
  existant.
- `WebSocketConnectTest.fallsBackQuickly` échoue aussi sur la version de référence dans ce
  proot (déjà consigné dans WAYLAND-G2-ENTRY.md).
