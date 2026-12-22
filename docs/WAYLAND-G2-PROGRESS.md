# G2 · prototype graphique · état d'avancement

Complète [WAYLAND-G2-ENTRY.md](WAYLAND-G2-ENTRY.md) et [WAYLAND-G1.md](WAYLAND-G1.md).
Branche `feat/debai-direct-spike`, rien n'est fusionné ni publié.

Dernier jalon fonctionnel : agent invité + entrée clavier réels, transport slot avec
géométrie et copie par régions modifiées prouvé localement, côté Android compilé et
testé unitairement. **Aucun essai sur le S24+ dans cette session : `adb devices` ne
liste aucun appareil.** La première fenêtre réelle reste donc à faire, avec la reprise
exacte en fin de document.

## Fait et prouvé

### Agent Wayland invité (`guest/debai-wl/agent.c`)

Serveur Wayland minimal écrit à la main en C, sans bibliothèque Wayland : registre,
compositeur (surfaces, régions), `wl_shm` (pools, buffers), shell xdg (surface, toplevel,
configure/ack), siège (keymap XKB, clavier, modificateurs), sortie, sous-compositeur,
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

### Transport slot de l'agent

- L'agent ouvre `/dev/debai-wl` (ou `DEBAI_WL_DEVICE`) et crée **3 slots** rotatifs de
  `stride × hauteur` arrondi à 16 Kio (plafond 64 Mio par slot, comme le pilote). Le
  quatrième slot créé serait refusé par le quota.
- Chaque trame copie dans le slot courant **l'union du dommage en attente pour ce slot**
  avec le dommage de la trame ; les autres slots accumulent ce dommage puisqu'ils sont
  plus anciens. Une trame avec un nouveau buffer et sans dommage est copiée entière.
  Aucune copie intégrale n'est faite quand seule une petite région a changé (vérifié :
  `copy=305,8 36x21` sur 700×457).
- `DEBAI_WL_CMD_READ` avec `size = stride × hauteur` et `flags` = géométrie :
  **largeur dans les 16 bits bas, hauteur dans les 16 bits hauts**, le stride exact se
  déduisant de `size / hauteur`. Le champ `flags` traverse le pilote
  (`hdr.flags = send.flags`), le backend vhost (ligne de contrôle) et arrive à
  `DirectImage`. Aucun changement du noyau n'a été nécessaire.
- Format transporté : XRGB8888 (`format=1`) seulement, le format que foot émet et celui
  que `DirectImage` présente ; tout autre format est journalisé et refusé.
- Si la géométrie grandit au-delà de la taille des slots, les anciens slots sont
  **retirés sans être détruits** (au plus 4) pour que le compositeur Android ne lise
  jamais des pages réutilisées ; ils sont libérés à l'arrêt de l'agent. Une géométrie
  plus petite réutilise les slots existants.
- L'entrée clavier vient du compositeur Android : lignes `key <evdev> <appui>` sur
  l'entrée standard de l'agent, qui émet `wl_keyboard.key` et recalcule les modificateurs
  (maj, ctrl, alt, super, verr. maj). La répétition est désactivée côté client
  (`repeat_info` 0,0) : Android répète.
- L'agent journalise chaque trame (`frame … hash=…`), chaque envoi
  (`transport: frame slot=… copy=… seq=… latency=… wall=…`) et chaque touche.

### Côté Android

- Backend vhost-user : transmet sur socket de contrôle le fd de la RAM invitée, la traduction
  GPA → offset fichier hôte (`mmap_offset + (gpa - région)`) et chaque slot contigu avec son
  hachage invité, sa **taille exacte hachée** et ses **flags de géométrie**.
