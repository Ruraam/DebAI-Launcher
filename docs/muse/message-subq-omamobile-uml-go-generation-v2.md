# Message SubQ — GO génération/build image v2 Omamobile-UML

Validé par Rom le 2026-12-24, après vérification Muse : aucune racine
ni image v2 n'existe (ni local, ni branche) ; l'image S1-bis livrée sur
le S24+ (SHA `e43b51e3…f8`) est un disque de calibration non conforme
à la recette v2. Périmètre strictement celui du « GO génération/build »
de `docs/S1-ter-PROCEDURE-FINALE.md` (`feat/omamobile-uml-s1` @
`ab1ddac5`) : génération des assets, construction de l'image v2 et de
l'APK, contrôles C1–C5, rapport d'artefact. N'autorise ni installation,
ni livraison sur l'appareil, ni modification de code, ni S2.

---

SubQ, GO génération/build Omamobile-UML, validé par Rom le 2026-12-24.

Base : `feat/omamobile-uml-s1` @ `ab1ddac5`, procédure
`docs/S1-ter-PROCEDURE-FINALE.md` faisant foi. Vérification Muse : il
n'existe encore ni racine ni image v2 ; l'image S1-bis sur l'appareil
(SHA e43b51e3…f8) est un disque de calibration non conforme v2, elle
n'est ni réutilisée ni écrasée par ce lot.

Périmètre autorisé, et lui seul :
1. Préconditions de génération de la procédure : arbres épinglés et
   propres (DebAI @ 680a4faf ou tête banciste journalisée, OmaMobile
   re-épinglé par ls-remote avec delta contre f3aeb4b re-qualifié),
   artefacts moteur épinglés avec SHA, scripts de fetch journalisés.
2. Génération des assets dans l'arbre (init.deb, supervisor.deb),
   dpkg-deb --info et -c journalisés, SHA-256 relevés.
3. Construction de l'image v2 selon la recette CT2/CT4 : resolved,
   NetworkManager (si présent), sshd, sddm (si présent) et oomd
   masqués ; /etc/resolv.conf fichier régulier vide ; aucun .network
   pour vec0 ; default.target → multi-user.target ; superviseur copié
   comme fichiers, perl présent. e2fsck -fn propre, échantillons
   debugfs conformes (setuid, propriétaires non-root, capacités
   newuidmap/newgidmap), taille minimale R7 recalculée, SHA-256 émis
   et journalisé.
4. Construction de l'APK banc et contrôles C1–C5 complets, journalisés.
5. Rapport d'artefact : SHA-256 et taille de l'APK, certificat,
   manifeste (package, zéro HOME, permissions), SHA-256 du disque v2,
   taille R7, résultats C1–C5 un par un, écarts et limitations
   honnêtes. Rapport commité sur la branche, push autorisé.

Gardes : aucune installation ni livraison sur le S24+, aucun adb push,
aucune modification de code (le verrouillage du sélecteur Shell CT3 et
le renommage du disque restent hors périmètre), aucune fusion, PR, tag
ou release, S2 toujours NO-GO, sessions PRoot/OpenCode et disque
Debian/Direct intacts. Tout manquement C1–C5 = NO-GO installation,
rapport au constat sans rustine.

Arrêt après le rapport d'artefact : le GO installation nommera le SHA
exact de l'APK et du disque v2, sur décision distincte de Rom.
Relecture Muse + contre-audit Iceman ensuite.
