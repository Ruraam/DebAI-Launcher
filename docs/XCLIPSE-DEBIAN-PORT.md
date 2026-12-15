# Chantier X — Portage Ruraam-Xclipse vers Debian 13 ARM64

> Statut : **PLANNED — chantier indépendant**, explicitement **hors du
> périmètre fonctionnel de la Phase 1** (ajouté à la roadmap sur demande,
> ne bloque ni n'élargit la Phase 1). Source auditée :
> `Ruraam/Ruraam-Xclipse` @ `f8d3f4a6cfa633006e48e86446ae14f9a24b1452`
> (2026-12-14), clonée en référence sous `references/ruraam-xclipse/`
> (non modifiée). Le bundle Arch validé sur Galaxy S24+ (SM-S926B,
> Exynos 2400 / Xclipse 940 `0x144d:0x73a0`) sous Omalauncher/Arch PRoot
> est la référence fonctionnelle — **ses binaires ne sont pas réutilisables
> sous Debian 13** (voir §2).

## 1. Ce que fournit Ruraam-Xclipse (état amont vérifié)

Un dépôt de **sources et de scripts reproductibles, sans aucun binaire**
(README l.16-17), qui reconstruit la couche graphique validée :

| Composant | Pin amont | Rôle |
|---|---|---|
| RADV-for-Xclipse (JimVulkan `radv-xclipse`, MIT) | `cc87fdf71267dd0acc3b470920a6566a1a46f0be` | Driver Vulkan Xclipse 940 via `/dev/dri/renderD128` (amdgpu) |
| Patch WSI (`patches/wsi/`, version recount-fixée `561da398…`) | sur RADV ci-dessus | Swapchain `wl_shm` : saute le sémaphore dma-buf implicite qui faisait échouer la présentation (`VK_ERROR_FEATURE_NOT_PRESENT`) faute de `zwp_linux_dmabuf_v1`/`wl_drm` côté compositeur |
| Mesa 27.0.0-devel (Zink/Kopper) | `f390577db1be8de4f694254f558a8ec6a48ab38e` | EGL/GLES/OpenGL via Zink par-dessus le même ICD RADV |
| Patches Zink (`patches/zink/0001` intermédiaire, `0002-…functional`) | sur Mesa ci-dessus | Repli render-node gated identity-checked (`AMDGPU_INFO_DEVICE_ID == 0x73a0`, uevent `samsung,xclipse-940`, char 226:≥128) + enregistrement des formats `wl_shm` réellement annoncés — sinon zéro config EGL survivante |
| Intégration Omalauncher (PR #525 draft, base exacte `f63c532…`) | `integration/omalauncher/` | Diff graphique minimal : `GpuKind.XCLIPSE`, détection, staging, env par processus, écran settings, assets (`.so` exclus, à fournir par le mainteneur) |

Résultats validés sur le S24+ de référence (README l.34-42) : Vulkan 1.4
(apiVersion `1.4.368`), GLES 3.2, OpenGL 4.6 Core via Zink, EGL 1.5,
présentation Wayland native `wl_shm` dans le compositeur du launcher,
comparaisons pixel bit-exactes contre références CPU. Limites connues
documentées amont : pas de DMA-BUF, resize effectif non validé, fluidité
de présentation non validée (cadence frame-callbacks irrégulière —
voir `docs/PRESENTATION-WAYLAND.md` amont), vkmark défaut en échec
(mailbox + `B8G8R8A8_SRGB`, workaround `-p fifo`).

**Distinction importante** : ce bundle Zink Xclipse (Mesa 27.0.0-devel,
préfixe isolé) est **séparé** du bundle `mesa-zink.tar.xz` (Mesa 26.2.4)
que le launcher livre déjà pour Mali/Adreno. Les deux peuvent coexister :
sélection par processus, jamais d'écrasement du Mesa système
(README l.125-129, staging `stage-runtime.sh`).

## 2. Le problème glibc — pourquoi reconstruire

- Le `libgallium` validé exige **GLIBC_2.43** (« satisfied, with zero
  margin, by the validated rootfs », README l.81-82 ; BUILD.md l.46-47) :
  c'est la glibc du rootfs Arch actuel.
- Debian 13 trixie livre **glibc 2.41** (vérifié dans l'index :
  `locales 2.41-12+deb13u5`). Un binaire lié contre GLIBC_2.43 **ne se
  chargera pas** sous Debian 13 — pas un risque, une impossibilité.
- Le portage consiste donc à **reconstruire les deux bundles contre un
  sysroot glibc ≤ 2.41** (Debian 13 arm64 natif, ou Ubuntu 24.04 arm64
  glibc 2.39 — l'essentiel est que le symbole max requis soit ≤ 2.41),
  avec les mêmes pins et les mêmes patches, puis les mêmes probes.
  Les scripts amont écrivent leurs propres `SHA256SUMS` : chaque build
  est vérifié contre son manifeste, pas contre les hashes historiques
  (BUILD.md l.25-33, assumé amont).

## 3. Modes d'exécution à conserver (OFF / DIRECT / GLVND)

Sélection **par processus**, par environnement uniquement
(`runtime/env.sh`, `RURAAM_XCLIPSE_MODE=off|direct|glvnd`) :

| Mode | Mécanisme | Effet |
|---|---|---|
| OFF | ICD Vulkan seul (`VK_DRIVER_FILES` absolu) | Vulkan natif, GL/EGL du système (ou software) |
| DIRECT | + `LD_LIBRARY_PATH` vers le bundle Zink isolé, `MESA_LOADER_DRIVER_OVERRIDE=zink`, `RURAAM_EGL_WAYLAND_SHM_FIX=1`, `RURAAM_EGL_RENDER_NODE=/dev/dri/renderD128` | EGL/GLES/OpenGL du bundle, sans toucher `/usr/lib` |
| GLVND (v0.3 expérimentale) | Dispatcher GLVND système + vendor JSON du bundle (`50_ruraam.json`, `libEGL_mesa.so.0`) | Vendor Mesa injecté proprement, dispatcher système conservé |

Staging canonique réversible (toggle off = suppression du bundle,
jamais d'écriture dans `/usr`) :

- Zink DIRECT : `<rootfs>/usr/local/share/omalauncher/ruraam-zink/lib/…`
  (+ liens non versionnés `libEGL.so→libEGL.so.1`, `libGLESv2.so→.2`
  pour les consommateurs type glmark2) ;
- GLVND : `<rootfs>/usr/local/share/omalauncher/ruraam-glvnd/…` ;
- RADV : `/usr/local/lib64/libvulkan_radeon_xclipse.so` + ICD
  `/usr/local/share/vulkan/icd.d/radeon_xclipse_icd.aarch64.json`;
- préoccupation de coexistence : ces chemins `/usr/local` sont ceux que
  le launcher utilise déjà pour PanVK/Turnip — un seul pilote GPU actif
  à la fois (précédence Mali → Adreno → Xclipse dans `gpuKind()`).

## 4. Plan de portage Debian (étapes du chantier X)

| Étape | Travail | Dépend de |
|---|---|---|
| X1 | Reproduire les builds dans un sysroot Debian 13 arm64 (CI `ubuntu-24.04-arm` ne suffit pas pour prouver glibc 2.41 : construire **dans** un chroot/conteneur trixie arm64, ou valider a posteriori `objdump -T` → aucun symbole > GLIBC_2.41). Patches WSI (recount-fixée) et Zink 0002 appliqués aux mêmes pins | Phase 1 (rootfs + CI arm64 existent) |
| X2 | Valider les dépendances ELF contre les paquets Debian : `libSPIRV-Tools.so` (`spirv-tools`), `libdrm.so.2` (`libdrm2`), `libwayland-client.so.0`, `libelf`, `libxcb-*`, `libdisplay-info`, `libudev` — noms trixie à confirmer un par un (`stage-runtime.sh` refuse déjà un rootfs incomplet, garder ce gate) | X1 |
| X3 | Intégrer le diff graphique dans le fork : fichiers de PR #525 (`GpuDrivers.kt`, `Gpu.kt`, `Proot.kt` sysfs synthétique, `Shell.kt`, `Runtime.kt` `setZink()`, `LinuxScreen` toggle Zink, strings) **adaptés Debian** — `pacmanInstall` devient `aptInstall`, le gate « glibc ≥ 2.43 » devient « ≤ 2.41 et bundle Debian » ; `xclipseprobe.c` NDK (v0.3, détection DRM/Vulkan native) en évaluation séparée | Phase 4 (GPU Debian de base) |
| X4 | Fournir les assets dans l'APK (RADV `.so` + son `SHA256SUMS` lu par l'app, bundle Zink épinglé en code, textes de licence Mesa complets) — le dépôt Xclipse ne publie **aucun binaire**, le fork construit et signe les siens | X1, X3 |
| X5 | Validation matérielle sur SM-S926B : reprendre les probes amont (`tests/{vulkan,gles,opengl}`, pixel-exact) sous le compositeur du fork, modes OFF/DIRECT/GLVND, toggles on/off, persistance après restart de session | X3, X4 |
| X6 | Non-régression Mali (PanVK) et Adreno (Turnip) sur leurs appareils : le diff amont affirme l'invariance par tests JVM, la matrice matérielle reste à faire (checklist PR #525 non cochée) | X5 |

## 5. Compatibilité Mode Desktop (compositeurs imbriqués)

Le transport reste `wl_shm` dans les deux modes, mais la chaîne change :

- *Mode Launcher* : app → (RADV/Zink Xclipse) → `wl_shm` → compositeur Kotlin.
- *Mode Desktop* : app → compositeur imbriqué (Weston/Sway…) → `wl_shm`
  → compositeur Kotlin. Le compositeur imbriqué devient lui-même un
  client EGL/Vulkan : il doit recevoir l'environnement du mode choisi
  (DIRECT ou GLVND), et ses propres buffers restent `wl_shm` vers
  l'extérieur.
- Les patches WSI/EGL sont **agnostiques du serveur** tant que celui-ci
  n'annonce que `wl_shm` : un compositeur imbriqué qui annoncerait
  `zwp_linux_dmabuf_v1` rouvrirait le chemin dma-buf que les patches
  contournent — à revalider explicitement (X5bis, avec le chantier
  Desktop de `docs/DESKTOP-MODE.md`, post-Phase 5).

## 6. Risques et gates

| Risque | Mitigation |
|---|---|
| Symboles GLIBC_2.43 résiduels après rebuild | Gate `objdump -T` ≤ 2.41 en X1, refus d'activation sinon (le code amont gate déjà sur la présence glibc requise) |
| Dérive des pins (RADV/Mesa) pendant le portage | Pins exacts §1 ; `verify-patches.sh` amont rejoué |
| Régression Mali/Adreno par le diff Gpu | Précedence et chemins inchangés, tests JVM amont adaptés + X6 matériel |
| Bundle écrasant le Mesa système Debian | Staging isolé `/usr/local/...` + env par processus uniquement (design amont conservé) |
| Licences | Mesa MIT + JimVulkan MIT + textes complets dans l'APK ; `spirv-tools` de préférence installé depuis Debian (Apache-2.0) plutôt que bundlé |

**Gate du chantier X** : il démarre après la validation GPU Debian de
base (Phase 4, T-27…T-29) et ne bloque aucune phase 1→5.
