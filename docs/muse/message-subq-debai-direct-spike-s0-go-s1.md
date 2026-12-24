```text
Rapport S0 lu : faisabilité prouvée sur le matériel, les deux
extrémités waypipe 0.11.3 tournent sur leur vrai système (Bionic
1 460 016 octets, invité glibc 1 512 280 octets), hostfs écarté par
test réel, pas de TCP localhost, compositeur WaylandServer mutualisé
sans duplication, copies et compression documentées, latence
entrée→affichage déclarée NON MESURÉE. C'est exactement le niveau de
preuve demandé. S0 est Go, avec les compléments ci-dessous avant S1.

LE PLAN ET LES SEUILS QUI FONT FOI
- S0 préalables, S1 preuve (foot déjà dans l'image, puis une app
  graphique légère, cycle de vie Android complet selon les
  compléments de Rom), S2 mesures, verdict Go/No-Go de Rom.
- Seuils figés : latence transport médiane < 50 ms, p99 < 100 ms
  (entrée→affichage NON MESURÉE sans instrumentation, comme tu l'as
  écrit) ; CPU repos fenêtre ouverte < 5 % d'un cœur ; CPU hôte sous
  charge rapporté, Go si < 50 % d'un cœur ; RAM supplémentaire
  totale vs terminal seul < 300 Mio, sans double comptage
  hôte/invité ; arrêt propre fenêtre ouverte < 10 s.
- Méthode proposée acceptée : 1440×3120, 60 Hz, 60 s, au moins 600
  images, 5 runs, protocole écrit avant les chiffres.

COMPLÉMENTS AVANT S1
1. Disque : l'agrandissement UmlGrowth vers 2 Gio du plan n'apparaît
   pas dans ton rapport. Il ne reste que 115 Mio libres. Rejoue-le
   sur l'appareil (Debian arrêtée, sauvegarde, ext4 vérifié), boot et
   valeurs effectives revérifiées, avant d'installer quoi que ce
   soit dans l'invité.
2. Débit du canal : tu proposes le flux waypipe sur le canal
   UmlBackend existant ou un pipe relayé. Avant l'intégration
   complète, mesure le débit brut du canal retenu dans les deux sens
   (flux d'au moins 10 Mio chronométré, sorties brutes). Une image
   pleine 1440×3120 fait ~18 Mio avant régions abîmées : si le canal
   plafonne, on veut le savoir avant S1, pas pendant S2. Si le débit
   est insuffisant, rapporte l'inventaire des replis (vsock dans la
   config K3, TCP passt authentifié) avant de choisir.
3. Provenance waypipe : source exacte, version 0.11.3 épinglée,
   comment les deux binaires sont reconstruits (CI ou script dans le
   dépôt), licences. Aucun binaire opaque commité sans recette.
4. Authentification : documente comment le flux retenu empêche une
   autre app Android de s'y connecter (socket privée de l'app,
   permissions du canal superviseur), preuve par les chemins et
   modes rapportés.

ENSUITE S1 PUIS S2, dans le périmètre déjà autorisé : branche
feat/debai-direct-spike, graphique éteint par défaut, noyau K3-4
inchangé, gardes PRoot revérifiées, compilation des deux variantes
après chaque modification partagée, aucune fusion ni publication.
Rapport S1 avant S2 si la preuve échoue ; sinon enchaîne et rapporte
S1+S2 avec mesures brutes et écarts aux seuils.
```
