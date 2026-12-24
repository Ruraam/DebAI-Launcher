# S1-ter — procédure finale de qualification OmaMobile sous UML (DebAI-Direct)

**Statut des autorisations** : GO documentaire uniquement (Rom, 2026-12-24). Aucun GO de génération, build, installation ou test n'est inclus. S2 reste NO-GO. Ce document ne lance pas S1-ter.

**Doctrine** : OmaMobile est le produit cible. Arch/Omarchy est son socle invité. DebAI-Direct fournit le moteur UML réutilisé tel quel. Debian est un projet déjà réalisé, pas la cible. Objectif immédiat : qualifier le démarrage **headless** d'une image OmaMobile sous UML — pas une simple VM Arch de démonstration.

Bases épinglées :

| Élément | Référence |
|---|---|
| DebAI-Direct | `feat/debai-direct` @ `84bcda1dca5b995bc59f2acf058390f4f96d8fe4` |
| Branche banc S1 | `feat/omamobile-uml-s1` @ `680a4fafce8e421812fe132178d56e9c3797163b` |
| Launcher / G2 | `main` @ `a336218c…` / `feat/debai-direct-spike` @ `6d5635e6…` (intacts) |
| OmaMobile audité | `f3aeb4b79a40a16c2b2f149f56b83c21af7ddb7c` ; tête distante au moment de l'audit `0abae365dc980cf8b0531dbd43cb5b54ff49a92e` (delta prouvé sans effet sur rootfs/shell/noyau partagés : 13 fichiers sensibles identiques) |

Preuves : **[CODE]** lecture des sources ci-dessus · **[EXP]** mesuré lors des sessions S0/S1/S1-bis antérieures · **[DÉCLARÉ]** docs amont · **[INCONNU]** sans preuve à ce jour.

## CT1 — Identité et nommage du disque

Le code pointe toujours sur le nom historique `debian13.ext4`. Correspondance exacte, par composant :

| Composant | Chemin | Rôle |
|---|---|---|
| Code | `UmlDisk.kt:108-113` : `legacy = dir/debian13.ext4`, `active = dir/debian13/`, `target = legacy si présent sinon active/debian13.ext4` | sélection du fichier disque |
| Runtime banc | `DirectPolicy.kt:27-28` : `dir = files/s1/uml` (flavour `s1`) ; `DirectBoot.kt:59` : `rootfs = disk.target` ; `UmlKernel.kt:40` : `ubd0=<ce chemin>` | `root=/dev/ubda` |
| Appareil (privé) | `/data/data/dev.debailauncher.s1/files/s1/uml/debian13.ext4` | emplacement effectif du disque cible |
| Staging appareil | `/data/local/tmp/debian13.ext4` (+ `.gz`) | copie de livraison temporaire avant `run-as cp` |
| Hôte de préparation | `omamobile-arch.ext4` (nom de travail ; copie locale `arch-s1.img`) | identité par contenu |

**Règles CT1** :

1. Le **nom de fichier ne dit rien du contenu**. Dans tous les rapports, le disque cible est désigné « image OmaMobile/Arch », jamais « disque Debian ». La mention du chemin historique n'apparaît qu'en correspondance code (table ci-dessus).
2. L'**identité est le SHA-256** du contenu, revérifié à chaque transfert. Référence actuelle **[EXP]** : image Arch préparée (base ALARM + perl + superviseur), `e43b51e39f2f383cfb20353742c131ce7b9338cccb6308138a74686ca90053f8`, 8 589 934 592 octets, label ext4 `archs1`, blocs 4096 — déjà livrée dans le privé S1 (SHA revérifié sur l'appareil, ext4 `clean`, jamais montée par un invité). Cette image n'est **pas conforme à la recette v2** de la présente procédure (voir CT2/CT4) : elle reste la référence de contenu S1-bis, un nouveau SHA sera émis par la génération v2.
3. Aucun renommage de code sans GO distinct. La conformité v2 ne requiert aucun renommage : seul le contenu change.
4. Ne jamais mélanger avec le disque Direct (`files/direct/uml/…`, contenu Debian signé téléchargé) : répertoires distincts, SHA distincts, jamais copiés l'un sur l'autre.

Autres chemins de référence (journal app `files/direct/boot.log` — nom historique conservé par le code, contenu = journal du banc ; socket superviseur `files/s1/uml/supervisor.sock` ; médias `files/s1/uml/supervisor.ubd` et `init.ubd`).

## CT2 — Arbitrage réseau : propriétaire unique