- App : reçoit le fd de chaque région de RAM invitée (toutes les régions sont gardées, un slot
  est traduit depuis celle qui le contient), mappe la RAM, valide appartenance au slot,
  alignement 16 Kio de l'offset, taille et commande, compare le hachage octet par octet avec
  celui de l'invité, puis
  présente le slot au compositeur existant comme un `wl_shm` dont le pool **est** le fichier de
  RAM invitée (`wl_shm_pool` sur le fd, offset du slot dans le pool), via un client Wayland in-app.
  Sur l'appareil, le fd et la traduction sont vérifiés (`image: guest RAM fd=139 gpa=0x8d0000
  len=4285726720 file_offset=0x8d0000 map=…`) ; la présentation effective de la fenêtre et le
  MATCH du hachage côté compositeur ne sont pas encore vérifiés sur matériel.
- Le client Wayland in-app garde **une seule session** (surface xdg, siège, clavier) pendant
  toute la durée de l'affichage, au lieu d'en créer une par trame : les touches tapées entre
  deux trames ne sont plus perdues. Chaque trame crée son pool et son buffer, attend
  `wl_buffer.release`, puis les détruit. Délais bornés (2 s pour la libération, 5 s pour le
  registre et le configure) : une trame lente ne bloque pas indéfiniment.
- Entrée : `DirectImage` lie `wl_seat`, crée `wl_keyboard`, ferme le fd de keymap reçu et
  transmet chaque `key` à `DirectRuntime`, qui l'écrit dans le pty de l'agent (session
  superviseur). Le tactile et la souris ne sont pas encore transmis.
- `DirectRuntime` démarre l'agent et foot dans l'invité quand `/dev/debai-wl` existe :
  agent sur un pty superviseur, attente de `/tmp/g2-wayland-0`, puis foot avec
  `WAYLAND_DISPLAY`. Si `/dev/debai-wl` existe et que ce chemin échoue, **aucun repli vers
  Waypipe** n'est tenté ; Waypipe ne reste que pour un noyau sans `/dev/debai-wl`.
- Modifications mutualisées du compositeur, sans duplication : `mmap`/`munmap` en 64 bits,
  tailles et offsets de pool en 64 bits non signés, `storeCopy` en offset 64 bits.

### Première fenêtre matérielle (S24+, 22 décembre 2026)

APK K5 du run CI `51185984126`, tête `a19cd8d8`, SHA-256 de l'APK
`aecefa4e9ba473e7ea1ee1a2631eda9aad1f82ecabe7a254fc53c1d678f7f620`, installé
sur le S24+ par `adb install -r` (aucune désinstallation, disque Debian
conservé). Debian repris par « Démarrer quand même » (arrêt non propre de la
session précédente, journal ext4 rejoué).

Journal brut, tag `direct` :

```
graphics: debai-wl agent ready, foot requested
agent: transport: /dev/debai-wl open
agent: transport: slot id=0 size=1310720
agent: transport: slot id=1 size=1310720
agent: transport: slot id=2 size=1310720
agent: transport: frame slot=0 696x468 stride=2784 copy=0,0 696x468 seq=1 hash=1f8973854c896762 MATCH latency=3642112 ns
image: slot 0 gpa=0x5200000 file=0x5200000 696x468 stride=2784 hash guest=0x1f8973854c896762 mapped=0x1f8973854c896762 MATCH
image: configure serial=2
graphics: SurfaceView attached
graphics: SurfaceView created valid=true
graphics: SurfaceView changed 1440x3120 valid=true
wl.render: attach 1440x3120 native=…
agent: input: key code=35 press
agent: input: key code=35 release
agent: transport: frame slot=1 696x468 stride=2784 copy=0,0 696x468 seq=2 hash=b203d54be3f6b0ee MATCH latency=3518208 ns
```

La fenêtre foot (`root@(none):~#`) est affichée, mise à l'échelle 2× par le
compositeur Android, et la touche `h` envoyée par `adb shell input keyevent 36`
arrive dans l'invité et s'affiche. Latence transport mesurée (ioctl `SEND`
complet) : ~3,5–3,6 ms pour 1,3 Mio.

Preuves conservées dans `g2-first-window/` : `screen.png`, `direct.log`,
`boot.log`, `processes.txt`, `provenance.txt`.

Ce qui a débloqué la fenêtre, dans l'ordre : hash lu à l'offset fichier absolu
(et non relatif à la région), `wl_callback.done` reconnu par id d'objet,
fd dupliqué détaché, configure xdg envoyée dès le focus avec la taille de
sortie, et SurfaceView forcée à un dessin (`invalidate`) pour que son
`mHaveFrame` passe.

Après ce jalon, sur la même session matérielle : l'acquittement des slots est
vérifié sur l'appareil (`transport: slot 0 released by the compositor`) ; l'essai
sous charge (corruption/tearing, trames perdues) reste à faire.
Le pointeur (tactile/souris) a été câblé jusqu'à l'agent : les événements
`motion`, `button` et `axis` du compositeur Android arrivent bien (`agent: motion`,
`agent: axis`). Mais `wl_pointer.enter` fait cesser les redessins de foot,
reproduit localement : foot reste en `epoll_wait` sans plus committer sa surface
principale. L'injection pointeur est donc retenue (aucun événement envoyé sans
enter) tant que ce point n'est pas compris ; le clavier n'est pas affecté.
Tactile et souris restent à faire.

