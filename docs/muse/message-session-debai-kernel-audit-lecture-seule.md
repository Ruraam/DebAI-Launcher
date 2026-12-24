# Session DebAI Kernel — lot K-A0 : audit lecture seule

Message prêt à coller dans une nouvelle session OpenCode dédiée au
noyau UML. Préparé par Muse le 2026-12-22, envoi non confirmé.
Décisions embarquées (les coller telles quelles vaudrait validation) :
audit strictement en lecture seule, aucun benchmark matériel pendant
les campagnes G2, DebAI Launcher gelé comme référence, une seule
session noyau en plus de la session Direct G2.

```text
Session fraîche, chantier DebAI Kernel, lot unique K-A0 : audit du
noyau UML en lecture seule et préparation de benchmarks.
Tu travailles dans le nouveau dépôt Ruraam/Ruraam-UML (créé le
2026-12-22 ; charte README.md/README.fr.md/ROADMAP.md/UPSTREAM.md
déjà poussée sur main au commit 289f276, à lire en premier) :
c'est là que vit ton rapport. L'état actuel du noyau se lit dans
Ruraam/DebAI-Launcher, en lecture seule stricte.
Aucune modification de code, de configuration, de patch ou de
binaire dans ce lot, dans aucun des deux dépôts. Aucune fusion,
publication, installation d'APK ni test matériel sans accord
explicite ultérieur de Rom.

Positionnement validé par Rom le 2026-12-22 :
Ruraam-UML est un projet indépendant destiné à l'ensemble des
développeurs souhaitant exécuter Linux sur Android. DebAI Direct
et DebAI Launcher sont ses premiers utilisateurs, mais le noyau ne
doit pas dépendre de ces applications pour fonctionner.
Objectifs : indépendance vis-à-vis des distributions, compatibilité
ARM64 multidistribution, Android sans root ni KVM ni modification
de l'hôte, portabilité Exynos/Snapdragon/MediaTek/Tensor étudiée et
validée progressivement, performances par watt, faible mémoire,
faible latence d'appels système, stockage et réseau optimisés,
VirtIO optionnel et modulaire, logiciels Linux standards sans
recompilation. Le S24+ et Debian 13 restent les références
matérielle et logicielle validées ; le reste est objectif, pas
affirmation.

Contexte figé (vérifié par Muse, ne pas le redécouvrir ni le
contredire sans preuve) :
- DebAI-Launcher et DebAI Direct sont deux variantes d'un même
  dépôt et partagent le moteur UML. DebAI Kernel est un chantier
  transversal sur ce moteur commun, pas une troisième variante ni
  un troisième APK.
- Référence produit : noyau K3-4 (SMP 1/2/4 vCPU, seccomp=on
  indispensable au SMP, ptrace plafonne à 1 vCPU,
  PREEMPT_VOLUNTARY, HZ=100), K2 en secours. K5 est le noyau
  expérimental minimal du chantier graphique (VirtIO/vhost-user,
  sans DRM/GPU/audio), branche feat/debai-direct-spike à 32da4ac3,
  porte d'entrée G2 clôturée, prototype images G2 en cours dans
  une autre session : ne pas toucher à cette branche ni à K5.
- Dettes et limites connues : K1/K1bis en limitation documentée,
  K1ter (comptabilisation CPU aux frontières) dette explicite, la
  répartition user/sys invitée est biaisée par la livraison des
  ticks par signal — mesurer au temps total et mural. Goulot
  dominant mesuré : création de processus, fork+exec 3,3× plus
  lent sous UML, puis CPU mono-vCPU. Porte 0 (rapport matériel des
  6 étapes) toujours ouverte : les captures ne la ferment pas.
- Contrainte dure : les sessions PRoot/OpenCode quotidiennes de
  Rom et son environnement de test ne doivent jamais être cassés,
  migrés ni rendus inaccessibles. Le launcher redémarre sur PRoot
  même après crash ; UML uniquement sur demande explicite.

Isolation obligatoire :
- Dépôt Ruraam-UML pour tes livrables, branche dédiée
  audit/kernel-uml ; DebAI-Launcher en lecture seule, worktree et
  répertoires de build distincts si tu dois y regarder de près.
- Ne jamais ouvrir une image ext4 utilisée par une autre session,
  ne jamais installer par-dessus le launcher ou Direct.
- Si un point exige un test sur le S24+, le décrire et s'arrêter :
  les campagnes matérielles sont sérialisées par Rom, jamais en
  parallèle des mesures G2 (thermique et CPU fausseraient les
  deux séries).

Travail demandé :
1. Inventaire exact et sourcé : versions et provenance des noyaux
   (K3-4, K2, K5), base amont et écart à l'amont, patches locaux
   un par un (but, taille, risque, candidat amont ou non),
   configurations effectives et leurs différences, taille des
   binaires, chaîne de build et reproductibilité.
2. Audit par domaine — performances, mémoire (page invitée
   16 KiB), CPU/SMP/seccomp, stockage, réseau, timers/idle,
   sécurité (hostfs, VirtIO, vhost-user, surfaces exposées à
   l'invité) : pour chaque constat, distinguer fait mesuré,
   fait lu dans le code et hypothèse. Aucune optimisation
   proposée sans baseline mesurée ou protocole pour l'obtenir.
3. Sobriété de configuration : pilotes et options activés sans
   usage démontré dans l'invité, coût estimé (taille, surface,
   temps de boot) et risque de retrait, sans rien retirer.
4. Protocole de benchmarks préparé, non exécuté sur l'appareil :
   fork+exec et création de processus d'abord (goulot connu),
   puis boot, idle, débit stockage et réseau, SMP 1/2/4,
   latences. Pour chaque mesure : commande exacte, répétitions,
   médiane/minimum, conditions (température, charge, vCPU, RAM),
   seuil de régression proposé et ce que le chiffre ne prouve pas.
5. Backlog priorisé en lots bornés, chacun avec gain attendu,
   risque, preuve exigée, repli et dépendance éventuelle à G2/G3.
   Classer : mesure, configuration, patch, architecture. Signaler
   explicitement ce qui doit attendre la fin de G2.

6. Indépendance et portabilité, conséquences du positionnement :
   inventorier tout couplage actuel à DebAI ou à Debian (chemins,
   paramètres, hypothèses d'init/systemd, options de config
   spécifiques) et classer générique / à généraliser / à sortir du
   noyau ; inventorier les hypothèses liées au S24+ (page invitée
   16 KiB contre 4 KiB ailleurs, seccomp Android, restrictions
   vendeur) et ce qu'exigerait une validation sur un autre SoC ;
   décrire le contrat d'interface public (binaire, paramètres de
   démarrage, modèle de périphériques) tel qu'un développeur tiers
   le consommerait sans DebAI. Performances par watt : protocole
   en proxy mesuré (temps CPU, décharge batterie, thermique),
   jamais en watts inventés.
7. Charte du dépôt Ruraam-UML, structure validée par Rom :
   README.md en anglais et README.fr.md, configs/ avec fragments
   réutilisables (minimal, mobile, virtio, experimental),
   patches/, scripts/ (compilation reproductible), benchmarks/
   (comparaisons automatisées), tests/ (non-régression), docs/ et
   docs/integration/ (projets tiers), provenance/, ROADMAP.md
   indépendante de DebAI, UPSTREAM.md (provenance, contributions
   originales, correctifs locaux, politique de synchro amont).
   Releases binaires toujours accompagnées de l'archive complète
   des sources correspondantes (GPLv2). Optimisations spécifiques
   à un SoC facultatives, comportement générique portable par
   défaut. debai-wl conserve son nom pendant G2 ; sa
   généralisation pour d'autres projets s'étudiera ensuite, sans
   casser la compatibilité. Proposition détaillée dans le rapport,
   rien créé au-delà du rapport sans accord de Rom.

Séquence validée par Rom : ce lot K-A0 (audit) prépare le premier
objectif du dépôt, reproduire fidèlement K3-4 et K5 depuis
Ruraam-UML avant toute optimisation. Ton rapport doit donc se
terminer par le plan exact de cette reproduction (sources,
patches, configs, chaîne de build, critères d'identité de
comportement sur le S24+) en lot borné prêt à valider. Ne pas
perturber le développement actuel de DebAI.

Rapport unique docs/KERNEL-AUDIT-K-A0.md dans Ruraam-UML, sur la
branche dédiée, avec sources (fichier:ligne ou commit) pour
chaque affirmation, limitations honnêtes et verdict proposé :
quel lot noyau lancer après G2, et lequel ne jamais lancer.
Décision à Rom.
Si le budget de session s'épuise, rapport d'avancement honnête
avec état exact, jamais d'audit partiel présenté comme complet.
```