Constat **[CODE]** :

- L'hôte configure le réseau **après** le `hello` du superviseur, dans les deux modes : `DirectBoot.kt` exécute `umlNetConfigScript` via le superviseur puis exige `exit == 0`. Le script (`UmlDiagnostics.kt`, fonction `umlNetConfigScript`) fait, sur `vec0` : lien up, `10.0.2.15/24`, route défaut `10.0.2.2`, IPv6 `fd00::2/64` via `fe80::1`, puis écrit les DNS hôte dans `/etc/resolv.conf` (`>` puis `>>`). Ses auto-contrôles internes visent `deb.debian.org` : ce ne sont **pas** les preuves retenues ici.
- Le lanceur réseau est `libumlrun` + passt (`UmlKernel.kt:63-70`), MAC `02:00:00:00:00:01`, DNS hôte injectés.
- Image Arch de base **[CODE]** : `systemd-networkd` activé avec deux fichiers stock `en.network` (`Name=en*`, DHCP) et `eth.network` (`Name=eth*`, DHCP) — **`vec0` ne匹配 aucun des deux** : networkd laisse donc `vec0` non gérée par défaut. `systemd-resolved` activé, `/etc/resolv.conf` → symlink vers `/run/systemd/resolve/resolv.conf`. NetworkManager absent de la base minimale ; présent et activé (avec networkd) dans l'image OmaMobile complète amont (`rootfs/build-inside:221`).
- Risques de concurrence si rien n'est tranché : NM réclamerait `vec0` ; un fichier `.network` ajoutée pour `vec0` ferait doublon DHCP/statique ; resolved réécrit son `resolv.conf` et peut écraser l'écriture du script hôte (qui suit le symlink) ; `networkd-wait-online` peut retarder la cible `network-online` sans rapport avec le banc.

**Décision CT2 — propriétaire unique : le script réseau hôte (configuration statique de `vec0`).**

Recette d'image v2 en découlant :

1. Aucun fichier `.network` pour `vec0` ; les fichiers stock `en/eth` restent sans effet sous UML (aucune interface de ce nom).
2. `systemd-resolved` **masqué** ; `/etc/resolv.conf` remplacé par un **fichier régulier vide** dans l'image (le script hôte y écrit les DNS ; plus de symlink, plus de réécriture concurrente).
3. `NetworkManager` **masqué** dans toute image complète (absent dans la minimale : `is-enabled` = « No such file », à enregistrer comme N/A conforme, pas comme échec).
4. `systemd-networkd` reste **activé** (preuve que la pile réseau systemd fonctionne sous K3) mais non-propriétaire de `vec0` ; `networkd-wait-online` n'est tiré par aucune unité du banc — s'il apparaît en échec, voir la liste fermée CT4.

**Preuves exigées dans l'invité** (la présence d'un `.network` ou d'un service actif ne suffit jamais) :

- `ip addr show vec0` : `10.0.2.15/24` et `fd00::2/64` présents, lien up ;
- `ip route` : défaut via `10.0.2.2` (v4) et `fe80::1` (v6) ;
- `cat /etc/resolv.conf` : exactement les DNS journalisés côté hôte au boot (`network dns4=…`) ;
- `getent hosts archlinuxarm.org` : résolution effective aboutie ;
- `ping -c1 -W2 10.0.2.2` : joignable ;
- `systemctl is-enabled` / `is-active` de networkd, resolved, NetworkManager : états conformes à la décision ci-dessus, relevés dans le journal de qualification.

## CT3 — Mode Shell interdit pour la qualification OmaMobile

**[CODE]** État actuel du banc (`680a4faf`) :

- Défaut par flavour : `Systemd` pour `s1`, `Shell` sinon (`DirectPolicy.kt:20-21`).
- Le sélecteur reste accessible dans les Réglages du flavour banc, les deux modes proposés (`DirectActivity.kt:285-293`), valeur persistée en préférences — **faille procédurale** : un basculement manuel en Shell sur une image Arch échoue au stage d'installation Debian (dpkg absent) et invaliderait silencieusement un run.
- Branche systemd du script d'init : montages puis `exec /usr/lib/systemd/systemd`, **aucun dpkg, aucune lecture des médias** (`UmlDiagnostics.kt`, branche `Systemd`).

**Règles CT3 (procédure, sans modification de code)** :

