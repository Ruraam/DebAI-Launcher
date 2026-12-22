# G2 · conditions d'entrée

État des trois conditions posées par Rom avant le prototype images de G2. Complète le rapport
[docs/WAYLAND-G1.md](WAYLAND-G1.md), qui reste gelé. Rien n'est fusionné ni publié.

## 1. Arrêt propre

**Constat G1** : le dernier arrêt observé pendant G1 finissait en
`shutdown: NOT verified (ext4=Ext4State(valid=true, needsRecovery=false) exit=0 acknowledged=false)`,
suivi de l'écran de reprise au démarrage suivant.

**Cause prouvée** : le `quit` du superviseur a un délai de 6 s dans `DirectBoot.shutdown()`, mais un
job superviseur long encore en cours (le benchmark d'envoi de 10 MiB, débit montant
0,11-0,13 MiB/s, soit 77 s) ne pouvait pas être drainé à temps. Le `quit` n'a donc pas été accusé,
le marqueur `UML_SUPERVISOR_REAPED` n'a pas été émis, et le bilan a conclu « non propre » alors que
le noyau invité avait déjà drainé les tâches, synchronisé et remonté le disque en lecture seule
(`UML_TASKS_DRAINED`, `UML_READ_ONLY`, sortie UML 0, ext4 propre).

**Preuve de l'arrêt normal** (VM fraîchement démarrée, aucun job en cours, bouton
`[ Arrêter Debian proprement ]`) :

```
stop requested
supervisor stop acknowledged
UML_SUPERVISOR_REAPED
UML_TASKS_DRAINED
UML_READ_ONLY
shutdown: verified clean (ext4 clean, exit 0)
```

Durée de l'arrêt : ~1 s (03:25:14,5 → 03:25:15,5), ext4 propre, aucune reprise au démarrage suivant.

**Correction** : le critère de propreté repose désormais sur la preuve de PID 1, pas sur
l'accusé de réception du superviseur. `uml-shutdown.pl` tourne en PID 1, tue et reap toutes les
tâches utilisateur (superviseur compris), synchronise puis remonte `/` en lecture seule avant
`poweroff` : `UML_TASKS_DRAINED` + `UML_READ_ONLY` + ext4 propre + sortie 0 est plus fort que
l'attente du superviseur. L'accusé reste journalisé à titre diagnostique.

## 2. Disparition du backend VirtIO

- Détection rapide : le délai d'un `SEND` passe de 10 s à **1 s** (`DEBWL_TIMEOUT HZ`) ; après
  le premier dépassement le pilote se marque en échec et rend immédiatement `-ENODEV`, de même
  qu'une file cassée (`virtqueue_is_broken`). Mesure backend tué (`kill -9`), test invité :
  `stats slots=1 sends=24 completions=0 timeouts=23 bytes=0` ; l'invité reste vivant
  (créations, quotas, mmap invalides continuent de répondre).
- Sorties brutes relues dans l'invité (`cat /mnt/host/death.log`, backend tué sur
  noyau K5 final, test 4096/2) : `fuzz survivors send FAIL got=-19 want=0` et
  `fuzz stats slots=1 sends=1 completions=0 timeouts=1 bytes=0`. Un seul envoi a
  attendu son délai d'une seconde sur toute la séquence de fuzz : les milliers
  d'envois suivants ont échoué immédiatement.
- Codes d'erreur, un seul nom par cas : le premier envoi rend `-ETIMEDOUT` (`-110`) après 1 s ;
  les suivants rendent `-ENODEV` (`-19`, « no such device »), jamais `-ENXIO` (`-6`,
  « no such device or address »). `-ENXIO` n'est produit par aucun chemin `debai-wl` : code,
  test et documentation doivent dire `-ENODEV`/`-ETIMEDOUT` seulement.
- Opérations en attente : le `SEND` bloqué rend `-ETIMEDOUT` via la completion du virtqueue,
  sans blocage définitif ; les slots restent libérables par `close`/`munmap`.
- Libération des ressources : pages de slots libérées à `release` (prouvé en G1 : quota,
  1 000 cycles, `MemFree` stable), socket backend supprimé par le moniteur de sortie de
  `DirectVhost`.
- Politique de reconnexion : **aucune reconnexion automatique** (le noyau ne peut pas relier
  une nouvelle instance vhost-user au périphérique déjà créé). La perte du backend est
  journalisée (`vhost: exited code=…; transport lost until the VM restarts`) ; Debian continue
  de tourner (terminal, disque, passt), seule la prestation `debai-wl` est perdue jusqu'au
  redémarrage de la VM. Le noyau UML émet un avertissement connu à
  `arch/um/drivers/virtio_uml.c:830` (`vu_interrupt`) mais ne panique pas.
- Une panne graphique ne tue pas Debian : le mode graphique de G1 passe par waypipe sur
  passt/TCP et le transport `debai-wl` est indépendant ; l'un peut mourir sans l'autre.

## 3. Gardes, provenance, variantes

- PRoot/OpenCode : la session de travail elle-même est la garde - cet agent tourne dans le
  Debian proot du Launcher (`uname` : noyau Android `6.1.157-android14-11`), le terminal du
  lot 1 est intact, et les changements Direct ne touchent que la saveur `direct`, le correctif
  noyau K5 et la documentation. Rien n'a été fusionné, l'installation du Launcher redémarre sur
  PRoot sans perdre son disque.
- Provenance matérielle corrigée : Samsung SM-S926B (S24+), **Android 16 (SDK 36)**, noyau
  `6.1.157-android14-11` (le nom du noyau dit « android14 », pas l'OS), correctif de sécurité
  2026-07-05.
- Les trois variantes compilent : `assembleFossDebug`, `assemblePlayDebug`,
  `assembleDirectDebug` (BUILD SUCCESSFUL).
- Graphique éteint par défaut : `prefs.getBoolean(GRAPHICS, false)` dans `DirectRuntime` ; une
  préférence déjà activée sur une installation reste possible et se désactive dans
  `[ Réglages ]`.
- Terminal du lot 1 non régressé : la session proot/OpenCode ci-dessus tourne toujours.
- Taille de page invitée : **16 KiB** (`DEBAI_WL created id=0 size=16384 page=16384` pour une
  demande de 4 KiB) ; les tests et le calcul de `sg_count` en tiennent compte.
- `WebSocketConnectTest.fallsBackQuickly` échoue aussi sur la version de référence
  (worktree séparé sur `1819bd65`, même proot) : `SocketTimeoutException` à
  `WebSocketConnectTest.kt:17`, comme sur la branche courante. Régression exclue formellement ;
  la CI reste la référence pour ce test.
