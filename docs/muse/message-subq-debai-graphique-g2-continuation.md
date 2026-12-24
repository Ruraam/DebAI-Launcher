```text
SubQ, conditions d'entrée G2 lues et validées avec réserves par
Rom/Muse (branche feat/debai-direct-spike à 7b133eda vérifiée).
Continue G2 prototype images dans le périmètre déjà validé, après
vérification sur l'appareil du chemin -ENODEV avec l'APK/noyau
final de la CI 50964675605.

Réserves à intégrer dès l'implémentation :
- Compositeur consommant un wl_shm_pool sur le fd de la RAM
  invitée à l'offset du slot : prouver la traduction exacte
  adresse GPA invitée → offset dans le fichier mémoire hôte
  (deux notions distinctes dans VirtIO UML, ne pas les confondre),
  la contiguïté du buffer sur toute sa taille, sa durée de vie
  (pool libéré seulement après release Wayland et fin du slot),
  l'alignement sur les pages invitées de 16 KiB ; valider
  strictement GPA, taille et appartenance au slot avant tout
  mmap, aucun accès au-delà du buffer autorisé ; le fd de la RAM
  invitée ne doit jamais être exposé à une application, seulement
  au compositeur de l'app.
- Panne backend : après le premier échec, l'agent cesse d'envoyer
  (disjoncteur), surfaces gelées proprement ou fermées, Debian et
  terminal continuent ; pas de boucle de timeouts de 1 s.
- Arrêt propre : un job superviseur long ne doit pas affamer le
  quit ; annulation ou priorité du chemin d'arrêt documentée.
- Étiquette noyau honnête dans l'UI (K5 quand debai-wl est actif,
  pas K3-4), mode debai-wl sans démarrage de waypipe.
- Gardes PRoot/OpenCode revérifiées avant/après la campagne G2,
  pas seulement par la session en cours ; vérifier que
  WebSocketConnectTest.fallsBackQuickly échoue déjà sur la version
  de référence dans le même environnement, pour exclure
  formellement une régression.

Le reste du lot G2 validé est inchangé : agent Wayland Debian
sans Waypipe, applications standards, régions modifiées,
clavier/tactile/souris, foot puis app graphique, cycle de vie
Android, mesures et seuils déjà définis, aucun G3/GPU/Vulkan/
DMA-BUF/audio, aucune fusion ni publication sans l'accord de Rom.
```