1. Seul le mode **Systemd** est autorisé pour toute qualification OmaMobile. Toute exécution en mode Shell invalide le run concerné : on recommence la séquence depuis le boot n°1, le disque étant alors à revalider (SHA + ext4) avant tout nouvel essai.
2. Un run n'est valide que si le journal de démarrage prouve l'exécution effective de systemd, par les trois marqueurs suivants, tous requis :
   - marqueur de stage émis par l'app après l'exec (`UML_BACKEND_STAGE_SYSTEMD_EXEC` puis `UML_BACKEND_HELLO_OK`) ;
   - lignes console systemd relues dans le journal (`Welcome to Arch Linux ARM`, `Reached target multi-user.target` ou `basic.target`) ;
   - dans l'invité : `ps -p 1 -o comm=` = `systemd`.
3. **Garde anti-provisionnement Debian** (la raison pour laquelle le mode Shell ne peut de toute façon rien installer) : `provisionsFromAsset("s1") == false` (`DirectPolicy.kt:25`) → `DirectRuntime.provision()` sort en erreur **avant** tout appel au chemin d'installation Debian (`ensureInstalled`, téléchargement signé). Double garde de fond : la branche systemd du script d'init ne référence ni dpkg ni les médias `ubd*`.
4. Correction de code souhaitable (hors de ce document, GO distinct requis) : ne pas exposer le mode Shell dans le flavour produit. En l'attente, la manipulation du sélecteur pendant une qualification est une faute de protocole consignée au rapport.

## CT4 — Unités systemd en échec : liste fermée avant exécution

