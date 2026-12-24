# Mandat enquête — mutation du disque banc à 15:26 (2026-12-24)

Validé par Rom le 2026-12-24 : enquête d'abord, avant toute
re-livraison ou relance de qualification. Lecture seule : aucune
réinstallation, aucun boot, aucune correction, aucune modification
de l'état on-device (préserver les preuves).

## Faits établis

- Installation S1-ter conforme, SHA disque relu exact `6db4368e…2d`
  (rapport `e098d42a`).
- Qualification S1 arrêtée avant démarrage (rapport `4df1d595`) :
  disque `files/s1/uml/debian13.ext4` SHA observé `346fbb03…bf`,
  mtime 15:27, artefacts runtime `.uml/k1r2hJ/`, `hostfs/`, `tmp/`,
  `init.ubd`, `supervisor.ubd` datés 15:26, aucun journal console,
  aucun process UML en cours. APK conforme `2ed198ca…72`.

## Questions de l'enquête

1. Chronologie exacte 15:20–15:30 : installation, livraison disque,
   première ouverture éventuelle de l'app banc, création des
   artefacts runtime, mutation du disque — horodatages fichiers,
   journaux app (`files/direct/boot.log` ou équivalent), logcat si
   encore disponible, `dumpsys` (dernière utilisation, processus).
2. Mécanisme : l'app banc démarre-t-elle UML automatiquement à
   l'ouverture, à l'installation, ou sur un événement système ?
   Réponse depuis le code du flavour s1 (point d'entrée, service,
   provisionnement) confrontée aux preuves on-device.
3. Nature de la mutation : le disque a-t-il été monté par un invité
   (journal ext4, superbloc, compteur de montages, dernière écriture)
   ou seulement touché par l'hôte (croissance UmlGrowth, copie,
   sparse) ? Comparaison debugfs/dumpe2fs disque muté vs image
   autorisée, en lecture seule, sans monter l'image mutée en écriture.
4. L'invité a-t-il démarré systemd ou un shell ? Traces dans l'image
   mutée (journal systemd, /root, timestamps internes) lues en
   lecture seule.
5. Conclusion : cause établie ou hypothèses classées avec preuves ;
   garde proposée pour empêcher la mutation entre livraison et
   qualification (ex. disque en lecture seule jusqu'au GO, app non
   ouverte, vérification SHA juste avant boot dans la même session).

Rapport commité sur `feat/omamobile-uml-s1`, push autorisé. Aucune
re-livraison, qualification, fusion, PR, tag ou release dans ce lot.
La relance qualification restera un GO distinct de Rom après enquête.
