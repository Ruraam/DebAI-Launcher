# Héliotrope — plan de portage APK, 2026-12-29

Source : Widgets/Games/99-heliotrope.owl (main), jeu widget Omalauncher fait par DeepSeek, vague 6 / 8095 points prouvés sur S24+. Limite widget : rendu CPU, pas de GPU.

Objectif : APK Android autonome, rendu GPU, même gameplay et équilibrage.

Choix techniques :
- Kotlin, une Activity, SurfaceView + OpenGL ES 2.0 (ou Canvas GPU si suffisant après mesure), zéro moteur, zéro dépendance lourde.
- Logique de jeu portée telle quelle : fleurs, ombres, vagues, combos, éclats, score persistant.
- Rendu : île facettée en triangles, fleurs cristallines, rayon lumineux additif, particules, bloom léger optionnel mesuré.
- Tactile : un doigt, rayon de soleil, relâcher = temps figé, comme le widget.
- Cibles : 60 fps soutenus S24+, 120 opportuniste, APK léger, signature permanente, installation par-dessus.
- Dépôt : nouveau dépôt Ruraam/Heliotrope ou dossier dédié, documents et code sur GitHub dès la production.

Lots :
1. Squelette APK + boucle de jeu + île statique GPU, mesure fps.
2. Portage logique complète + tactile + HUD.
3. Effets GPU mesurés (particules, bloom), équilibrage inchangé sauf preuve.
4. Qualification S24+, release GitHub APK + SHA-256.

Exécutant à désigner par Rom. Aucun lancement sans son GO par lot.

## Idées en réserve, après jeu complet fidèle au widget
- Particules et bloom GPU : pollen doré dans le rayon, éclats à l'éclosion.
- Ombres qui se dissolvent en fumée violette sous le rayon.
- Saisons/biomes par vague : nuit, aube, crépuscule, hiver cristallin.
- Fleurs spéciales : fleur-lune qui gèle les ombres, fleur-soleil en zone.
- Score persistant, meilleur score, classement local.
- Musique générative synthétisée, notes cristallines à l'éclosion, combo = gamme.
- Mode zen sans ombres.
