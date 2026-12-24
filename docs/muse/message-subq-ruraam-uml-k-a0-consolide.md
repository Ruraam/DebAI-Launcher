# Ruraam-UML — message K-A0 consolidé (Muse + avis ChatGPT intégré)

Préparé le 2026-12-22. Envoi par Rom non confirmé. Reprend la
structure détaillée proposée par ChatGPT, corrigée sur : ordre de
priorité si le budget de session s'épuise, seul écrit autorisé =
rapport sur branche audit/kernel-uml, debai-wl nommé comme
transport/périphérique sans préjuger son implémentation.

```text
SubQ, session fraîche, nouveau chantier indépendant Ruraam-UML.
LOT UNIQUE K-A0 — audit complet du noyau UML ARM64, inventaire
technique et préparation des benchmarks.

Dépôt principal : https://github.com/Ruraam/Ruraam-UML
Référence lecture seule : https://github.com/Ruraam/DebAI-Launcher
Charte déjà poussée sur main au commit 289f276 (README.md,
README.fr.md, ROADMAP.md, UPSTREAM.md) : la lire en premier.
Branche de travail : audit/kernel-uml. Livrable unique :
docs/KERNEL-AUDIT-K-A0.md.
Seul écrit autorisé dans ce lot : ce rapport, sur cette branche.
Aucune modification de code, configuration, patch ou binaire dans
aucun des deux dépôts. Aucune fusion, tag, release, installation
d'APK ni campagne matérielle sans accord explicite ultérieur de Rom.

ORDRE DE PRIORITÉ (budget de session fini, déjà épuisé deux fois
sur G2) : traiter dans cet ordre et écrire le rapport au fur et à
mesure — 1) inventaire/provenance (§4), 2) plan de reproduction
K-A1 (§12), 3) processus/appels système (§5), 4) indépendance et
portabilité (§10), 5) le reste. Un audit partiel honnête avec
sections terminées/restantes vaut mieux qu'un audit « complet »
superficiel. Ne jamais présenter un partiel comme complet.

1. POSITIONNEMENT (validé par Rom le 2026-12-22)
Ruraam-UML est un projet indépendant pour l'ensemble des
développeurs souhaitant exécuter Linux sur Android. DebAI Direct et
DebAI Launcher sont ses premiers utilisateurs, mais le noyau doit
fonctionner indépendamment d'eux ; tout besoin spécifique passe par
une interface générique documentée ou reste dans l'application.
Objectifs : vrai noyau Linux UML ARM64 en espace utilisateur, sans
root, sans KVM ni hyperviseur obligatoire, sans modification de
l'hôte ; indépendance des distributions, ARM64 multidistribution,
logiciels Linux standards sans recompilation ; performances par
watt, faible mémoire, faible latence d'appels système, faible
consommation au repos ; stockage et réseau optimisés ; VirtIO
optionnel et modulaire, démarrage sans backend graphique ;
portabilité Exynos/Snapdragon/MediaTek/Tensor étudiée et validée
progressivement. Optimisations SoC facultatives, comportement
générique portable par défaut. Références validées : Galaxy S24+
(Exynos 2400, Android 16) et Debian 13 ARM64 ; tout le reste est
objectif tant que non démontré sur le matériel. Philosophie : faire
davantage avec les ressources existantes ; aucune optimisation sans
mesure comparative préalable ; aucun gain au détriment de la
sécurité, de l'intégrité des données ou de la compatibilité.

2. CONTEXTE FIGÉ (vérifié par Muse, ne pas contredire sans preuve)
DebAI Launcher et Direct : deux variantes d'un même dépôt partageant
le moteur UML. Ruraam-UML : chantier transversal indépendant, ni
troisième variante ni troisième APK.
K3-4, référence produit : SMP 1/2/4 vCPU, seccomp=on indispensable
au SMP actuel, ptrace plafonné à 1 vCPU, PREEMPT_VOLUNTARY, HZ=100.
K2 : secours à préserver. K5, expérimental graphique : VirtIO UML et
vhost-user, transport debai-wl, sans DRM/GPU/audio, branche
feat/debai-direct-spike référence 32da4ac3, porte d'entrée G2
clôturée, prototype G2 en cours dans une autre session : ne jamais
perturber G2 ni modifier K5.
Références G1 documentaires, à rattacher aux rapports originaux
(docs/WAYLAND-G1.md) : lecture 610 Mio/s et écriture 410 Mio/s sur
buffers de 4 Mio, ancien transport 57,14 Mio/s, latence médiane
199 µs, p95 343 µs, p99 467 µs, 10 000 échantillons, pages invitées
16 Kio, K5 +4 symboles et +5 056 octets alloués. Transport
expérimental seulement, pas une preuve graphique de bout en bout.
Dettes : K1/K1bis limitations documentées, K1ter comptabilisation
CPU aux frontières, répartition user/sys biaisée par la livraison
des ticks par signal (privilégier temps CPU total et mural),
fork+exec environ 3,3× plus lent sous UML (goulot dominant mesuré),
CPU mono-vCPU à étudier, porte 0 du rapport matériel des six étapes
toujours ouverte et indépendante de ce chantier.

3. ISOLATION
Ruraam-UML seul dépôt recevant le rapport ; DebAI-Launcher lecture
seule stricte. Espaces de travail et répertoires de build isolés,
ne pas changer la branche ni les fichiers des autres sessions,
jamais ouvrir une image ext4 utilisée par une autre session, jamais
installer d'APK par-dessus Launcher ou Direct, ne pas arrêter les
processus PRoot/OpenCode/UML/backends actifs, ne pas modifier les
réglages Android ni le noyau hôte. Les sessions PRoot/OpenCode
quotidiennes de Rom restent fonctionnelles en permanence ; le
Launcher redémarre sous PRoot même après crash ; UML sur demande
explicite uniquement. Si une vérification exige le S24+, décrire le
protocole, la laisser en attente et continuer le reste. Campagnes
matérielles sérialisées par Rom, aucun benchmark simultané avec G2
(biais thermiques et CPU).

4. INVENTAIRE ET PROVENANCE (K2, K3-4, K5, exhaustif et sourcé)
Pour chaque noyau : version Linux exacte, dépôt et commit amont,
branche d'origine, provenance des sources UML ARM64, historique des
modifications locales, configurations effectives et leurs
différences, ligne de commande de démarrage, taille des binaires,
sections ELF et empreinte mémoire si disponibles, compilateur et
version, LLVM/Clang, linker, Android NDK, options et dépendances de
compilation, génération de libuml.so, reproductibilité actuelle,
sommes de contrôle disponibles.
Chaque patch local individuellement : origine, auteur si
identifiable, objectif, fichiers, volume, dépendances, bénéfice
attendu ou démontré, risques, nécessité actuelle, possibilité de
suppression, candidature upstream.
Différences avec l'amont https://github.com/zalexdev/linux-um-arm64 :
mécanismes réels du code contre version épinglée et évolutions
amont pertinentes, correctifs déjà intégrés à ne pas dupliquer.
Ne pas supposer une optimisation absente parce que non documentée.

5. APPELS SYSTÈME ET PROCESSUS (priorité du chantier)
Chemins réels : interception SECCOMP, communication processus
invités ↔ noyau UML, stubs et signaux, changements de contexte,
synchronisation et réveils, futex, seccomp_spin, waiter-bit,
attente active et passive, interruptions, coûts de transition
invité/hôte. Opérations : fork, vfork, clone/clone3, execve/execveat,
posix_spawn et son implémentation effective, threads, wait/waitpid,
openat, stat/statx, read/write, mmap/munmap, mprotect,
gettimeofday/clock_gettime, getpid, signaux. Disponibilité et usage
réel du vDSO ARM64 dans UML. Réductions de coût possibles sans
affaiblir les protections ni changer le comportement attendu des
applications ; aucune modification de glibc ni des applications.
Décomposer le ralentissement fork+exec : création du processus hôte,
initialisation du contexte UML, tables mémoire, duplication des
mappings, stubs, synchronisation, chargement ELF, réveils et
changements de contexte, coût spécifique du SMP. Cible future :
accélérer Bash, APT, Debup, ULPM, Git et les outils de
développement existants, sans recompilation.

6. MÉMOIRE, CPU/SMP, STOCKAGE, RÉSEAU
Mémoire : allocation de la RAM physique UML, support (fichier,
descripteur, memfd, mmap), allocation à la demande ou préallocation,
défauts de page mineurs/majeurs, prefault et fault-around,
copy-on-write, fragmentation, mémoire configurée/réservée/résidente,
cache de pages et duplication éventuelle Android/UML, récupération
de mémoire inutilisée, pression mémoire Android, arrière-plan.
Pages invitées 16 Kio actuelles, ne pas présumer l'hôte identique ;
4 Kio contre 16 Kio en compatibilité/faisabilité seulement ; mesures
par page et par Mio traité ; grandes pages seulement si réellement
supportées par cette architecture. Ne pas appliquer aveuglément les
optimisations des noyaux natifs, serveurs ou KVM.
CPU/SMP : implémentation SMP réelle, création des vCPU,
synchronisations inter-vCPU, contention, équilibrage, migrations,
affinité des threads UML, ordonnanceur invité contre Android,
efficacité à 1/2/4 vCPU, pertinence PREEMPT_VOLUNTARY et HZ=100,
préemption dynamique et timers haute résolution si disponibles,
NO_HZ_IDLE/tickless si supportés, interruptions virtuelles, réveils
inutiles, vCPU inactifs. Architectures ARM hétérogènes : placement
des threads par catégories de cœurs dans les limites des permissions
Android et cpusets autorisés ; jamais de fréquence maximale
permanente, jamais contourner la gestion thermique, aucune
dépendance obligatoire à l'Exynos 2400. Profils économie/équilibré/
performance : propositions jusqu'à validation par benchmark.
Stockage : pilote UBD, chemin complet lecture/écriture, synchrone et
asynchrone, copies, ordonnancement, profondeur de files,
regroupement, readahead, séquentiel/aléatoire, petits fichiers,
fsync/fdatasync, journalisation ext4, interaction ext4 invité ↔
stockage Android, images sparse, fragmentation, amplification des
écritures, énergie, erreurs et arrêts brutaux. Comparer en théorie,
avec protocole : UBD actuel, UBD optimisé, VirtIO-BLK, autres
mécanismes compatibles Android/Bionic sans root ; io_uring seulement
si les restrictions Android et le noyau hôte le permettent. Jamais
proposer en production la suppression des garanties d'intégrité
ext4, des synchronisations indispensables ou de la journalisation
sans analyse explicite des risques : les données de l'utilisateur
priment.
Réseau : transport vectoriel UML existant, passt, copies,
regroupement, sendmmsg/recvmmsg, latence, MTU, débits TCP/UDP, coût
CPU, IPv4/IPv6, DNS, changements de réseau Android, VPN et filtrage
DNS de l'hôte. Comparer avec une éventuelle architecture VirtIO-NET
et son backend utilisateur : gains, coûts, dépendances, risques.
Ne pas mélanger le transport graphique debai-wl avec les
performances du réseau invité.

7. SOBRIÉTÉ, COMPILATION, SÉCURITÉ
Options activées sans usage démontré, chacune : fonction,
dépendances, justification actuelle, coût taille/mémoire si connu,
effet démarrage, surface exposée, risque de retrait, compatibilité
future ; classer indispensable/recommandée/facultative/
expérimentale/candidate au retrait. Ne rien désactiver dans ce lot.
Compatibilité réelle à vérifier, sans la supposer pour ARCH=um,
SUBARCH=arm64 et Bionic : optimisation Clang taille/vitesse, LTO et
ThinLTO, PGO, suppression des sections inutilisées, réduction des
dépendances, niveau ISA ARM64 générique, variantes SoC éventuelles.
Distinguer taille du fichier, sections chargées et mémoire réelle.
Conserver protections de sécurité et capacités de diagnostic.
Sécurité défensive : frontières de confiance, hostfs et confinement
des répertoires partagés, descripteurs de fichiers, isolation
mémoire hôte/invitée, séparation des processus, VirtIO et vhost-user,
cycle de vie des ressources partagées, erreurs, quotas mémoire,
disparition d'un backend, arrêt brutal, nettoyage, SECCOMP et
restrictions Android. Documenter garanties réelles et limitations du
modèle UML ; ne pas le présenter comme une frontière équivalente à
une VM matérielle sans preuve. Aucun affaiblissement des protections
pour quelques pourcentages de performance.

8. BENCHMARKS À PRÉPARER (aucune exécution sur le téléphone)
Protocole reproductible micro et applicatif, priorités :
1) processus et appels système : création répétée, fork seul,
fork+exec, /bin/true, threads, appels simples, openat/stat/read/
write, changements de contexte, réveils futex ;
2) mémoire : allocation, défauts de page, première écriture,
séquentiel, mmap/munmap, copie, démarrage et repos ;
3) CPU/SMP : mono, 2 et 4 vCPU, efficacité parallèle, contention,
charge soutenue, thermique ;
4) stockage et réseau : petits fichiers, aléatoire, débits
séquentiels, latence fsync, extraction d'archives, débit et latence
réseau local, coût CPU du transport ;
5) usages réels : démarrage jusqu'au shell, arrêt propre, commandes
Bash répétées, scripts à nombreux sous-processus, Git sur dépôt
local riche en fichiers, démarrage Python, Node.js, OpenCode,
compilation d'un petit projet, APT local sans réseau, opérations
Debup/ULPM représentatives sans modifier l'environnement de Rom.
Comparaisons préparées : K3-4, K5, futures variantes, Debian PRoot
quand pertinent, natif Android pour les microbenchmarks réellement
comparables. Pour chaque benchmark : objectif, commande exacte,
dépendances, méthode, durée, répétitions, préchauffage, cache froid
et chaud, températures initiale et finale, charge et alimentation,
vCPU et RAM, tailles de pages hôte et invitée, minimum, médiane, p95
et p99 si pertinents, dispersion, seuil de régression justifié par
la variabilité, limites méthodologiques, ce que la mesure démontre
et ne démontre pas. Séries alternées ou randomisées entre variantes
contre les effets thermiques et de fréquence. Ne pas confondre temps
CPU et mural, ne pas double-compter Android et invité.

9. ÉNERGIE MOBILE
Protocole sans root : repos, arrière-plan, écran éteint, compilation,
opérations répétées, température, throttling, réveils CPU, activité
des threads, efficacité par tâche accomplie. Mesures réellement
disponibles seulement ; temps CPU, décharge batterie et thermique
identifiés comme indicateurs indirects ; jamais de watts inventés.
Un gain de vitesse à consommation disproportionnée n'est pas
automatiquement une amélioration.

10. INDÉPENDANCE ET PORTABILITÉ
Inventorier les couplages à DebAI, Debian ou au S24+ : chemins codés
en dur, noms de packages Android, paramètres de démarrage,
hypothèses rootfs, init/systemd, console, stockage, réseau, hostfs,
superviseur, périphériques personnalisés, API Android spécifiques,
taille des pages, hypothèses CPU/SoC. Classer : générique, à
généraliser, à sortir du noyau, spécifique au consommateur. Décrire
le contrat d'interface public pour un développeur tiers sans DebAI.
Compatibilité future étudiée (Debian, Ubuntu, Alpine, Arch Linux
ARM, autres ARM64 pertinentes), aucune annoncée sans validation.
debai-wl conserve nom et interface pendant G2 ; généralisation
étudiée plus tard, sans rupture ni modification concurrente.

11. DÉPÔT ET BACKLOG
Respecter la charte : README.md anglais, README.fr.md, configs/ et
fragments minimal/mobile/virtio/experimental, patches/, scripts/
compilation reproductible, benchmarks/, tests/, docs/,
docs/integration/, provenance/, ROADMAP.md, UPSTREAM.md. Fragments
réutilisables plutôt que multiplication des branches ; base amont
épinglée par commit exact ; chaque patch identifiable et documenté ;
futures releases binaires avec sources complètes correspondantes
(GPLv2), configurations, correctifs, scripts de reconstruction,
sommes de contrôle et manifeste. Dans K-A0, proposer l'organisation
détaillée dans le rapport uniquement, ne créer aucun autre fichier.
Backlog priorisé en lots bornés, chacun : problème, preuve,
catégorie mesure/configuration/patch/architecture, gain attendu sans
chiffres inventés, coût, risque, dépendances, compatibilité Android,
impact énergétique, protocole de validation, critères Go/No-Go,
retour arrière, dépendance G2/G3. Identifier : préparables
immédiatement, à attendre après G2, exigeant une campagne matérielle,
exigeant une nouvelle variante, à ne pas développer, proposables en
amont. Séquence hypothétique à confirmer ou réviser selon les
preuves : K-A0 audit, K-A1 reproduction fidèle K3-4/K5, K-A2
benchmarks de référence, K-A3 création de processus, K-A4 mémoire et
appels système, K-A5 énergie et ordonnancement mobile, K-A6
stockage, K-A7 réseau. Seul K-A0 est autorisé.

12. CONCLUSION OBLIGATOIRE : PLAN DE REPRODUCTION K-A1
Premier objectif du dépôt : reproduire fidèlement K3-4 et K5 depuis
Ruraam-UML, indépendamment de DebAI-Launcher, avant toute
optimisation. Le rapport se termine par le lot K-A1 détaillé :
sources exactes, commits amont, ordre des correctifs, configurations,
dépendances, chaîne de compilation, versions NDK/Clang/linker,
commandes de reconstruction, artefacts attendus, manifestes,
comparaison des sommes de contrôle, critères de reproductibilité
binaire, critères d'équivalence fonctionnelle si les binaires ne
sont pas strictement identiques, protocole futur de validation S24+,
préservation des fonctionnalités K3-4 et K5, stratégie de repli.
Ne pas réaliser cette reproduction pendant K-A0.

13. LIVRABLE ET VERDICT
Rapport unique docs/KERNEL-AUDIT-K-A0.md, branche audit/kernel-uml.
Chaque affirmation sourcée : fichier et ligne, commit, configuration,
rapport de benchmark existant ou documentation officielle. Distinguer
toujours MESURÉ / VÉRIFIÉ DANS LE CODE / DOCUMENTÉ EN AMONT /
HYPOTHÈSE / NON VÉRIFIÉ. Synthèse lisible, limitations, risques,
priorités. Avis technique indépendant et argumenté : principaux
goulots, optimisations déjà présentes, lot à lancer après G2, lot à
éviter ou abandonner, gains bénéficiant automatiquement à toutes les
applications Linux standards, garantie d'indépendance vis-à-vis de
DebAI. Budget insuffisant : avancement conservé dans le rapport,
sections terminées et restantes précisées. Aucune fusion, tag,
release, installation, modification de noyau, test matériel ni
perturbation des sessions existantes. Décision finale à Rom.
Tu peux commencer K-A0.
```
