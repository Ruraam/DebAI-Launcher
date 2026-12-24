```text
Rapport DebAI Direct lot 1 lu et passé à la grille figée avant ton
rapport. Verdict : code conforme avec réserves, mais APK non
installable en l'état pour la qualification. Complément borné ci-dessous,
avant toute autorisation d'installation de Rom. Rien à installer sur le
S24+, aucune fusion, aucune publication.

CE QUI EST VERT, NE LE REFAIS PAS
- D1 : applicationId dev.debailauncher.direct sur l'artefact, une seule
  activité lançable, un seul service, zéro catégorie HOME, permissions
  listées une à une et justifiées, manifeste fusionné fossDebug
  identique à c9689f45.
- D2 : DirectRuntime sans Runtime, journal de démarrage et
  DirectIsolationTest. C'est la preuve demandée.
- Compteurs honnêtes : échecs préexistants/instable identifiés sur la
  base, aucune régression revendiquée sans preuve, comparaison de
  taille honnête (+0,37 %, aucune baisse revendiquée), contenu invité
  constaté (Debian 13 de base, pas de Debup, pas d'ULPM, rien ajouté).
- Aucun résultat matériel affirmé. Correct.

RÉSERVE 1 — SÉQUENCE ÉTAPE 5, À CLARIFIER
Tu as traité la checklist matérielle étape 5 comme terminée parce
qu'elle n'était ni dans l'arbre ni dans ta session. De notre côté, son
rapport complet en 6 étapes n'a pas été livré et la porte 0 reste
ouverte ; les captures de Rom montrent des démonstrations, pas le
rapport. Dis explicitement dans ton complément : ce rapport existe-t-il
quelque part, et sinon, reconnais qu'il reste dû. Ne le déclare pas
terminé par absence de trace. Rom arbitrera la séquence ; en attendant,
aucune installation Direct.

RÉSERVE 2 — APK DE QUALIFICATION À RECONSTRUIRE EN RÉFÉRENCE
L'APK rapportée (64 472 015 octets, SHA-256 ba329324…) n'est pas
l'artefact de qualification : signature locale d4468b8f… au lieu du
keystore debug persistant, entrées reconstituées (SDK téléchargé,
aapt2 x86_64 sous qemu, morceaux UML du probe K3, AAR sherpa de
compilation). Si Rom l'installait, la future APK correctement signée
ne pourrait pas la mettre à jour par-dessus : désinstallation, donc
perte du disque Direct et de la persistance à qualifier.
- Pousse la branche feat/debai-direct (sans fusion) pour que les
  commits D1→D4 soient vérifiables, et lance la CI GitHub distante.
- Produis l'APK direct de référence par le chemin CI normal, signée
  avec le keystore debug persistant, vraie AAR, entrées natives
  d'origine. Rapporte taille, SHA-256, empreinte du certificat, et
  refais le dump manifeste/permissions sur cet artefact-là.
- Si le chemin CI ne peut pas produire le flavor direct, dis
  précisément ce qui bloque au lieu de reconstituer un artefact local.

RÉSERVE 3 — PREUVES D3 ABSENTES DU RAPPORT
Ton rapport prouve D1, D2, D4 mais ne documente pas D3. Complète, en
distinguant ce qui est prouvé par test/journal de ce qui attendra le
matériel :
- valeurs effectives transmises au noyau et journalisées (K3-4,
  ncpus=4, seccomp=on, RAM 4 Gio), pas seulement réglages affichés ;
- échec seccomp/SMP : écran d'erreur/reprise avec journal, aucun
  repli ptrace ni boot dégradé présenté comme réussi, et le test qui
  le prouve s'il existe ;
- disque : image ext4 signée existante de 1024 MiB installée par
  UmlDisk — explique l'écart avec la taille par défaut du launcher
  annoncée dans le lot, le rôle exact de UmlGrowth hors ligne, et ce
  que l'utilisateur obtient au premier boot (taille réelle, place
  libre, agrandissement automatique ou réglage) ;
- arrêt via notification et via réglages, bouton retour, écran de
  reprise après arrêt non propre : implémentation et preuves
  disponibles avant matériel.

RAPPORT DE COMPLÉMENT ATTENDU
État réel de la checklist étape 5 ; branche poussée et tête exacte ;
CI distante verte ou rouge telle quelle avec compteurs ; APK de
référence (taille, SHA-256, certificat, dump manifeste) ; preuves D3
ci-dessus ; limitations restantes. Aucune installation, aucune fusion :
Rom autorisera la checklist matérielle sur l'artefact de référence,
ou pas.
```
