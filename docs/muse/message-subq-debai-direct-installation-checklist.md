```text
Complément DebAI Direct lu et vérifié : branche feat/debai-direct
poussée à 797e6154, tête de code 05c77cb3, CI distante verte après le
run rouge expliqué, APK de référence CI signée keystore debug
persistant, preuves D3 documentées. Le rapport checklist étape 5 reste
dû et la porte 0 reste ouverte : cette autorisation ne les clôt pas.

Rom autorise explicitement l'installation de l'APK DebAI Direct de
référence et le déroulement de sa checklist matérielle, dans cet ordre
et avec ces gardes-fous.

APK autorisé, et lui seul :
- app-direct-debug.apk, 66 105 198 octets
- SHA-256 8b9f7dadcd52110accb6f3e9693465baaca059ab853a866cd1b2bb7ecf41a547
- certificat SHA-256
  3a5ebf4cbaea6348b949fa317b4ff3fc91bdc05210d48f14e3af2f49d56b02f2
- package dev.debailauncher.direct, version 1.22.0-direct
- artefact CI debai-direct-apk du run vert 50805414097, tête de code
  05c77cb3
Vérifie taille, SHA-256 et certificat avant installation. Si quoi que
ce soit diffère, arrête et rapporte, n'installe pas un autre artefact.

GARDES ABSOLUES
- Installation à côté du launcher, jamais par-dessus : applicationId
  distinct, le launcher et ses données ne doivent pas être touchés.
- Avant installation, note l'état du launcher : backend actif, sessions
  PRoot/OpenCode présentes. Après la checklist, revérifie qu'elles sont
  intactes et que le launcher redémarre sur PRoot.
- Aucune fusion, aucune publication, aucun rebase de la PR #8.
- Arrêt immédiat et rapport si une garde casse : launcher remplacé ou
  sessions perdues, repli ptrace ou 1 vCPU présenté comme réussi,
  disque du launcher touché, boucle de boot.

CHECKLIST, DANS L'ORDRE, SORTIES BRUTES À L'APPUI
1. Coexistence : Direct installé à côté du launcher, icône présente,
   Direct absent des launchers par défaut possibles, permissions
   affichées par Android conformes au dump manifeste.
2. Premier boot : installation du disque avec progression, écran de
   boot honnête, arrivée au shell terminal plein écran. Journal de
   démarrage components=uml,disk,dns,terminal,foreground-service avec
   launcher/widgets/voice/themes/wayland/proot tous false.
3. Valeurs effectives dans l'invité, pas réglages affichés : nproc=4,
   MemTotal ≈ 4 Gio, mode SECCOMP effectif, uname noyau K3-4, ligne
   noyau journalisée mem=/ncpus=4/seccomp=on.
4. Réseau et paquets : DNS fonctionnel, apt update réussi. Contenu
   constaté : Debian 13 de base, pas de Debup, pas d'ULPM.
5. Disque : taille réelle au premier boot (image 1024 MiB), espace
   libre rapporté par ext4, fichier créé dans l'invité.
6. Arrêt propre via notification, durée chronométrée, ext4 propre ;
   relance, fichier toujours là (persistance), valeurs effectives
   revérifiées.
7. Arrêt propre via réglages, durée chronométrée. Bouton retour
   Android pendant la session : Debian ne meurt pas en silence.
8. Arrêt non propre simulé sans danger pour le disque du launcher
   (tuer le processus Direct) : relance sur l'écran de reprise, jamais
   de boot automatique, journal consultable, démarrage manuel ensuite
   avec disque sain.
9. Retour au launcher : redémarrage sur PRoot, sessions OpenCode
   intactes, UML du launcher toujours sur demande explicite.

RAPPORT ATTENDU
Chaque étape verte ou rouge avec sorties brutes, durées d'arrêt
chronométrées, valeurs effectives, état du launcher avant/après,
limitations restantes. Ne déclare ni la porte 0 franchie ni l'étape 5
terminée : ce rapport-ci ne concerne que DebAI Direct. Si tout est
vert, dis-le ; le spike bureau Wayland attendra l'arbitrage de Rom.
```