### Preuve locale du transport (sans S24+)

`scripts/test-debai-wl-agent.sh` construit l'agent et un faux `/dev/debai-wl`
(`guest/debai-wl/fake-debai-wl.c`, LD_PRELOAD : ioctls CREATE/SEND/DESTROY et mappings
à stride 4 Gio sur mémoire anonyme), lance foot, injecte cinq touches et vérifie :

- géométrie 700×457 reçue dans `flags` ;
- première trame copiée entière, puis au moins une trame réutilisant un slot avec une
  copie partielle de dommage ;
- hachage du slot égal au hachage de la trame source pour chaque envoi.

Sortie de la dernière exécution : `transport frames checked: 6` puis
`test-debai-wl-agent: ok`. Ce faux périphérique ne prouve pas le pilote ni le backend :
il prouve la logique de slot, de dommage, de géométrie et de synchronisation de l'agent.

Test unitaire Android : `SlotGeometryTest` (décodage largeur/hauteur/stride, refus des
géométries vides ou incohérentes), vert.

### Comptage des copies

Pour une trame pleine de 696×468 (1 302 912 octets) :

| Étape | Copie | Octets |
| --- | --- | --- |
| foot dessine dans son pool `wl_shm` | rendu, pas une copie de trame | - |
| agent : pool foot → slot debai-wl | **1 copie d'ingestion**, seulement le dommage | ~3 Kio typique (36×21×4), 1,3 Mio en pleine trame |
| pilote noyau : liste sg des pages du slot | 0 | 0 |
| backend vhost : hachage FNV | 1 lecture-copie dans un tampon de 64 Kio | 1,3 Mio |
| DirectImage : `mmap` de la RAM invitée + FNV | 0 copie (lecture sur le mapping) | - |
| compositeur Android : ShmBuffer → PixelStore | **1 copie de composition** | 1,3 Mio |
| WindowRenderer : PixelStore → SurfaceView | **1 copie de présentation** | 1,3 Mio |
| SurfaceFlinger | composition GPU, hors CPU de ce chemin | - |

**Transport invité → Android : zéro copie** (les mêmes pages physiques sont lues par
le compositeur via `wl_shm` sur le fd de RAM invitée). **Rendu de bout en bout : pas
zéro copie** - ingestion partielle, staging du compositeur et blit de présentation,
plus la lecture de hachage du backend. Supprimer la copie d'ingestion demanderait un
`wl_shm` de l'agent adossé directement aux slots.

### Trois échecs préexistants de la suite Direct

Reproduits dans un worktree propre sur la base `14b13fb2` (21 tests ciblés, 3 échecs),
donc pas des régressions G2 :

- `CommentPolicyTest.commentsOnlyShrink` : la baseline de commentaires n'a pas d'entrée
  pour les fichiers ajoutés par la branche (`guest/debai-wl/agent.c`, `DirectImage.kt`…),
  qui avaient déjà des commentaires de protocole avant ce lot.
- `WebSocketConnectTest.fallsBackQuickly` : `java.net.SocketTimeoutException: no answer
  from 192.0.2.1 in 15000 ms`, déjà consigné pour ce proot.
- `TerminalSessionTest.typesAndPressesKeys` : `AssertionError: expected:<0> but was:<129>`,
  instabilité sous charge (il passe seul sur la tête courante).

## Reste à faire pour la preuve matérielle

1. ~~Câbler la sortie de l'agent vers `debai-wl`~~ (fait localement : slot, géométrie dans
   `flags`, dommage ; à confronter au vrai pilote).
