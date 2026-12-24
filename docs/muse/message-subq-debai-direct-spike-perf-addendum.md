```text
Addendum performance au spike Wayland DebAI Direct, exigence de Rom :
rapide, pas seulement pour des applications de bureau légères.
Le transport passt mesuré à 57,14 Mio/s couvre ~5 % de surface
abîmée à 60 img/s en 1440×3120 (image pleine 17,1 Mio). S1/S2
restent la base mesurée ; ensuite, dans le même spike, tester les
leviers ci-dessous un par un, mesure avant/après sur le même
protocole S2, sans changer le noyau K3-4 ni les gardes.

1. Mémoire partagée hostfs (test borné d'abord) : un fichier hostfs
   mappé MAP_SHARED côté invité est-il cohérent avec le même fichier
   mappé côté Android, écritures visibles sans fsync dans les deux
   sens ? Latence de visibilité et débit effectif mesurés. Si oui,
   les buffers wl_shm peuvent sortir du transport ; si non, preuve
   et on passe au levier suivant.
2. Compression waypipe : rebuild avec lz4 (et zstd si coût
   raisonnable), --threads pour paralléliser sur les 4 vCPU,
   waypipe bench à 57 Mio/s pour choisir. Ratio et coût CPU mesurés
   sur image texte et image photo, hôte et invité séparément.
3. Échelle de rendu : 0,5× et 0,75× mesurées (octets, latence,
   lisibilité), upscale côté compositeur. Réglage visible, jamais
   silencieux.
4. Transport : passt réglé (MTU, fenêtres TCP, Nagle), plafond
   remesuré ; inventaire vsock dans la config K3-4 et option
   --vsock de waypipe si applicable sans changement noyau.
5. Buffers wl_shm sur tmpfs : rapporter mount pour /run/user/0 et
   /tmp ; monter tmpfs si ce n'est pas le cas, gain mesuré.

Cibles du lot : défilement plein écran 60 img/s soutenues, latence
transport médiane < 20 ms, CPU et RAM dans les seuils S2. Pour la
vidéo plein écran, rapporter l'atteignable mesuré plutôt que
promettre. Chaque levier : gardé seulement si la mesure le justifie,
sinon écarté avec le chiffre. Rapport par levier, verdict Go/No-Go
de Rom à la fin.
```
