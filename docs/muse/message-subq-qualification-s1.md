# Message SubQ — qualification S1 (2026-12-24)

SubQ, GO qualification S1 Omamobile-UML, validé par Rom le
2026-12-24. Installation S1-ter conforme, rapport head
e098d42a branche feat/omamobile-uml-s1.
Artefacts installés SHA exacts : APK
2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72,
disque 6db4368e92c972f1233df84a32a5d584c876ad6c361c7a92ad9cfa36335dcb2d.
Périmètre : boot Arch/systemd dans noyau UML via APK banc S1,
critère R5 page invité 16K contre userspace Arch 4K premier
critère arrêt, mesures boot/RAM/processus, journal complet.
Gardes : sessions PRoot/OpenCode intactes, launcher/Direct
inchangés, aucun HOME, aucun réglage Android, S2 NO-GO.
Rapport avec preuves brutes, échec honnête si R5 bloque, aucune
correction ni rebuild sans GO distinct.
