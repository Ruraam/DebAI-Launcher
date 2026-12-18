# Backend18 — mise et agents dans le runtime partagé

## Périmètre et audit

Référence installée et confirmée par le propriétaire [Backend17-fix](BACKEND17-FIX.md),
e4af969e. PRoot reste le moteur par défaut. Aucun changement de noyau.

| Point audité | PRoot | Sélection UML |
|---|---|---|
| AgentStore et Bootstrap | lit les shims avec NOFOLLOW_LINKS, le marqueur Hermes et la préférence du HOME Android, écrit les entrées desktop | même classe, inventaire dans le guest avec mise which, marqueur Hermes, préférence Android UML distincte |
| AgentsScreen et Runtime | trackedJob et mutex du store | LinuxCommands, file d'attente et verrou commun avec Apt, mise à jour par agent, inventaire après transaction |
| Paramètres et accueil | liste des programmes du rootfs Android | menu agents à la demande, choix du défaut et entrées du tiroir issues de l'inventaire invité |
| TerminalWindows | TerminalSession et environnement proot | sélection mémorisée à la création de fenêtre, BackendTerminalSession et PTY du superviseur partagé, mêmes commandes et arguments |
| Provisionnement | bwrap de substitution et configuration Codex sans sandbox ni daemon | ces contournements PRoot ne sont pas déployés dans UML |
| SystemUpdates | maintenance globale incluant mise | bilan APT et Debup indépendant, action de mise à jour de chaque agent dans le menu |
| VoiceSession et AgentLink | processus hôte et fichiers Android | pas de transport vocal UML. Ne pas utiliser le lien PRoot comme secours |

Les 21 entrées d'AGENTS restent la source de vérité. Claude Code, OpenCode,
Codex, Grok, GitHub Copilot, Crush, Cursor CLI, Antigravity, Pi, Hermes,
Oh My Pi, Ori, Muse Code, Kimi, Qwen Code, MiniMax Code, Kiro CLI, Kilo,
Devin CLI, Amp et Command Code. Les recettes npm, GitHub, HTTP et les
options de compilation ou de préversion restent attachées au catalogue.
Hermes conserve son installateur indépendant. La présence d'une recette
ne garantit ni la disponibilité ARM64 chez l'éditeur ni le fonctionnement
de la TUI.

## Maintenance et stockage

Le [programme d'installation officiel de mise](https://mise.jdx.dev/getting-started.html)
est téléchargé dans un fichier temporaire avant son exécution. Le HOME est
/root, les configurations et les données XDG restent dans l'ext4. Les shims
et ~/.local/bin sont prioritaires. Les outils npm utilisent npm. Node suit
node@lts lorsque Node ou npm manque. Les outils supplémentaires se gèrent
avec mise dans Ghostty. Les travaux du menu sont bornés par LinuxCommands.
Les outils déjà détectés n'entraînent pas d'installation à l'ouverture.

Le contrôle df estime l'espace libre avant installation. Les tailles réelles
varient selon les versions et les caches. En cas de manque d'espace,
arrêter UML et utiliser la croissance hors ligne existante sur autorisation.
Aucune croissance automatique. Après interruption, vérifier l'inventaire,
le système de fichiers et dpkg --audit avant de reprendre. Une installation
de paquet n'est pas une transaction de remplacement du disque.

## Mémoire du guest

Le gestionnaire Linux propose 256 Mio (défaut), 512 Mio, 1 Gio, 2 Gio ou
4 Gio de mémoire pour le guest UML, conservés dans les préférences `uml`.
Le choix n'est appliqué qu'au démarrage suivant, après un arrêt propre :
il est refusé pendant une session active. La taille par défaut du noyau
reste 256 Mio.

## Connexion et limites

Les clés API, jetons GitHub et profils restent dans leur environnement.
Aucune copie entre HOME. Ne pas enregistrer de codes, URL de connexion,
jetons ou contenus de session dans les rapports. Le collage manuel utilise
le terminal existant. Préférer un code appareil si le fournisseur le permet.
Le navigateur Android et les callbacks localhost de l'invité ne partagent
pas la même boucle locale. Aucun port public, aucune redirection implicite.
Les scripts d'édition OWL, fichiers Android, voix et intégrations graphiques
nécessitent des ponts distincts. Aucune validation d'authentification ou de
requête IA ne découle d'une commande --version.
