# Third-party components

Preserve upstream copyright, license and notice files when distributing this project.

| Component | Location/source | Role |
| --- | --- | --- |
| SDL2 | `external/SDL`, RotatingArtDev/SDL | Android rendering/input host |
| FNA3D | `external/FNA3D`, RotatingArtDev/FNA3D | Android graphics backend |
| Theorafile | [FNA-XNA/Theorafile](https://github.com/FNA-XNA/Theorafile), Android arm64 [binary from RotatingartLauncher](https://github.com/FireworkSky/RotatingartLauncher/blob/c51587113615f5ff7032c954aad87aef9b7aadfa/app/src/main/jniLibs/arm64-v8a/libtheorafile.so) | FNA video decoding |
| Theorafile for the ARMv7 native build | [FNA-XNA/Theorafile at 70fef0f](https://github.com/FNA-XNA/Theorafile/tree/70fef0f8f38727da61039a23c7003f481f583e1c/licenses) | Theorafile (zlib) and its bundled Ogg, Vorbis and Theora codecs (BSD) |
| FAudio | `external/FAudio`, RotatingArtDev/FAudio | Android audio backend |
| Mesa Turnip | Mesa 26.3.1, [ARM64 KGSL build](https://github.com/nihui/mesa-turnip-android-driver/releases/tag/26.3.1), SHA-256 `51359de97f41ef18d6c137a99e26b059cd115e45ee35f09030fa9c20af3bef8f` | Experimental Adreno Vulkan driver, MIT license in assets/turnip/mesa-license.txt |
| Adreno Tools and liblinkernsbypass | bylaws/libadrenotools 8fae8ce and its pinned dependency | Android GPU driver selection, BSD-2-Clause in assets/turnip/adrenotools-license.txt |
| dotnethost | `android/native/dotnethost` | hostfxr adapter |
| .NET runtime | `android/app/src/main/assets/runtime/dotnet.tar.xz`, version 10.0.4 | Android arm64 CoreCLR |
| .NET 11 runtime | Microsoft.NETCore.App.Runtime.android-arm64 and android-arm 11.0.0 (NuGet) | Android CoreCLR, includes package license and notices |
| MonoMod and Mono.Cecil | `external/monomod` | Prebuilt Android runtime patch dependencies |
| Apache Commons Compress | Gradle version catalog | Archive reading and validation |
| XZ for Java | Gradle version catalog | Runtime archive extraction |
| AndroidX WebKit | Gradle version catalog | Offline asset hosting and origin-scoped WebView messaging; Apache 2.0 |
| SteamKit2 3.5.0 | [SteamRE/SteamKit](https://github.com/SteamRE/SteamKit/tree/3.5.0), NuGet | Managed Steam authentication and content transport; LGPL-2.1-only; unmodified dynamically loaded assembly |
| System.IO.Hashing | NuGet, .NET runtime libraries | GOG resource ZIP CRC verification; MIT |
| Arm ASTC Encoder 5.7.1 | [Arm](https://github.com/ARM-software/astc-encoder/tree/0affb51aaf0e0de3a8b038fa32487d59754a1eed) | Optional GLES texture memory saving. Apache-2.0 license ships in the APK at `assets/licenses/astcenc.txt`. |
| protobuf-net / ZstdSharp.Port | SteamKit2 NuGet dependencies | Steam protocol serialization / content decompression; upstream package licenses apply |
| React / React DOM | `ui/launcher/package-lock.json` | Web UI rendering; MIT |
| Pixelarticons 2.4.2 | [Gerrit Halfmann / Pixelarticons](https://github.com/halfmage/pixelarticons/tree/c9ecc2da61afde85dbe539025e3d931c6152ad75) | Selected pixel icons adapted for game menus and the default touch layout. The SVG groups identify their upstream icons with `data-pixelarticons`. The MIT notice ships in `assets/ui/pixelarticons-license.txt`. |
| 16x16 RPG items | [Jetrel on OpenGameArt](https://opengameart.org/content/16x16-rpg-items) | Equipment placeholders and crafting categories in the default inventory. Selected tiles were cropped and converted to SVG paths. [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/). |
| Motion | `ui/launcher/package-lock.json` | Web interaction and animation; MIT |
| Radix UI | `ui/launcher/package-lock.json` | Accessible Web controls; MIT |
| Animate UI 2.4.5 | [Animate UI](https://animate-ui.com/docs), `ui/launcher/public/animate-ui-license.txt` | Animated Web primitives; MIT + Commons Clause |
| LiquidGlass (`@shayxo.dev/liquidglass`) | [shayann07/liquidglass](https://github.com/shayann07/liquidglass), `ui/launcher/src/vendor/liquidglass/LICENSE` & `NOTICE` | `<liquid-glass>` web component, measured iOS 26/27 refraction optics, and Calm press physics; Apache-2.0 |
| Inspira UI LiquidGlass | [Upstream source](https://github.com/unovue/inspira-ui/blob/main/app/components/inspira/ui/liquid-glass/LiquidGlass.vue), `ui/launcher/public/inspira-ui-license.txt` | Legacy SVG backdrop-refraction notice retained with the Web assets; MIT |
| RAL control layouts | [RAL-ControlPacks](https://github.com/RotatingArtDev/RAL-ControlPacks/tree/6d3979f1bb426867c7d669c73bb307625426b5ee), Calamity layout by 阳光下 | Starter control preset. MIT license included in `assets/licenses/ral-control-packs.txt`. |
| Lucide icons | [Lucide](https://lucide.dev), `ui/launcher/public/lucide-license.txt` | Menu, LayoutTemplate, Cog and Settings from Animate UI's official icon registry, Wallpaper from Lucide; ISC/MIT |
| Terraria icon | Windows Steam release, `Terraria.exe` icon resource; `ui/launcher/public/terraria.png` | Terraria identification in the launcher UI; artwork by Re-Logic |
| LZ4 1.10.0 | [LZ4](https://github.com/lz4/lz4) | UnityFS block decompression in the optional Android converter; BSD-2-Clause |
| vgmstream, libogg, libvorbis | [vgmstream](https://github.com/vgmstream/vgmstream), [Xiph.Org](https://www.xiph.org/) | FSB5 Vorbis decoding in the optional Android converter |
| tModLoader | [tModLoader/tModLoader](https://github.com/tModLoader/tModLoader), Copyright 2019 tModLoader Team | Runtime-patched user-imported game loader (MIT license ships in `assets/licenses/tmodloader-license.txt`) |

The optional ARM64 SDL2 backend uses the SDL2 Android bindings (adapted for the Pocket game activity), SDL2, FAudio and FNA3D from [RotatingartLauncher v2.2.1](https://github.com/RotatingArtDev/RotatingartLauncher/tree/c51587113615f5ff7032c954aad87aef9b7aadfa/app/src/main). The SHA-256 digests of the bundled upstream binaries are `9423ae526fc79cd624a5c014db300dd4e71bd9bba5721ce65c67ba52a62ece38` (SDL2), `38af1cad3907c91f440a9c66819b30c8ed1d3c86ee62e297f0223cf51c247851` (FAudio), and `8ab3bf539ad686d28c56e560b4f870ba8f09bbcb84c8fcd10a9d03de6bec9674` (FNA3D).

The Animate UI launcher workspace consumes the official `@animate-ui/react` package.
Its copyright and full MIT + Commons Clause notice accompany the built Web assets
as `animate-ui-license.txt`. The components are integrated into the launcher UI;
they are not offered as a standalone component bundle. Gradle embeds these built
assets and accompanying notices into the Android application under `assets/ui`.

Android MonoMod binaries were already present in this checkout's previous launcher output and were preserved during restructuring. Their original source is RotatingArtLauncher's MonoMod archive (`sha256:690aa28beee8a877d40af5d344f13e8c5d3b1e3fe1737027418058db68018c7c`). The launcher prioritizes these Android detour libraries over desktop versions shipped in an imported game. Record any future replacement source and digest here.

The APK includes the unmodified [tModLoader 2026.09.3.1 release ZIP](https://github.com/tModLoader/tModLoader/releases/tag/v2026.09.3.1), including its managed FNA dependencies. Vanilla Terraria resources are supplied separately.

tML-specific patches from the user-supplied `D:\RotatingartLauncher\patches` are adapted in the external [tML-Pocket-Patches](https://github.com/FireworkSky/tML-Pocket-Patches) project: touch input, fullscreen presentation, render scale, frame pacing, FPS measurement, console compatibility and integrated hosting. The upstream GPL-3.0 text is retained in that repository and distributed in the APK as `launcher/RotatingartLauncher-LICENSE.txt`. See its README for versions, changes and exclusions. The launcher build applies its frame cap changes from [external/game-frame-rate.patch](external/game-frame-rate.patch).

MobileJoystick, by **yu**, was supplied from the user's `Terraria/tModLoader/ModSources/MobileJoystick` directory. The adapted source, localization and texture metadata live in `managed/MobileLauncher.Gameplay`. The Android converter generates UI textures from the installed Terraria APK. The supplied source retains its original asset notices and has no separate license file. The launcher editors follow the editing workflow and control schema in RotatingartLauncher and use the launcher's existing React components.

The layout editor backdrop uses the Terraria screenshot from `UIGenerator/Content/Background/Idle.png` in [UIGenerator](https://github.com/NotLe0n/UIGenerator) by NotLe0n. The upstream project's MIT notice ships as `uigenerator-license.txt`. Terraria imagery belongs to its respective rights holders.
