# DebAI — Go G1 : preuve de transport VirtIO UML mémoire partagée

Message préparé par Muse le 2026-12-21, après rapport G0 conforme (branche `feat/debai-direct-spike` à `7c8d7c31`) et arbitrages de Rom transmis via ChatGPT.
Décisions embarquées : backend Rust privilégié sous réserve de compatibilité Bionic prouvée, buffers dédiés alloués par le pilote plutôt qu'épinglage de pages utilisateur, branche noyau expérimentale K5 depuis K3-4.

---

```text
SubQ, G0 validé par Rom, feu vert pour G1 : preuve de transport mesurée, rien de plus. Pas de G2 sans rapport G1 et validation de Rom.

Arbitrages de Rom, qui font foi :

1. Périphérique : nom debai-wl, interface invitée /dev/debai-wl. Identifiant VirtIO expérimental documenté, après vérification des identifiants officiellement attribués ; ne pas revendiquer un identifiant officiel ni créer de collision avec un périphérique standard.

2. Noyau : branche expérimentale K5 créée depuis K3-4 pour CONFIG_VIRTIO_UML et les modifications strictement nécessaires au périphérique. K3-4 reste intact, référence stable. Pas de DRM, DMA-BUF, VirtIO-GPU, audio ni modification du mode SECCOMP dans G1. Diff de config rapporté symbole par symbole, taille du noyau mesurée, pas estimée.

3. Backend : privilégier Rust pour la sécurité mémoire si sa compatibilité Android/Bionic est confirmée par build et exécution réels. Étudier rust-vmm/vhost, vhost-user-backend, vm-memory, virtio-queue : portabilité Bionic, dépendances, licences, taille, performances, avant de choisir. Revérifier la licence de libvhost-user : LGPL-2.1 annoncée, des fichiers upstream QEMU indiquent GPL-2.0-or-later ; rapporter la licence réelle par fichier. Préserver la licence MIT du code applicatif DebAI, respecter les licences des composants réutilisés et du noyau Linux. Backend natif séparé, mutualisé entre Direct et Launcher, aucune duplication du compositeur, coexistence et compilation des deux variantes vérifiées après chaque modification partagée.

4. Première preuve : SHM CPU uniquement, aucun import AHardwareBuffer ni accélération GPU en G1. Prouver l'accès aux mêmes pages mémoire depuis UML et Android, dans les deux sens, sans copie de transport : motif écrit côté invité, hash identique lu côté Android, et inverse. Privilégier des buffers dédiés, bornés et alloués par le pilote plutôt que l'épinglage arbitraire de pages utilisateur. Démontrer libération des ressources et révocation des slots après fermeture, crash du backend et arrêt de Debian. Distinguer les notifications virtqueue côté hôte des eventfd éventuellement exposés à l'agent invité.

5. Performances : débit mémoire partagée dans les deux sens, latence aller-retour sur 10 000 échantillons avec médiane, p95, p99 et maximum, CPU, RAM et chauffe, plusieurs tailles de buffers. Comparaison à Waypipe/TCP 57,14 Mio/s et à un memcpy natif Android pour isoler le coût propre du transport UML. Ne pas confondre débit de notification, débit de lecture et débit des données effectivement produites et consommées. Pour les futures mesures graphiques : distinguer 600 images minimales d'un vrai test continu 60 FPS, soit 3 600 images sur 60 secondes.

6. Sécurité : validation stricte des descripteurs, offsets, tailles et calculs arithmétiques, gestion des crashs, quotas mémoire, fuzzing du protocole, barrières mémoire ARM64, cycle de vie des buffers. Un processus séparé sous le même UID Android ne constitue pas à lui seul une frontière de sécurité complète : documenter les garanties effectives. Aucune exposition réseau, aucun affaiblissement de l'isolation Android, clients malformés couverts par tests.

7. Produit final, pour situer sans élargir : infrastructure commune Direct et Launcher, Waypipe exclusivement référence de benchmark, architecture graphique locale performante, standard autant que possible, sans PRoot, sans root Android, sans hyperviseur matériel.

Gardes inchangées : sessions PRoot/OpenCode de Rom intouchables, launcher redémarre sur PRoot, UML sur demande explicite, aucune installation sur l'appareil sans autorisation séparée de Rom, aucune fusion sans sa validation.

Rapport G1 attendu : branche K5 et diff de config mesuré, choix backend avec étude Rust/Bionic et licences vérifiées, preuve mêmes pages dans les deux sens avec sorties brutes, révocation et crash démontrés, mesures complètes face à waypipe et memcpy natif, limites restantes, recommandation argumentée pour ou contre G2 sans la commencer.
```
