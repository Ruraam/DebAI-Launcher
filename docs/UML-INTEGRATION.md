# Intégrer UML au parcours Linux existant

État du 16 décembre 2026, branche `feat/linux-runtime-experimental`, PR #8
en brouillon. Cet audit complète les plans historiques de phase 0.
Le Galaxy S24+ Exynos 2400 a validé au commit `6ddbe837` le démarrage
natif complet de Debian 13.8 ARM64 sous UML dans DebAI-Launcher — sonde
diagnostique avec tous les marqueurs PTY, TCP loopback, dpkg, APT simulé
et Debup 5.0 hors ligne, `EXIT=0`, persistance entre démarrages et mises
à jour APK. Voir [RUNTIME-PROBES](RUNTIME-PROBES.md). Le réseau externe
reste absent (`UML_NO_IPV4_DEFAULT_ROUTE`) : c’est l’objet de la variante
Generic-Net ci-dessous. Le moteur ordinaire reste PRoot.

Le seul moteur actif de `Runtime` reste `Proot`. La sonde exécute une
séquence finie avec `init=/bin/sh` et arrêt. La sélectionner comme moteur
normal aujourd’hui couperait les sessions interactives. Aucun sélecteur
supplémentaire ni second parcours de première installation. L’audit
fonctionnalité par fonctionnalité et l’état de parité PRoot/UML vivent
dans [PARITY-MATRIX.md](PARITY-MATRIX.md) ; le superviseur UML v0 de la
sonde backend y est décrit en fin de document.

## Cartographie du code

Les chemins Kotlin sont relatifs à `app/src/main/kotlin/dev/omalauncher`.
Inventaire reproductible avec `git grep -nE '\b[Pp]root\b|libproot|PROOT_' -- app/src/main app/build.gradle.kts scripts .github`.
Les références dans les commentaires sont à distinguer des appels.

