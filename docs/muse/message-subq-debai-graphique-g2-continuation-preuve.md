```text
SubQ, continuation G2 DebAI Direct, état vérifié par Muse sur
GitHub : branche feat/debai-direct-spike à 14b13fb2,
docs/WAYLAND-G2-PROGRESS.md relu. Agent invité et pool zéro-copie
sur fd RAM reconnus ; présentation fenêtre et MATCH hash non
encore prouvés sur l'appareil. Aucun travail dans Ruraam-UML
durant ce lot.

Priorité absolue : première fenêtre fonctionnelle de bout en bout
sur le S24+. Câbler la sortie de l'agent vers debai-wl et les
entrées clavier/tactile/souris du compositeur Android vers
l'agent. Dès que foot affiche et accepte la saisie via debai-wl,
conserver une capture, les journaux bruts et un commit
intermédiaire identifiable avant de poursuivre.

Gardes de Rom :
- Aucune dépendance à Waypipe dans le chemin graphique debai-wl,
  aucun repli silencieux ; Waypipe uniquement témoin de
  comparaison.
- Fonctionnement vérifié avec les réglages Android d'origine,
  notamment la surveillance des processus fantômes ; documenter
  toute dépendance à une modification Android, ne pas modifier
  les réglages de l'appareil de Rom sans son accord.
- Régions réellement modifiées, réutilisation des slots,
  synchronisation, libération des buffers et absence de copies
  intégrales inutiles vérifiés ; aucun polling actif permanent
  lorsque l'image est immobile.
- Latence du transport, latence de composition et latence réelle
  entrée→affichage distinguées ; jamais d'extrapolation des FPS
  depuis le débit brut G1.
- Mutualisation du compositeur et des entrées avec DebAI
  Launcher préservée.

Ensuite : application GTK, rotation/redimensionnement,
arrière-plan/reprise, écran éteint/rallumé, fermeture/réouverture
sans redémarrer Debian, deux clients si possible, arrêt propre
fenêtre ouverte, gardes PRoot/OpenCode avant/après, mesures
comparatives Waypipe aux seuils déjà définis avec copies comptées
par type y compris l'ingestion agent→slot, rapport G2 complet et
verdict Go/No-Go G3 proposé. Décision à Rom.
Aucun G3/GPU/Vulkan/DMA-BUF/audio, K3-4 intact, K5 expérimental,
graphique éteint par défaut, terminal lot 1 non régressé, aucune
fusion ni publication sans l'accord de Rom. Si le budget de
contexte devient insuffisant, sauvegarder immédiatement le
dernier jalon fonctionnel et documenter précisément la reprise ;
jamais de preuve partielle présentée comme complète.

Objectif G2 : première application Wayland fonctionnelle de bout
en bout via debai-wl sur le S24+, puis preuve matérielle et
mesures comparatives sérieuses.
```
