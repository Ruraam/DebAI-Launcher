# DebAI Direct graphique — exigence de performance (Rom, 2026-12-21 22:03 CET)

Rom : « Je veux que ce soit rapide et pas que pour des apps de bureau
légères. » Le spike S1/S2 donne la base mesurée (transport TCP passt
57,14 Mio/s, canal superviseur écarté à 11,88/0,11 Mio/s). Cette
réserve fige les leviers du lot performance qui suivra, par gain
attendu décroissant, chacun à prouver par mesure avant/après sur le
même protocole S2.

## Le mur en chiffres

- Image pleine 1440×3120×4 = 17,1 Mio. À 60 img/s : ~1 026 Mio/s en
  brut. Le transport actuel (57 Mio/s) couvre ~5 % de surface abîmée
  à 60 img/s, ~10 % à 30 img/s.
- Donc « rapide partout » ne viendra pas d'un réglage : il faut
  réduire les octets (compression, échelle) ou supprimer le transport
  des pixels (mémoire partagée).

## Leviers, dans l'ordre

1. **Mémoire partagée via hostfs (le saut)** : tester si un fichier
   hostfs mappé MAP_SHARED côté invité est cohérent avec le même
   fichier mappé côté Android. Le processus invité UML est un
   processus hôte : si le mmap hostfs retombe sur le vrai fichier
   hôte, les buffers wl_shm peuvent vivre dans une mémoire réellement
   partagée et seuls les signaux de dommage traversent le canal.
   Pixels à bande passante RAM, transport quasi nul. À prouver par un
   test borné : écriture invité relue côté hôte sans fsync, et
   inverse, latence de visibilité mesurée. Si hostfs ne le permet
   pas, le dire avec la preuve et passer au levier 2.
2. **Compression lz4 waypipe** : activer la feature (bindgen +
   cross-compilation liblz4 Bionic et glibc). Texte et UI : gain
   typique 5-20× ; photo/vidéo : ~1×. Coût CPU mesuré des deux
   côtés, jamais additionné hôte+invité.
3. **Échelle de rendu adaptative** : rendre à 0,5× (720×1560) divise
   les octets par 4, upscale par le GPU Android côté compositeur.
   Échelle par application ou automatique selon le débit mesuré,
   jamais imposée en silence : réglage visible.
4. **Transport passt réglé** : MTU, fenêtres TCP, Nagle coupé,
   buffers socket ; mesurer le plafond réel après réglage. Vérifier
   aussi vsock dans la config K3-4 (inventaire, pas de changement
   noyau sans arbitrage Rom).
5. **SHM sur tmpfs** : XDG_RUNTIME_DIR et /tmp invité en tmpfs pour
   éviter le writeback ext4 des buffers ; gain gratuit, à vérifier
   dans le rapport S1 (mount rapporté).
6. **Pacing et dommage** : coalescence des images à 60 Hz max,
   régions abîmées minimales, pas d'image envoyée si rien n'a changé.

## Cibles à figer avec Rom avant le lot

- Défilement plein écran d'une page web/texte : 60 img/s soutenues.
- Fenêtre applicative type bureautique : latence transport médiane
  < 20 ms.
- Vidéo plein écran : dire honnêtement ce qui est atteignable
  (échelle + compression) plutôt que promettre 60 img/s brut.

## Piste VirtIO UML (idée transmise par Rom, 2026-12-21 22:13 CET)

Vérifié : `CONFIG_VIRTIO_UML` existe en amont depuis 2019, pilote
virtio sur sockets vhost-user ; le backend reçoit l'accès aux
régions de mémoire de l'invité. C'est la voie paravirtualisée
propre : un backend vhost-user dans l'app Android mappe la RAM
invité, les buffers ne traversent plus de transport.

- Phase 1 : preuve waypipe actuelle (en cours).
- Phase 2 : lz4/threads, copies, échelle, passt réglé.
- Phase 3 : transport VirtIO mémoire partagée. Réaliste d'abord en
  dispositif virtio simple (console/vsock/custom) avec anneau en
  mémoire partagée pour les images, backend maison borné dans
  l'app ; le virtio-gpu cross-domain complet (Sommelier, rutabaga,
  crosvm) est l'horizon ChromeOS, très lourd à porter sous
  Bionic, à n'ouvrir qu'avec un arbitrage explicite.
- Phase 4 : buffers directement exploitables par le compositeur
  Android (AHardwareBuffer/DMA-BUF).
- Phase 5 : accélération GPU via Ruraam-Xclipse (dépôt
  Ruraam/Ruraam-Xclipse, lu le 2026-12-21 : Vulkan 1.4 RADV-for-
  Xclipse + Zink OpenGL 4.6/GLES 3.2 validés matériellement sur
  S24+ sous PRoot/OmaLauncher, présentation Wayland wl_shm, jusqu'à
  ~9× llvmpipe sur scène terrain 480×600, limites dites : pas de
  DMA-BUF exercé, fluidité de présentation non validée, GLIBC 2.43
  requis). Sous UML, l'invité n'a pas le périphérique DRM Xclipse :
  Ruraam-Xclipse ne peut pas tourner tel quel dans la Debian UML.
  Voies d'usage : backend virtio-gpu/Venus côté hôte s'appuyant sur
  RADV, ou composition/upscale Vulkan côté compositeur Android.
  Il ne répare ni le transport ni le rendu CPU invité à lui seul.

Condition : `CONFIG_VIRTIO_UML` n'est pas dans le noyau K3-4 gelé ;
l'activer = nouvelle variante noyau à qualifier (type K5), Go/No-Go
de Rom, K3-4 restant le noyau de référence.

## Gardes inchangées

Noyau K3-4 inchangé sauf arbitrage explicite, graphique éteint par
défaut, terminal lot 1 non régressé, gardes PRoot, compilation des
deux variantes, aucune fusion sans validation. Chaque levier :
mesure avant, mesure après, même protocole, écart aux seuils dit.