| Domaine | Code conservé et raccordement actuel | Travail avant bascule |
|---|---|---|
| Cycle de vie | `Runtime.kt`, `LinuxService`, `LinuxScreen`, `Setup.kt`, `LinuxProgress`. Préparation, arrêt et interruption globale passent par `engine`. | Les drapeaux `stopped`, `procShim`, les réglages CPU et la mesure d’un arbre de fichiers sont encore propres à PRoot. Distinguer disque présent, guest disponible et configuration terminée. |
| Installation | `linux/Bootstrap.kt`, `StepJournal`, `Provisioner`, `ManagedFiles`, `linux/RootfsTransfer.kt`, `linux/UmlDisk.kt`. Le téléchargement, les plages HTTP et le calcul SHA-256 sont mutualisés. | Isoler les étapes tar, les accès directs à `/etc`, les suppressions et le journal PRoot. L’étape ext4 doit utiliser `ensureInstalled`. |
| Commandes | `LinuxEngine.kt`, `Shell.kt`, `GuestShell.kt`, `ShellPool`, `Runtime.launch`. Sorties, statuts, reprise, `keepChildren` et `JobState` conservés. | Remplacer le besoin d’un `ProcessBuilder` par session par un canal vers un superviseur invité. Une commande perdue après envoi ne peut pas être rejouée automatiquement si elle modifie les données. |
| Processus | `engine.terminate` pour shells et flux OWL. `ProcessTree.kt` connaît les descendants Android et le chargeur PRoot. | Utiliser un identifiant de session, un groupe de processus invité et son état de sortie. Arrêter une commande sans tuer le noyau. Ajuster aussi `ComputerLink`, `DeviceSync` et `VoiceSession`. |
| Environnement et montages | `Proot.command`, `prepare`, `hostFile`, `GuestFs`, `ProcShim`, `LinuxDns`. Conserver HOME, PATH, XDG, langue, D-Bus et variables applicatives utiles. | Générer les variables dans le guest avec une liste explicite. Monter proc, sysfs, devpts et tmpfs côté guest. Laisser à PRoot ses binds, `PROOT_*`, l2s, fastpath, affinité, `bwrap-shim.sh` et faux proc/sys. |
| Terminal | `ui/terminal/TerminalWindows.kt`, `TerminalLook.kt`, `terminal/TerminalSession.kt` utilisent `LinuxEngine`. Garder Ghostty, les tuiles, clavier et rendu. | `pty.c` et `PtyNative` ouvrent un PTY Android. UML doit créer le PTY invité, transférer les octets, la taille et la fermeture. Tester Ctrl-C, Ctrl-Z, fg/bg, SIGWINCH, UTF-8 et réouverture. Les polices hôte nécessitent une copie contrôlée. |
| Catalogue et applications | `LinuxAppCatalog`, `LinuxApps`, `CliApps`, `AppRemovals`, `Icons`, `DefaultApps`. Garder recherche, drawer, icônes et lancement. | Remplacer le parcours de fichiers desktop et les suppressions Android par une lecture et une transaction invitées. Examiner les options de lancement spécifiques à PRoot avant réemploi. |
| Paquets | `Apt`, `DebupJson`, `InstalledPackages`, `SystemUpdates`, `DebupCenterScreen`, `PackagesScreen`. Les travaux passent par le moteur, le statut dpkg par `readGuestText`. | Conserver la sérialisation des transactions et la confirmation du plan. Séparer le cache de mise à jour par installation. Valider les opérations réelles dans une copie jetable. |
| Agents et voix | `Agents.kt`, `VoiceSession`, `AgentLink`, `WidgetPrompts`. Conserver les commandes, modèles et dialogues. | Adapter les chemins mise, shims, fichiers gérés, logs, images et canaux ACP. Tester OpenCode et Codex avec un profil vide. Aucune copie automatique des identifiants. |
| Fichiers et partage | `ShareInActivity`, `FilesFs`, `FilesScreen`, `EditorScreen`, `PhoneFolders`, `LauncherData`, `PhoneBridge`, `OpenBridge`. | Conserver les autorisations SAF côté Android. Transférer par opérations restreintes aux dossiers autorisés, refuser les traversées et les liens sortants. Un chemin Android ne désigne aucun fichier dans ext4. |
| Services et synchronisation | `SessionBus` passe par le moteur. `ComputerLink`, `DeviceSync`, `AudioBridge`, scripts `omalauncher*.sh` utilisent encore FIFO, SSH, fichiers et signaux locaux. | Lancer D-Bus côté invité, transporter les flux et les réponses d’ouverture. Garder les services réseau entrants désactivés pendant les essais. |
| OWL et thèmes | `WidgetServices`, `Streams`, `WidgetEngine`, `ThemeStore`, `GuestThemeConfig`, `LauncherFont`, `TerminalFont`. Garder compilateur, Android Time, Glass/Frost, style et rendu. | `WidgetEngine` dépose encore les fichiers dans le home, y compris les instructions PRoot. Générer les instructions selon le moteur. Conserver la source de vérité Android des widgets et du style. |
| Sauvegardes | `assets/timemachine` versionne une sélection de configuration dans Git. `WidgetEngine` installe le script. | Tester un export et une restauration dans un profil séparé. Les règles XML Android excluent `debian` mais ne mentionnent pas `uml-probe`. Traiter la politique du disque et des caches avant distribution générale. |
| Graphismes | `wayland/WaylandServer`, `Compositor`, `Client`, `Input`, `Seat`, `Clipboard`, `WindowRenderer`, `cpp/wlbridge.c`, `Gpu`, `GpuDrivers`. Les commentaires PRoot dans le rendu ne justifient aucun changement. | Relais Wayland, stockage partagé, presse-papiers et audio à valider séparément. Garder le rendu logiciel initial. |
| Construction | `scripts/fetch-proot.sh`, `patches/proot`, `app/build.gradle.kts`, workflows APK et CI, `LicensesScreen`. | Avant retrait extraire la version du NDK également lue par Ghostty et la CI. Retirer les vérifications, chargeur, fastpath et dépendances exclusives uniquement à la fin. Maintenir les crédits OmaLauncher et offres de sources applicables. |

## Première utilisation et reprise

1. Garder `Runtime.installLinux → withService → Bootstrap.install`, les
   choix d’agents et les états `LinuxState`. Choisir le moteur avant la
   création des services et conserver ce choix pendant toute la session.
2. Conserver `files/debian`, `rootfs-steps-debian.json` et tous les
   anciens lecteurs. Pour UML isoler les étapes, les préférences et
   les caches. Garder les deux lecteurs de la sonde, en priorité
   `files/uml-probe/debian13.ext4`, puis `debian13/debian13.ext4` dans
   ce même répertoire. Ne pas adopter silencieusement le disque de test.
3. En présence du disque, ne consulter aucun manifeste à l’ouverture.
   Vérifier le superbloc avant le boot, diagnostiquer toute erreur et
   préserver le fichier. L’empreinte initiale évolue après écriture.
   En son absence uniquement, télécharger après choix d’installation.
   Reporter Download et Extract dans les étapes homonymes de Bootstrap.
   La sonde est actuellement le seul appelant de `ensureInstalled`.