Inventaire de départ **[CODE]** (image Arch préparée, `arch-root/etc/systemd/system/`) : `multi-user.target.wants` = debai-uml-supervisor (ajouté), remote-fs.target, sshd, systemd-networkd ; `sysinit.target.wants` = systemd-network-generator, systemd-resolved, systemd-timesyncd ; `getty.target.wants` = getty@tty1 ; `network-online.target.wants` = systemd-networkd-wait-online ; cible par défaut = `graphical.target` (cible fournie par le paquet systemd, **à corriger en recette v2 : `default.target` → `multi-user.target`**, aucun display manager n'existant sous UML).

### Critiques — doivent être `active` (échec ou inactivité = arrêt immédiat du run)

`systemd-journald.service`, `systemd-udevd.service`, `systemd-tmpfiles-setup.service`, `dbus-broker.service`, `systemd-logind.service`, `systemd-networkd.service`, `debai-uml-supervisor.service` ; cibles `sysinit.target` et `multi-user.target` atteintes. Justification : journal (preuve), périphériques (tty série du superviseur, `vec0`), bus système (contrôle des services), session (logind), réseau (décision CT2 : présent mais non-propriétaire), canal de contrôle (superviseur).

### Masquées — doivent être `masked` dans la recette v2 (actives ou en échec = recette non conforme)

`systemd-resolved.service` (CT2 : le script hôte est l'unique rédacteur de `resolv.conf`), `systemd-oomd.service` (PSI absent du noyau K3 — déjà masqué dans l'image préparée), `sshd.service` (aucun usage au banc ; surface supprimée), `NetworkManager.service` (image complète uniquement ; absent = N/A dans la minimale), `sddm.service` (absent dans la minimale ; masqué si l'image complète le contient).

### Échecs tolérés — liste exhaustive pré-registrée

| Unité | Justification technique | Plafond |
|---|---|---|
| `getty@tty1.service` | UML n'a pas de couche VT (`con0` série seul) ; l'instance autovt tty1 peut échouer sans conséquence pour les preuves (console portée par le canal série/journal) | échec de cette seule instance ; un échec `serial-getty@ttyS0` n'est **pas** couvert |
| `systemd-timesyncd.service` | pas de source NTP garantie au boot banc ; l'horloge hôte est déjà correcte (preuve par comparaison `date` hôte/invité) | uniquement si le journal motive réseau/serveur injoignable ; un crash d'unité n'est pas couvert |
| `systemd-networkd-wait-online.service` | conséquence directe de CT2 (`vec0` volontairement non gérée par networkd) si une unité la tire | timeout uniquement ; elle ne doit être requise par aucune unité critique |

### Règle de décision

À l'instant de capture (hello obtenu + 10 s de stabilisation), `systemctl --failed` doit être un **sous-ensemble** de la liste tolérée ci-dessus, et chaque unité masquée doit afficher `masked`. Toute autre unité en échec, tout critique inactif, tout masque absent = **NO-GO du run**, rapport au constat. **Aucune exception ne peut être ajoutée après observation** : une tolérance nouvelle exige une révision de ce document et un nouveau GO documentaire.

Écarts de l'image préparée S1-bis par rapport à cette recette v2 (à corriger à la génération, pas par rustine) : cible par défaut `graphical.target`, resolved activé avec `resolv.conf` en symlink, sshd activé. Le disque livré sur l'appareil (SHA §CT1) est donc un disque de calibration S1-bis, pas le disque de qualification v2.

## Préconditions de génération des artefacts (étape future, GO distinct requis)

1. Arbres épinglés et propres : DebAI @ `680a4faf…` (ou tête banciste alors en vigueur, journalisée), OmaMobile re-épinglé par `ls-remote` avec delta contre `f3aeb4b` re-qualifié (CT6 de l'audit complémentaire).
2. Artefacts moteur du même run ou épinglés avec SHA : noyau K3 (`libuml.so`, `libumlstub.so`), helpers (`libumlrun.so`, `libumpasst.so`, `libumnet.so`) — chaîne `uml-probe-apk.yml` (jobs kernel/net-helpers) ; bibliothèques applicatives par les scripts épinglés du dépôt (`fetch-proot.sh`, `fetch-ghostty-vt.sh`, `fetch-sherpa.sh` : versions, NDK et CMake lus dans les scripts au moment du build et journalisés).
3. Génération des assets dans l'arbre : `scripts/build-uml-init-deb.sh app/src/main/assets/uml/init.deb` puis `scripts/build-uml-supervisor-deb.sh 0.1.10 app/src/main/assets/uml/supervisor.deb` ; `dpkg-deb --info` et `-c` journalisés ; SHA-256 des deux `.deb` relevés (ils ne sont pas épinglables à l'avance : horodatages d'archive — le contrôle est génération ≡ contenu de l'APK).
4. Image v2 construite selon la recette CT2/CT4 (masques, cible par défaut, `resolv.conf` régulier, superviseur copié comme fichiers, perl présent), `e2fsck -fn` propre, échantillons `debugfs` (setuid, propriétaires non-root, capacités `newuidmap/newgidmap`) conformes, SHA-256 émis et journalisé. Taille minimale R7 recalculée sur le répertoire final (`used×12/10 + 768` MiB, arrondi 64 MiB) et taille d'image choisie ≥ ce minimum.
5. Aucun de ces artefacts n'est installé ni poussé sur l'appareil à cette étape.

## Contrôles C1–C5 sur l'APK construit

- **C1 Présence des assets exigés** : `assets/uml/supervisor.deb` et `assets/uml/init.deb` présents dans le zip, taille > 0 ; extraction et comparaison SHA avec les fichiers générés à l'étape 3. `assets/uml/rootfs.ext4` : présent-non-requis (fidélité de chaîne) ou absent selon la décision consignée — dans les deux cas, jamais confondu avec le disque cible CT1.
- **C2 Contenu des .deb** : `dpkg-deb --info` (superviseur : `debai-uml-supervisor` 0.1.10, `Depends: perl (>= 5.40)` ; init : `debai-uml-init` 0.1.1) ; `dpkg-deb -c` contient pour le superviseur `uml-supervisor.pl`, `uml-supervisor-systemd`, `uml-shutdown.pl`, `debai-uml-supervisor.service` ; pour init : `uml-init`, `uml-check-dev`.
- **C3 Bibliothèques natives** : `lib/arm64-v8a/{libuml,libumlstub,libumlrun,libumpasst,libumnet}.so` présents ; SHA de `libuml.so` égal à celui journalisé par le job kernel du même run ; ELF aarch64.
- **C4 Manifeste et signature** : package `dev.debailauncher.s1` (ou celui du flavour produit alors en vigueur), **zéro** catégorie HOME, permissions exactement celles du manifeste Direct, activité lançable `DirectActivity`, certificat relevé (`apksigner verify --print-certs`).
- **C5 Empreintes et état** : SHA-256 + taille de l'APK journalisés ; `git status` propre hors entrées générées énumérées (`app/src/main/jniLibs/`, `app/src/main/assets/uml/`, `app/libs/`, `local.properties`, `build/`) ; disque v2 : `e2fsck` propre et SHA émis.

Tout manquement C1–C5 = NO-GO installation.

## Séquence R5 et boot systemd (qualification, après GO d'installation distinct)

Dans le terminal invité (PTY superviseur, root), résultats écrits dans `/root/r5-results.txt` puis `sha256sum` du fichier dans l'invité (relue au second boot) :

```sh
uname -a
getconf PAGE_SIZE            # attendu : 16384
systemd --version
pacman --version
bash --version | head -1
ldd /usr/bin/pacman | head -5
```

R5 échoue (arrêt immédiat, décision 4 K/16 K à Rom) si un binaire critique ne se charge pas : erreur du chargeur dynamique, `cannot open shared object`, ou code retour non nul journalisé. quickshell est absent de la base Arch : le dire tel quel, ne pas l'installer pour R5.

Boot systemd : le run n'est valide que CT3 satisfait (trois marqueurs). Temps mesuré de `am start` au marqueur de publication (`UML published`), méthode écrite, au moins 3 runs, médiane et valeurs brutes rapportées ; aucune performance extrapolée.

## Preuves attendues

- **Superviseur** : `systemctl is-active debai-uml-supervisor` = active ; `hello` reçu (marqueur app) ; PTY terminal vivant (écho d'une commande) ; socket hôte présent (`files/s1/uml/supervisor.sock`, relevé `run-as`).
- **Réseau** : les six relevés CT2, dans l'invité, après le script hôte.
- **Montages/Cgroups** : `mount` montre proc, sysfs, devtmpfs, devpts, tmpfs (`/dev/shm`, `/run`), cgroup2 monté ; aucun échec critique CT4.
- **Arrêt propre** : arrêt demandé depuis l'app (Réglages → Stop) ; journal app « verified clean » ; au boot suivant, ext4 monté sans reprise de journal (`needsRecovery` faux, aucune ligne de recovery dans la console).
- **Seconde relance** : fichier marqueur écrit dans l'invité avant l'arrêt (`/root/s1-persist`) relu au boot n°2 avec contenu identique ; fichier R5 et son SHA concordants ; observation de 30 s après l'arrêt : aucun processus `libuml`, journal app inchangé (pas de relance automatique — un restart ne se fait que par action explicite de l'utilisateur).

## Critères GO/NO-GO par porte

| Porte | GO si | NO-GO sinon |
|---|---|---|
| Documentaire (**actuelle**) | présent document accepté | — |
| Génération/build | préconditions §préconditions remplies, C1–C5 verts, artefact rapporté | asset/lib manquant, `.deb` incomplet, SHA non rapporté |
| Installation | autorisation nommant le SHA APK **et** le SHA disque v2 ; SHA tiré de l'appareil == SHA construit ; disque relu en privé identique | tout mismatch d'empreinte ; HOME présent ; certificat divergent |
| Qualification S1 | R5 vert, boot systemd CT3 valide, preuves superviseur/réseau complètes, CT4 respectée, arrêt propre + seconde relance conformes |loader R5 en échec, cible non atteinte, un critique CT4 inactif, une exception non pré-registrée requise |
| S2 | qualification S1 verte **et** décision de transport séparée (wayvnc jetable ou debai-wl validé par DebAI Direct) | S2 n'est jamais déduit d'une passe S1 |

## Risques encore inconnus

Exécution réelle en page 16 K (R5) ; démarrage systemd sous K3 (cgroupfs unifié, avertissements liés à FANOTIFY/AUDIT absents, contrôleur CPUSETS en EINVAL déjà observé sur Debian) ; concurrence getty série/console et sélection du tty du superviseur ; comportement passt face à la configuration statique (déjà éprouvé sur Debian, à re-prouver sur Arch) ; écriture du journal sur ext4 UML ; opération pacman complète dans l'invité ; dérive amont OmaMobile au-delà de `0abae365` ; RAM réelle d'une image OmaMobile complète (hors périmètre S1).

## Autorisations distinctes requises de Rom

1. **GO documentaire** — donné (le présent document l'épuise).
2. **GO génération/build** — autorise : génération des assets, construction de l'image v2 et de l'APK, contrôles C1–C5, rapport d'artefact. N'autorise ni installation ni modification de code.
3. **GO installation** — nomme le SHA-256 exact de l'APK et du disque v2 ; autorise l'installation sur le S24+ et la livraison du disque dans le privé de l'app banc.
4. **GO qualification S1** — autorise l'exécution R5, les boots chronométrés, les relevés invité, l'arrêt propre et la seconde relance, dans le périmètre des preuves ci-dessus.
5. **GO S2** — décision séparée, ultérieure, sur le transport et l'expérience shell ; il ne résulte d'aucun des GO précédents.

Aucun de ces GO n'en implique un autre. Toute modification de code (notamment CT3-verrouillage du sélecteur ou nommage du disque) requiert en outre son propre GO explicite.