2. ~~Entrée clavier Android → agent~~ (fait en code : siège DirectImage → pty superviseur →
   siège de l'agent ; à confronter au vrai compositeur). Tactile et souris restent à faire.
3. ~~Lancer foot dans l'invité contre l'agent et vérifier la fenêtre native~~ (fait) ;
   restent rotation/redimensionnement, arrière-plan/reprise, écran éteint/rallumé,
   fermeture/réouverture sans redémarrer Debian, deux clients, arrêt propre fenêtre ouverte.
4. Mesures et rapport G2 complets (protocole avant chiffres, seuils déjà définis dans
   [WAYLAND-G0.md](WAYLAND-G0.md) §7 : latence transport médiane < 50 ms, p99 < 100 ms,
   CPU au repos < 5 %, CPU hôte sous charge < 50 %, RAM supplémentaire < 300 Mio, arrêt
   propre fenêtre ouverte < 10 s ; la latence entrée → affichage reste NON MESURÉE sans
   instrumentation adaptée).

## Reprise exacte sur le S24+

État de départ : branche `feat/debai-direct-spike`, dernier jalon local
`a1e0472c` (« G2 agent: frames go through debai-wl slots with the geometry in flags… »),
suivi des correctifs Android et de ce document (voir `git log`).

```sh
# 1. outils invités et backend
scripts/fetch-debai-wl-agent.sh
scripts/fetch-debai-wl-test.sh
scripts/fetch-vhost.sh

# 2. APK de la variante expérimentale K5
#    Actions > UML probe APK > Run workflow > variant=K5 (branche poussée)
#    artefact debai-direct-apk

# 3. installation (seulement avec l'accord de Rom pour toucher l'appareil)
adb install -r app-direct-debug.apk

# 4. dans l'app : démarrer Debian, puis Réglages > Graphique > activer
#    journal attendu, tag direct de logcat :
#      virtio: virtio_uml.device=…:3736735745
#      transport: /dev/debai-wl open
#      transport: slot id=… size=…
#      graphics: debai-wl agent ready, foot requested
#      transport: frame slot=… copy=…
#      image: slot … MATCH
# 5. dès que foot s'affiche et accepte la saisie :
#      scripts/g2-evidence.sh g2-first-window
#      (capture d'écran, logcat direct, boot.log, hostfs, processus et provenance)
#      git commit (marqueur intermédiaire) AVANT de continuer
```

Contrôles de garde avant de toucher l'appareil : `adb devices` ne doit montrer qu'un
appareil, aucun processus fantôme (`ps -A | grep -E 'foot|debai-wl-agent|debai-vhost|libuml'`),
et aucune modification des réglages Android d'origine. Si `/dev/debai-wl` est absent du
noyau installé, c'est que l'APK n'est pas la variante K5 : ne pas continuer avec Waypipe en
croyant tester debai-wl.

## Verdict proposé

Pas de Go pour G3 : la première fenêtre foot sur S24+ est acquise, avec saisie, mais les
mesures du §7 de [WAYLAND-G0.md](WAYLAND-G0.md) (latence transport/composition/
entrée → affichage, CPU, RAM, arrêt propre fenêtre ouverte), le cycle de vie et la
comparaison Waypipe ne sont pas encore faits. Le transport slot, la géométrie, le dommage,
l'entrée clavier Android → agent et la présentation sont prouvés sur matériel.

## Limites connues

- Un seul client Wayland à la fois dans l'agent pour l'instant (`MAX_CLIENTS` > 1 mais l'entrée
  ne cible que `clients[0]`).
- Pas de presse-papiers fonctionnel, pas de décoration gérée, pas de fractional scaling, pas de
  text input : foot s'en passe, d'autres applications non.
- L'acquittement compositeur → agent existe (le slot n'est réutilisé qu'après
  `wl_buffer.release` relayé par `DirectImage`), mais l'anneau reste borné à 3 slots : au-delà,
  les trames sont perdues (journalisées) plutôt que réécrites.
- Pointeur neutralisé : `wl_pointer.enter` bloque les redessins de foot ; tactile et souris
  ne sont donc pas encore fonctionnels.
- L'agent copie la trame de l'application vers le slot (une copie d'ingestion) ; le transport
  Debian → Android est à zéro copie, la composition et l'upload GPU suivent le compositeur
  existant.
- Le contrôle de hachage compare le hachage calculé par le backend sur la RAM invitée à
  celui que `DirectImage` recalcule sur le même mapping : il prouve la traduction et la
  présentation des octets, pas l'identité avec le contenu que l'application a dessiné (le
  hachage de l'agent, lui, est journalisé séparément).
- Le pool `wl_shm` est adressable sur 31 bits : un slot à un offset supérieur serait refusé.
- Le backend hache chaque envoi (lecture intégrale par tranches de 64 Kio) : ce coût est
  compris dans la latence transport journalisée, pas encore mesuré séparément sur matériel.
- Échecs préexistants de la branche, non rejoués ici : `CommentPolicyTest` (la baseline de
  commentaires n'a pas d'entrée pour les nouveaux fichiers de la branche, dont
  `guest/debai-wl/agent.c`), `WebSocketConnectTest.fallsBackQuickly` et parfois
  `TerminalSessionTest.typesAndPressesKeys` ; `lintDirectDebug` a 3 erreurs `RestrictedApi`
  dans `DirectActivity.kt`. Aucun n'est dans les fichiers modifiés par ce lot.
