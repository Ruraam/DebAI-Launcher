# Contre-audit Iceman S1-ter (2026-12-24)

Transcription reçue le 2026-12-24 à 13:38 CET. Lecture seule,
aucune correction/rebuild/install. SHA reconfirmés image v2
a5080c881f98323363326339a479eb7745a2d3a70c925fc04094062bce1af6c5,
APK 2ed198cab040e6a1acf383e8aa29ab047d59039819b167fc0d282db3de9cec72.

Verdict : NO-GO bloquant étape 3 image.
- R1 caps newuidmap/newgidmap manquantes (security.capability
absente, présentes en S1-bis cap_setuid/cap_setgid).
- R2 groupes non-root perdus : wall/write gid 0 contre gid 5,
/var/log/journal gid 0 contre gid 981.
- R3 branche livraison feat/omamobile-uml-s1-base divergente de
feat/omamobile-uml-s1@a189b88, réserve organisationnelle.
Cause : source arch-root déjà gid 0 sans caps, mke2fs -d ne
recopie pas security.capability.
C1-C5 OK sur leurs périmètres, ne couvrent pas debugfs étape 3.
Installation NO-GO maintenu jusqu'à régénération conforme ou
dérogation explicite de Rom.
