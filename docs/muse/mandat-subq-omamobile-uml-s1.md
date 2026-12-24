# Mandat S1 Omamobile-UML — Arch + systemd dans UML uniquement

Validé par Rom le 2026-12-23 (« GO S1 UML uniquement »). S0 clôturé :
rapport `docs/OMAMOBILE-UML-S0-AUDIT.md` sur `feat/omamobile-uml-s0-audit`
à `3d772bb6`, contre-audit Iceman acceptable, corrections appliquées.

## Périmètre

S1 = Arch Linux ARM + systemd PID 1 dans le noyau UML K3-4, rien d'autre.
Pas de shell, pas de Hyprland, pas de transport graphique, pas de launcher
HOME : c'est S2/S3, sur autorisations distinctes.

Gardes absolues :
- UML uniquement. Aucun PRoot dans le projet, aucun raccourci façon
  Omdroid, aucune réutilisation du pont audio PRoot.
- debai-wl hors périmètre (tests réservés à DebAI Direct) ; aucun X11,
  Termux:X11 abandonné définitivement.
- Sessions PRoot/OpenCode quotidiennes de Rom, disque Debian, DebAI
  Direct/G2 intacts ; aucun réglage Android modifié sans son accord.
- Image/disque Arch séparés du disque Debian ; le chemin de démarrage
  Debian/Direct existant reste fonctionnel et sélectionnable.
- Aucune fusion, PR, tag, release ni publication sans validation de Rom.

## Ordre imposé

1. **R5 d'abord, critère d'arrêt n°1** : exécuter les binaires Arch ARM
   critiques (systemd, pacman, glibc, bash, quickshell si disponible)
   dans l'invité UML à page 16 K et rapporter le résultat brut par
   binaire. Si un binaire critique ne se charge pas : arrêt, rapport,
   décision 4 K/16 K à Rom — aucun contournement en douce, aucun rebuild
   noyau sans sa décision.
2. Image Arch minimale reproductible : provenance épinglée (miroir,
   date, paquets, hashes), sddm masqué ou multi-user.target, un seul
   gestionnaire réseau, unités dépendant des écarts noyau nommés en S0
   (PSI, FANOTIFY, AUDIT, CFS_BANDWIDTH, CGROUP_BPF) désactivées
   explicitement et listées. Taille d'image mesurée selon la méthode R7.
3. Chemin de démarrage systemd : modifier le démarrage invité
   (aujourd'hui init=/bin/sh puis uml-init) pour exec systemd après les
   montages, de façon sélectionnable par image/profil, sans casser le
   démarrage Debian/Direct. RAM dans le plafond réel 4 Gio (R6).
4. Preuves mesurées sur le S24+ : boot jusqu'à basic.target/prompt avec
   méthode écrite (départ → cible, plusieurs runs, chiffres bruts),
   systemctl --failed, journal des unités en échec et pourquoi, RSS
   invité, arrêt propre chronométré, redémarrage et persistance.
   Aucune performance sans mesure ; NON MESURÉ dit comme tel.

## Branche et livraison

Branche dédiée `feat/omamobile-uml-s1`, créée depuis le head réel de la
branche portant le runtime UML qualifié (à nommer et épingler au départ
dans le rapport), sans modifier la branche G2 en cours. Push de la
branche autorisé pour relecture Muse + contre-audit Iceman. Rapport
`docs/OMAMOBILE-UML-S1.md` sur la branche : verdict Go/No-Go S2 argumenté,
mesures brutes, écarts R1–R17 soldés ou restants, limitations honnêtes.

Décisions embarquées par Muse (coller le mandat les valide) : nom de
branche, base = branche du runtime qualifié épinglée au départ, rapport
sur la branche, ordre R5 → image → démarrage → mesures.