4. Garder le manifeste signé, les deux SHA-256, la marge disque, le
   téléchargement partiel, le verrou et la publication atomique du disque
   avec sa version. Le chemin PRoot de suppression après annulation ne
   doit jamais être appelé sur UML. Une mise à jour APK ne doit appeler
   ni téléchargement ni réinstallation pour un système existant.
5. Après démarrage, attendre un dialogue avec le superviseur invité avant
   Configure, Packages et Agents. Reprendre uniquement les étapes non
   achevées. Déclarer Installed et appeler `onLinuxReady` seulement après
   les contrôles d’exécution, du système de fichiers et des services.
6. Une seule recette `scripts/build-debian-rootfs.sh` avec mmdebstrap.
   `build-uml-image.sh` utilise le tar vérifié et omet les adaptations
   spécifiques documentées dans [DEBIAN-ROOTFS.md](DEBIAN-ROOTFS.md).
   Au retrait de PRoot produire ext4 depuis le répertoire commun et
   conserver la procédure de récupération pour les anciennes archives.

## Réseau et diagnostics du guest

Le workflow conserve la configuration exacte dans `uml-build.config`.
Le run [49814908932](https://github.com/Ruraam/DebAI-Launcher/actions/runs/49814908932)
fournit le fichier SHA-256
`a1a458e840651d837a5147b1bc534f97b3468f8d560d022cdce7197775e8540e`.
VECTOR, VIRTIO_UML, VSOCKETS, IPv6, SMP, modules, PID_NS et USER_NS
sont désactivés. TUN, SLIP, SSL (lignes série UML), INET, UNIX98_PTYS
et CGROUPS sont intégrés. Les pilotes TUN et SLIP s’exécutent dans le
guest. Leur présence ne crée aucune passerelle Android. Cette
configuration reste la référence Generic validée matériellement ; elle
n’est pas modifiée.

## Generic-Net : transport choisi, sans root

Audit amont au commit épinglé `32e5e10b81d8882bdaf77b71e4106a941840c750`
(toujours la tête de `um-arm64` chez zalexdev) : `tap` exige
`/dev/net/tun` et `CAP_NET_ADMIN`, `raw`/`gre`/`l2tpv3` des sockets brutes,
`bess`/`vde` un commutateur qui a lui-même besoin d’un tap. Seul le
transport vector `fd` (« un descripteur préparé par quelqu’un d’autre »)
convient à un processus applicatif sans privilège, avec une pile TCP/IP
en espace utilisateur derrière le descripteur. Le noyau épinglé a déjà
retiré le `select MAY_HAVE_RUNTIME_DEPS` qui interdisait
`VECTOR + STATIC_LINK` (commentaire du `Kconfig` : les transports `fd`,
`tap`, `raw`, `bess`, `vde` ne résolvent aucun nom).

La variante expérimentale **Generic-Net** ajoute donc deux symboles à
Generic, rien d’autre : `CONFIG_UML_NET_VECTOR=y` et `CONFIG_IPV6=y`.
Elle est construite par un travail CI séparé
(`uml-build-net.config` publié avec l’artefact) ; le travail Generic de
`uml-prototype.yml` reste bit à bit la recette validée.

Chaîne retenue, éprouvée en amont sous uid applicatif (Termux, puis
l’application Haven) puis `adb shell` :

```
vec0 ← trames → fd vector ← SOCK_DGRAM → umnet ← SOCK_STREAM → passt
                                                  (préfixe longueur)   → sockets ordinaires
```

- `umnet` (GPL-2.0, `tools/um-arm64/harness/umnet.c` chez zalexdev,
  évolution dual-pile du fork Raymer8639 épinglée par commit et SHA-256
  dans le workflow) tient les paires Unix, adapte le cadrage datagramme
  du transport `fd` au protocole QEMU de passt, lance passt puis le
  noyau avec `vec0:transport=fd,fd=N,mac=…` ajouté, et rend le code de
  sortie du noyau. Il refuse tout le trafic entrant : passt est lancé
  avec `-t none -u none`.
- `passt` n’est pas le binaire glibc pour `adb shell` : le correctif
  amont `dist/passt-bionic.patch` est absent de l’arbre poussé. Le fork
  Raymer8639 publie ce correctif contre passt `7380393` (plusieurs
  validations matérielles `umnet`, IPv4 puis IPv6 séparé) et le port
  `passt-android` le vendore : il s’applique proprement sur `7380393df2…`
  (vérifié) et le fichier est repris dans
  `patches/passt/passt-bionic.patch` avec sa provenance. Le mode
  pré-patché n’est actif qu’avec `PASST_ANDROID_NO_ISOLATION=1` posé par
  umnet : pas de netlink (refusé à un uid applicatif par SELinux), pas
  de `unshare`/`clone(NEWUSER)`/`setgroups` (refusés), pas de découverte
  d’interface — toute la configuration guest vient de l’appelant —
  mais le filtre seccomp de passt et le clamp de capacités restent
  actifs. Le port concurrent d’Haven (passt musl, trames L2 brutes sur
  SEQPACKET, bac à sable entièrement désactivé) est écarté : toolchain
  musl supplémentaire à approvisionner et frontière seccomp plus faible,
  pour un gain qui ne supprime qu’un petit relais déjà éprouvé.
- Les deux auxiliaires sont compilés Bionic statiques API 30 avec
  les mêmes garde-fous que le noyau (aucun `PT_INTERP`, note ABI Android,
  alignement des segments `LOAD` ≥ 16 Kio pour les hôtes 16 Kio), et
  livrés dans `nativeLibraryDir` comme `libumnet.so`/`libumpasst.so`.
  Un binaire glibc mourrait avant `main()` sous le filtre seccomp zygote
  (`rseq`/`set_robust_list` = SIGSYS) ; c’est exactement l’écueil documenté
  par `build-net-bionic.sh` en amont.

Configuration imposée à passt par l’application à chaque démarrage
réseau, jamais découverte : adresse guest `10.0.2.15/24`, passerelle
`10.0.2.2`, MAC `02:00:00:00:00:01`, et DNS lu sur le réseau Android
actif (`ConnectivityManager`, `LinkProperties.dnsServers` : premier
serveur IPv4 pour le DHCP annoncé, premier serveur IPv6 non link-local
pour le second passeur IPv6 `fd00::2/64`, passerelle annoncée `fe80::1` ;
les DNS `fe80::/10` sont écartés, injoignables depuis le guest sans zone).
Aucun DNS public de
repli en dur : sans DNS Android, `--dns none` est annoncé et les
marqueurs DNS/HTTPS le montrent. Un changement de réseau (Wi-Fi, VPN,
mobile) exige un redémarrage du guest : le DNS est fixé au lancement de
passt, il n’y a pas de canal de mise à jour à chaud dans cette sonde.
Politique de confidentialité : le guest ne voit que le DNS que le réseau
Android utiliserait de toute façon pour l’application ; aucun service
entrant n’est publié sur le réseau du téléphone. Le relais DNS « via
passt » n’existe pas dans le passt moderne : seul un flux dont la
destination égale `dns_match` (ombre loopback) est réécrit vers le
résolveur amont (`fwd.c`) ; interroger la passerelle `10.0.2.2:53`
répond ICMP refused par construction. La voie supportée est la requête
directe au résolveur annoncé — celle que la configuration statique du
guest utilise déjà, et qui fonctionne sur matériel.

Côté guest, la voie normale est désormais l’outil Debian standard :
`iproute2` est ajouté à la recette commune `build-debian-rootfs.sh`
(environ 6,4 Mio installés avec ses dépendances nouvelles, pour un
disque de 1 Gio) et le script réseau utilise `ip link/addr/route`
dès que `ip` est présent (`UML_NET_V4_CONFIG_IP_OK`). Les anciens
disques v1, sans `ip`, passent par un amorçage Perl/ioctl transitoire
(`UML_NET_V4_CONFIG_PERL_OK`) dont l’unique rôle est de lever le réseau
assez longtemps pour qu’APT installe `iproute2` — le disque converge
alors vers la recette commune et le chemin Perl ne sert plus ; il sera
retiré quand l’image de recette deviendra la base installée. Le secours
est corrigé : `Socket::pack_sockaddr_in` explicite (le `sockaddr_in`
en contexte liste a fait échouer le premier boot Generic-Net), tampons
`ifreq` de 48 octets, `rtentry` ARM64 de 120 octets dans un tampon de
144 (décalages 8/24/40/56 vérifiés sur l’en-tête épinglé). Dans les deux
cas la configuration reste statique — aucun client DHCP dans le guest —
avec `/etc/resolv.conf` écrit depuis le DNS Android transmis par la
console, l’adresse IPv6 `fd00::2/64` — dont la phase DAD est attendue
explicitement (flags `/proc/net/if_inet6` classés par bits :
tentative `0x40` en attente, dadfailed `0x08` en échec immédiat,
permanent `0x80` sans tentative en succès ; marqueurs
`UML_IPV6_DAD_OK`/`_FAILED`/`_TIMEOUT`) avant tout test
TCP/HTTPS, faute de quoi la sélection de source échoue en
`EADDRNOTAVAIL` — et la route par défaut statique
(`ip -6 route add default via fe80::1 dev vec0` quand `ip` est là,
RA en repli), marqueurs séparés, plus affichage complet des tables.
L’IPv6 ne conditionne jamais le démarrage ni APT.

Les tests en ligne sont verrouillés sur les prérequis : route par
défaut, résolution DNS et HTTPS Debian doivent réussir ensemble
(`UML_NET_READY_OK`) avant tout `apt-get update` réel, lequel exige
`APT::Update::Error-Mode=any` — vérifié : sans cette option,
`apt-get update` rend 0 même si tous les dépôts échouent (le faux
positif du premier boot) ; avec, il rend 100. Sinon les marqueurs sont
`*_SKIPPED`, jamais `*_OK`. Deux sondes DNS distinguent le chemin :
requête brute vers `10.0.2.2` (forwarder passt) et requête directe vers
le DNS Android, plus deux connexions TCP directes sans DNS (IPv4 et
IPv6) qui isolent la connectivité IP de la résolution.

Le bouton de diagnostic étendu est volontaire. Le boot ordinaire ne reçoit aucun média Debup. Le bouton récupère Debup 5.0.0 côté Android, contrôle
son condensat et l’expose sur `ubd1r`. Le guest vérifie de nouveau le
paquet, l’extrait dans un espace temporaire et exécute son aide puis
une simulation APT. Aucun paquet installé. Si le média est absent, les
autres tests continuent. L’archive de base ne contient pas Debup.
La recette historique du lanceur épingle encore 4.2.2 pour une nouvelle
installation PRoot et la CI chroot teste 4.2.1. Le Centre existant et
l’installation utilisateur 5.0 restent intacts. Réconcilier ces références
avant de généraliser la configuration invitée.

| Sortie isolée du journal | Portée de la preuve |
|---|---|
| `UML_PTY_RESIZE_OK` | PTY devpts local et changement de dimensions. Le pont interactif Android reste à tester. |
| `UML_TCP_LOOPBACK_OK` | Échange TCP sur 127.0.0.1 dans le guest. |
| `UML_NO_IPV4_DEFAULT_ROUTE` | Pas de route IPv4 par défaut (hors ligne par construction). Les tests DNS et HTTPS sont sautés. |
| `UML_DNS_OK`, `UML_HTTPS_OK` | Résolution de deb.debian.org et requête TLS depuis le guest. |
| `UML_DPKG_AUDIT_OK`, `UML_APT_CHECK_OK` | Audit dpkg sans sortie et contrôle APT simulé. |
| `UML_DEBUP_5_HELP_OK`, `UML_DEBUP_APT_SIMULATION_OK` | Exécution du Bash de Debup et plan local, sans transaction. |
| `UML_NET_V4_CONFIG_OK` (`_IP_OK` / `_PERL_OK`) / `UML_IPV6_ADDR_OK` / `UML_HTTPS6_OK` | Configuration statique `vec0` (Generic-Net), adresse IPv6 posée, HTTPS en IPv6. Its failure isolates guest configuration from the Android transport. |
| `UML_DNS_VIA_PASST_OK`, `UML_DNS_DIRECT_OK`, `UML_IPV4_DIRECT_TCP_OK`, `UML_IPV6_DIRECT_TCP_OK` | Requête DNS brute vers le forwarder passt puis vers le DNS Android, connexions TCP directes sans DNS : chaque couche peut échouer seule. |
| `UML_NET_READY_OK` / `UML_NET_NOT_READY`, `*_SKIPPED` | Verrou des tests en ligne : route + DNS + HTTPS Debian. Sans lui, APT/Debup en ligne sont sautés, jamais marqués OK. |
| `UML_APT_UPDATE_OK`, `UML_APT_INSTALL_HELLO_OK`, `UML_IPROUTE2_OK` | Vrai `apt-get update` (`Error-Mode=any`) puis installation réelle d’`iproute2` et `hello`, exécution de `hello`. |
| `UML_DEBUP_PERSISTED_OK`, `UML_DEBUP_INSTALL_OK`, `UML_DEBUP_NETWORK_OK`, `UML_DEBUP_ONLINE_SEARCH_OK` | Debup déjà installé au boot précédent (version `dpkg-query`), installation depuis le média `ubdb`, `dbp --json stats` joignable (`network_ok`), recherche en ligne complète. |

Pour valider la suite sur une copie de test, conserver les journaux
de `apt-get update` avec signatures, installation puis retrait d’un
paquet de test, recherche APT/GitHub, plan, refus et confirmation Debup.
Comparer le statut dpkg et les fichiers avant et après. Tester un
redémarrage sans réseau. Aucun accès de maintenance ne doit dépendre
du guest. Voir [RUNTIME-PACKAGING.md](RUNTIME-PACKAGING.md).

Validation matérielle Generic-Net attendue, dans l’ordre : démarrage
ordinaire inchangé sur le disque existant (`EXIT=0`) ; démarrage réseau
avec les marqueurs ci-dessus jusqu’à `UML_DIAGNOSTICS_END` (délai porté
à 480 s : `apt-get update`, installation et recherche Debup sont réelles
et mutent le disque de sonde uniquement — jamais le rootfs PRoot) ;
redémarrage hors ligne ensuite (le disque doit rester cohérent) ; puis
perte de réseau Android pendant le boot réseau (les marqueurs doivent
échouer proprement, sans blocage du processus hôte). Le PSS total
(`HOST_PSS` : `smaps_rollup` sommé des processus kernel, stubs UML,
umnet et passt) est relevé sur le même journal ; les marqueurs
distinguent la voie `ip` de l’amorçage Perl transitoire.

### Audit passt pré-patché (premier boot Generic-Net)

- `ip_local_port_range` : passt lit ce sysctl dans
  `fwd_probe_ephemeral()` pour classer les ports éphémères entrants.
  Ouvert en refus sous le domaine applicatif, il garde les défauts
  RFC 6335 du code et continue — avec `-t none -u none` cette
  classification ne sert jamais. Avertissement bénin, documenté, pas
  de contournement à appliquer.
- Isolation : le mode pré-patché conserve uid/gid/groupes et système
  de fichiers de l’appelant (pas de pivot_root ni de namespace), mais
  `isolate_postfork()` reste actif — `PR_SET_DUMPABLE`, `NO_NEW_PRIVS`,
  filtre seccomp passt — et le clamp de capacités du préfork est gardé
  par le correctif. passt tourne donc dans le bac à sable de
  l’application, comme le noyau et umnet ; sa surface exposée au guest
  est le descripteur tap. C’est le compromis explicite du port : aucun
  uid délégué n’existe pour une application Android.
- DNS à `198.18.53.53` au premier boot : adresse de la plage
  benchmark `198.18.0.0/15`, couramment utilisée par les DNS de VPN
  ou de fake-IP. Aucun résolveur public n’est imposé à la place ; les
  sondes DNS directe/via-passt et l’essai VPN désactivé départageront
  le chemin DNS du reste.

## Debian standard sous UML

Le guest doit rester une Debian maintenable par APT/Debup autant que
possible ; le code sur mesure se limite aux interfaces réellement
propres à UML/Android (transport vector `fd`, lanceur umnet, console).

- Outils Debian d’abord : `iproute2` en recette commune (ci-dessus),
  `ps`/procps, util-linux et dpkg déjà présents dans l’image ; reconstruire
  l’image n’est jamais requis pour un paquet — l’installation d’`iproute2`
  sur un disque v1 existant par APT en est la démonstration.
- systemd/udev : compatibilité étudiée avant tout engagement —
  inventaire PID 1 actuel (`/bin/sh` en sonde), namespaces/cgroups
  requis, `/run`, D-Bus, modèle de device (devtmpfs seul aujourd’hui).
  Ni l’un ni l’autre n’entre dans la recette avant validation chiffrée
  sur le disque de test ; le superviseur du backend permanent reste la
  première brique d’init, pas systemd.
- Frontière de maintenance : noyau UML, stub, umnet et passt sont des
  composants natifs Android (artefacts signés du workflow, mécanisme de
  [RUNTIME-PACKAGING](RUNTIME-PACKAGING.md)) ; tout le reste du guest se
  met à jour par APT/Debup, sans reconstruction d’image.

## Frontière Android et guest

La configuration Generic inclut HOSTFS. Selon le
[code amont épinglé](https://github.com/zalexdev/linux-um-arm64/blob/32e5e10b81d8882bdaf77b71e4106a941840c750/fs/hostfs/hostfs_kern.c#L84-L93),
omettre la racine laisse une portée trop large. `linux/UmlKernel.kt`
limite `hostfs=` à un répertoire privé vide, refuse un lien ou un contenu
préexistant, et ne transmet que HOME, TMPDIR et PATH au processus.
Ce réglage de la sonde doit être retesté sur Android. Ne pas traiter
cette option comme une isolation complète. Réserver les essais aux
images de confiance. Avant toute utilisation courante, tester un hôte
isolé et une configuration sans HOSTFS, puis vérifier que les chemins
hors partage et les secrets sont inaccessibles.

Un noyau par disque actif. Un canal privé authentifié, sans port réseau
public, doit transporter des requêtes identifiées, flux stdin/stdout/stderr,
codes de sortie, signaux, fenêtres PTY et annulations indépendantes.
Mesurer les blocages sous charge et le nettoyage des orphelins. Un init
minimal doit récolter les enfants et assurer sync puis arrêt. Évaluer
systemd à part après inventaire de PID 1, cgroups, namespaces, montage
de /run, D-Bus et gestion de la veille. Le boot de /bin/sh ne valide
aucun de ces services.

## Backend UML permanent pour LinuxEngine (progression)

`LinuxEngine.process()` rend aujourd’hui un `ProcessBuilder` : un backend
UML durable ne peut pas l’implémenter tel quel — il faut un superviseur
invité joint une fois pour toutes par un noyau unique, et une évolution
d’interface vers des sessions identifiées (commande, PTY, annulation,
code de sortie) derrière le même contrat. Étapes, chacune gardée par la
sonde avant généralisation :

1. **Sonde Generic-Net (cette livraison).** Un seul noyau par boot est
   déjà le modèle de la sonde ; `umlKernelCommand` apprend la forme
   `umnet … -- linux …` et les diagnostics réseau valident le transport
   de bout en bout. Le canal est la console (`con0=fd:0,fd:1`), lignes
   préfixées par des marqueurs.
2. **Superviseur en paquet Debian, boot étagé (v0.1, cette livraison).**
   Le superviseur Perl cœur est empaqueté `debai-uml-supervisor`
   (recette commune pour les nouvelles images, média secondaire `ubd2r`
   pour les disques existants) au lieu d’être réinjecté en heredoc
   console — l’injection avant que le shell soit prêt a fait échouer
   le premier boot backend matériel. Le démarrage est acquitté par
   étapes (`UML_BACKEND_STAGE_*` : shell prouvé → init commune
   (`/proc` acquitté, devtmpfs tenté) → tty/printk coupé → ping →
   installation du paquet en sous-étapes acquittées et bornées
   (sautée si la version est déjà installée) → découverte du
   périphérique série réel (`/sys/class/tty`, console exclue, `mknod`
   depuis le n° majeur:mineur sysfs si devtmpfs n’a pas créé le nœud)
   → superviseur lancé en **enfant** du shell PID 1, jamais en
   remplacement, avec confirmation de survie du processus avant le
   marqueur STARTED), chaque étape attend son marqueur avant la suivante.
   Le nommage réel constaté sur matériel est par index de ligne
   (`ssl0` = `/dev/ttyS0`, dev_t minor 64) : la découverte par
   `/sys/class/tty` reste la règle, aucun nom n’est codé en dur côté
   Android.
   La configuration réseau n’intervient qu’après le hello, comme job
   du backend : le démarrage du moteur ne dépend d’aucun test
   DNS/TCP/HTTPS/IPv6. Protocole trames JSON+base64, jobs parallèles,
   `kill` par groupe, PTY alloué directement sur ptmx dans le
   superviseur (resize `TIOCSWINSZ`+SIGWINCH réels, `ptclose` =
   fermeture du master/SIGHUP). L’arrêt complet est une séquence
   explicite côté hôte : quit superviseur → attente d’extinction
   réelle → repli console sync/remount-ro/poweroff → seulement alors
   SIGTERM ; les marqueurs distinguent l’acquittement STOP de
   l’extinction effective.
3. **Canal série dédié (`ssl0=fd:N`).** Le noyau épinglé
   expose le canal `fd` générique et le pilote ssl place `ssl0` en
   minor 64, sans collision avec la console (`ttyS0`). Le launcher
   `uml-run` (dérivé d’umnet épinglé par
   `patches/uml/umnet-supervisor.patch`, thread relais borné) crée la
   paire superviseur, ajoute `ssl0=fd:N` à la ligne du noyau et expose
   un socket Unix dans le répertoire privé que l’application joint en
   `LocalSocket` ; les messages du noyau restent sur la console. Le
   relais a été fumé-testé localement (les octets guest émis avant la
   connexion client restent bufferisés dans la socketpair). Vsock
   reste une comparaison ultérieure sur mesures, pas avant.
4. **Bascule des consommateurs.** Commandes, tâches Linux, terminal
   PTY (PTY créé dans le guest, octets et `SIGWINCH` transportés),
   shells OWL, `SessionBus` puis agents un par un, derrière
   `LinuxEngine` ; PRoot reste sélectionnable et inchangé tant que la
   parité de la section Migration n’est pas démontrée. Aucun noyau par
   commande, aucun secret recopié, `hostfs` réduit au répertoire vide
   actuel tant qu’une configuration sans HOSTFS n’est pas validée.

`wlbridge.c` transmet aujourd’hui des FD avec SCM_RIGHTS et reçoit des
surfaces wl_shm. Un numéro de FD invité n’a pas de signification pour le
noyau hôte. Commencer par un relais conscient du protocole qui recrée
les objets et mémoires localement, transfère les zones endommagées,
respecte commit, release et les limites de taille. Tester resize, échelle,
clavier, pointeur, focus, presse-papiers texte puis images et fermeture
en cours de transfert. L’audio requiert un flux borné avec gestion du
retard. Aucun DMA-BUF, Vulkan ou Ruraam-Xclipse présumé disponible.
Mesurer les copies et la latence avant toute expérimentation GPU.

## Migration réversible et retrait

1. Arrêter les écritures, inventorier paquets manuels, versions, sources
   APT, données Debup, projets, volumes et instantanés TimeMachine.
   Vérifier l’espace pour l’original, la nouvelle image et le retour arrière.
2. Construire une nouvelle image. Réinstaller les paquets compatibles,
   comparer les versions et signaler les absents. Restaurer les fichiers
   sélectionnés, leurs modes, liens et propriétaires via un export cohérent
   depuis le guest. Ne pas recopier le magasin l2s de PRoot, les sockets,
   caches d’exécution, clés SSH ou tokens. Filtrer aussi les historiques
   Git et configurations qui contiennent des secrets. Prévoir un transfert
   d’identifiants séparé, explicite et limité aux éléments autorisés.
3. Comparer les inventaires et empreintes des fichiers sélectionnés.
   Tester deux boots, réseau et paquets, terminal, applications graphiques,
   agents, drawer, partage, audio, widgets et restauration TimeMachine.
   Vérifier également l’absence de régression dans PRoot et la reprise
   après interruption, manque d’espace et mise à jour APK.
4. Durant l’essai, garder PRoot sélectionnable sans supprimer UML. Tester
   le retour en arrêtant UML puis en rouvrant le disque PRoot inchangé.
   Toute divergence de données après la bascule nécessite une réconciliation
   explicite. Ne jamais synchroniser les deux racines à chaud.
5. Autoriser UML par défaut après parité, sécurité, stabilité et mesures
   Generic du protocole [BENCHMARKS.md](BENCHMARKS.md), notamment RSS/PSS
   agrégées, chauffe et autonomie. Tester une mise à jour avec échec et
   rollback. Retirer le code PRoot après validation de la migration et
   de la récupération. Conserver les données historiques jusqu’à décision
   explicite. Zen et Eco restent des expériences ultérieures.

## Backend13 — périphériques Debian

Le démarrage Debian monte proc, devtmpfs et sysfs. Le disque en lecture
seule ubd3 (/dev/ubdd) transporte le paquet indépendant debai-uml-init.
Une image existante le reçoit par dpkg au premier démarrage ou si sa
version est trop ancienne. Une version plus récente installée par APT
est conservée. Le paquet ne contient aucun service ni script de
post-installation. Seul le démarrage UML appelle /usr/lib/debai/uml-init.

À chaque démarrage, le script rétablit les liens fd, stdin, stdout et
stderr dans /dev. Il conserve le périphérique ptmx du noyau et utilise
pts/ptmx en son absence. Il évite de superposer les montages de devpts,
de /dev/shm et de /run/user/0.

Pour vérifier une image de test, lancer deux fois /usr/lib/debai/uml-init
puis /usr/lib/debai/uml-check-dev. Vérifier UML_PROCESS_SUBSTITUTION_OK,
UML_DEV_CHECK_OK et une seule entrée par montage dans /proc/self/mounts.
Redémarrer et répéter les contrôles. Avec le réseau, lancer dbp doctor.

Sur le Galaxy S24+ avec le noyau de Backend12 et une copie du disque
Debian, les deux substitutions, le PTY root:tty 0620, le redimensionnement,
le redémarrage et les huit contrôles de dbp doctor ont réussi.
