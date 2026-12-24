```text
Rapport matériel DebAI Direct lu : étape 1 coexistence verte, étape 9
gardes vertes (sessions PRoot/OpenCode vivantes, uml.xml onDemand=false
cleanStop=true, disque uml-probe du launcher intact), étape 2 rouge
sur le faux négatif ci-dessous, étapes 4 à 8 non exécutées. Diagnostic
partagé. Rom autorise le correctif borné, la nouvelle APK CI,
l'installation par-dessus avec disque conservé et la reprise de la
checklist à l'étape 2.

CE QUI EST PROUVÉ VERT PAR LE JOURNAL DE ROM
- Disque signé provisionné et installé dans
  dev.debailauncher.direct/files/direct/uml, ext4 propre.
- boot requested mem=4096M cpus=4 seccomp=on kernel=K3-4, ligne noyau
  mem=4096M ncpus=4 seccomp=on.
- Console noyau : « Userspace mode: SECCOMP », Linux
  7.2.0-rc4-g32e5e10b81d8-dirty aarch64.
- Invité : DIRECT_CPUS 4, DIRECT_RAM_MIB 4064, DIRECT_UNAME correct.
- Après refus : supervisor stop acknowledged, UML_SUPERVISOR_REAPED,
  UML_TASKS_DRAINED, UML_READ_ONLY, shutdown verified clean
  (ext4 clean, exit 0). Le disque est sain, ne le réinitialise pas.

LE DÉFAUT
- guest: DIRECT_MODE (vide), puis boot failed: Effective userspace
  mode 'null', not SECCOMP (DirectBoot.checkEffective).
- Cause : checkEffective lit le mode par `dmesg` dans l'invité, qui ne
  rend rien sur l'appareil, alors que la console noyau côté hôte a
  déjà émis « Userspace mode: SECCOMP » et que le lecteur de console
  l'a dans seenLines. La garde refuse un boot pourtant conforme.

CORRECTIF DEMANDÉ, PÉRIMÈTRE STRICT
1. Source du mode effectif : la ligne « Userspace mode: ... » émise
   par le noyau sur la console et capturée côté hôte (seenLines),
   pas `dmesg` dans l'invité. La sonde invitée peut rester en
   contre-épreuve journalisée, mais son absence ne doit plus refuser
   un boot que la console prouve en SECCOMP. Journalise aussi `id`
   et le code de sortie de `dmesg` dans l'invité, pour savoir pourquoi
   il ne rend rien, sans en faire une condition du boot.
2. Fail-closed conservé : si la console annonce PTRACE, ou si aucune
   source ne prouve SECCOMP, refus avec un message qui distingue
   « mode dégradé prouvé » de « mode non prouvé ». Jamais de repli
   silencieux.
3. Test de régression avec la sortie réelle capturée : DIRECT_MODE
   vide côté invité + « Userspace mode: SECCOMP » côté console =
   boot accepté ; console PTRACE = refusé ; aucune ligne = refusé
   « non prouvé ».
4. Défauts d'écran constatés au même passage : le bouton
   « Réinitialiser le disque » de l'écran d'erreur écrasé
   verticalement sur le bord droit, et la barre d'état visible avec
   le titre qui passe dessous. Corrige la rangée de boutons et les
   marges système de l'écran Direct.
5. CI distante verte, nouvel APK direct de référence par le même
   chemin CI et le même keystore debug persistant, taille, SHA-256,
   certificat et dump manifeste rapportés comme au complément.
   Installation par-dessus l'actuelle, disque Direct conservé tel
   quel : aucune réinitialisation, le superviseur et l'init déjà
   installés dans le disque doivent être retrouvés.

ENSUITE
Reprendre la checklist matérielle à l'étape 2 (premier boot jusqu'au
shell) sur le nouvel APK, dans l'ordre déjà autorisé, mêmes gardes
PRoot et arrêt immédiat si une garde casse. Rapport avec sorties
brutes. Aucune fusion, aucune publication, pas de spike bureau.
```
