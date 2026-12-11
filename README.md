<div align="center">

<h1><img src="docs/branding/tml-pocket-launcher/current/readme-banner.svg" width="100%" alt="tML Pocket Launcher" /></h1>

**Play modded Terraria on Android.**

<img src="docs/branding/tml-pocket-launcher/current/pocket-launcher-192.png" width="80" height="80" alt="Launcher icon" />

[English](README.md) · [简体中文](README.zh-CN.md)

![Android 9+ · ARM64](https://img.shields.io/badge/Android-9%2B%20ARM64-375b49?style=flat-square&logo=android&logoColor=white)
![.NET 10 / 11](https://img.shields.io/badge/.NET-10%20%2F%2011-604982?style=flat-square&logo=dotnet&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-385776?style=flat-square&logo=jetpackcompose&logoColor=white)

[![GitHub Release](https://img.shields.io/github/v/release/FireworkSky/tML-Pocket-Launcher?style=flat-square&color=ac5437)](https://github.com/FireworkSky/tML-Pocket-Launcher/releases/latest)
[![GitHub Stars](https://img.shields.io/github/stars/FireworkSky/tML-Pocket-Launcher?style=flat-square&color=9a673d)](https://github.com/FireworkSky/tML-Pocket-Launcher/stargazers)
[![License](https://img.shields.io/badge/license-GPL--3.0--only-545465?style=flat-square)](LICENSE)
[![Join the Discord community](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fdiscord.com%2Fapi%2Fv10%2Finvites%2FEzChN5tDW%3Fwith_counts%3Dtrue&query=%24.approximate_member_count&label=Discord&suffix=%20members&logo=discord&logoColor=white&color=5865F2&style=flat-square)](https://discord.gg/EzChN5tDW)
[![Sponsor on Patreon](https://img.shields.io/badge/Patreon-Sponsor-FF424D?style=flat-square&logo=patreon&logoColor=white)](https://www.patreon.com/cw/tMLPocketLauncher)

[Download](https://fireworksky.github.io/tML-Pocket-Launcher/en.html#install) · [Quick start](#quick-start) · [Documentation](docs/README.md) · [Development](docs/development.md) · [Community and contact](#community-and-contact)

</div>

## Status

This project targets **Android 9 / API 28+ on `arm64-v8a`**, with experimental `armeabi-v7a` (Android 7.1.2 / API 25) builds running on .NET 11. On physical Android devices, it runs tModLoader `2026.09.3.1` and `2026.10.3.1` with Terraria `1.4.4.9`, `1.4.5.x` (PE), and `1.4.6.1` (GOG) assets, including world play, large content mods, touch and keyboard/mouse input, and experimental multiplayer hosting. Stability, custom Vulkan drivers, renderer plugins, and individual mods still depend on device hardware and GPU drivers.

## Features

![Launcher home screen in English](website/assets/2.jpg)

- Import Steam Terraria ZIPs and GOG Linux `.sh` installers, download directly via SteamKit2 (with Steam Guard and ownership checks) or GOG web login, or use an installed international (`com.and.games505.TerrariaPaid`) or Japanese (`jp.co.spikechunsoft.android.terrariajp`) Terraria PE package.
- Convert Terraria PE audio, fonts, and textures on-device through the C++/JNI converter, which groups atlas sheets, streams FSB5 directly to MS-ADPCM, reuses LZX buffers, and caches converted textures locally with async warmup to keep peak RAM low.
- Queue, pause, and resume official tModLoader release downloads (from GitHub, or Gitee in mainland China) or import release ZIPs. Keep multiple tML versions installed and separate characters, worlds, mods, control layouts, and launch settings by game instance, with manual, import/export, and optional pre-launch save backups.
- Inspect mod metadata offline, check and download missing dependencies from the enable prompt, check for mod updates, browse Steam Workshop for tML mods and Terraria worlds/resource packs, and share modpacks via share codes or offline QR codes.
- Run games on SDL3 and FNA3D using native OpenGL ES 3 or Vulkan (SDL GPU), or install external Renderer APK Plugins for GL4ES, ANGLE, MobileGL, MobileGlues, and ARM64 DXVK Native (D3D11). Adreno ARM64 devices can also use the bundled experimental Mesa Turnip driver or import custom AdrenoTools Vulkan driver ZIPs.
- Tune graphics and performance with GLES TBDR depth and render-target discard (on by default), MojoShader bound-program caching and uniform-only `ApplyEffect` attribute skipping, GLES sampler caching, Vulkan `TML_VULKAN_MAILBOX` fallback for uncapped FPS (including HyperOS), pre-rotation safe presentation, ASTC 6×6 texture compression (auto-enabled on low-tier, ≤ 6 GiB, or 32-bit devices with optional on-disk originals), custom render resolution (`1600×720` default when unset), and renderer diagnostics.
- Choose between the bundled .NET 10 runtime and an optional downloadable .NET 11 runtime per instance on ARM64 (or .NET 11 on ARMv7), with 4-tier performance profiles, an inline memory allocation slider with live RAM bar and low-RAM pre-launch guard, CoreCLR GC high-memory and Gen0 floor tuning across all conserve modes, `TML_DISPLAY_REFRESH_HZ` detection, ADPF hints, Swappy pacing controls, optional 120 FPS / uncapped rendering, and faster mod loading.
- Use built-in engine optimization patches (lighting, tile painting, collision, minimap, and `SpriteBatch.Begin` fast paths), Game Effects & Speed presets, opt-in Boss Effects patches for Calamity, Fargo's Souls, and Wrath of the Gods, and a crash advisor with one-tap fixes.
- Play with dual-joystick touch controls, live in-game and launcher layout editors, per-instance default or PE control textures, aim-only and interaction gestures, precision magnifier, universal mod UI touch scrollbars and hit-testing (Magic Storage, chest rename, container transfers, Mod Hotkey Wheel), Android keyboard input, or a physical keyboard and mouse with auto-hiding touch controls and an input-device HUD.
- Optional draggable FPS/performance HUD, Discord Rich Presence (biome, boss HP%, and multiplayer status), and experimental multiplayer hosting on tModLoader `2026.09.3.1` and `2026.10.3.1`.
- Jetpack Compose launcher defaulting to the Liquid Glass theme (clear and tinted variants, light/dark modes, custom image/video wallpapers, animated WebP loading artwork, interactive tutorial, landscape and portrait layouts, searchable settings, and English, Simplified Chinese, Russian, Spanish, and Portuguese translations), alongside the GitHub Pages site in `website/`.

Terraria downloaded through the launcher's Steam integration can launch offline. Imported Steam ZIPs require an online ownership check at each launch. Imported GOG resources can launch offline.

## Quick start

1. Get a copy of Terraria. Buy the PC edition on [Steam](https://store.steampowered.com/app/105600/Terraria/) or [GOG](https://www.gog.com/en/game/terraria), or install the Android edition from [Google Play](https://play.google.com/store/apps/details?id=com.and.games505.TerrariaPaid) (international or Japanese edition).
2. Install the [launcher APK](https://github.com/FireworkSky/tML-Pocket-Launcher/releases/latest) on an arm64 device running Android 9 or later. Open **Games → Add game** to sign in or import Steam/GOG files. If Terraria PE is already installed, the launcher detects it automatically and prepares assets when you launch.
3. Choose **Set Up Game** on Home and pick a tModLoader version (`2026.09.3.1` or `2026.10.3.1`) to download and install. Add your mods, adjust renderers, drivers, or .NET 11 under **Settings** if needed, and tap **Launch game**.
4. Open **Controls** from Home to switch, create, import, or export layouts, pick default or PE control textures, and tap **Edit** to adjust positions and key mappings. You can also edit layouts while in-game.

Development builds can download missing dependencies directly from the mod activation prompt and check for launcher updates under **Settings → About**. For what is included in a published APK, see its [release notes](https://github.com/FireworkSky/tML-Pocket-Launcher/releases).

## Boundaries

Terraria PE conversion is built into arm64 APKs and detects installed international or Japanese Android editions by package name. Leave at least 2 GiB of free storage during initial conversion and texture cache warmup; later launches verify and reuse the local cache.

After preparing Terraria PE, open **Controls → Control textures** to switch between default artwork and imported PE textures. Each instance stores its own choice across Steam, GOG, and PE sources.

On ARM64, .NET 10 is bundled and used by default. Selecting .NET 11 downloads the runtime once inside the app and shares it across instances. Experimental ARMv7 (`armeabi-v7a`) builds target Android API 25 and bundle .NET 11 only.

External renderer APK plugins and imported AdrenoTools Vulkan drivers load native libraries into the game process. SHA-256 checks verify file integrity, not publisher identity.

Game instances share Terraria assets and installed tML release files. Workshop reuses an existing Steam session or falls back to anonymous access; item permissions may block some downloads, and on-device transfers still need wider testing.

GOG imports require a single-file installer. Interrupted official tModLoader downloads can be resumed under **Downloads** after restarting the launcher. The experimental hosting patch loads automatically on tModLoader `2026.09.3.1` and `2026.10.3.1`. The archived browser preview in `ui/launcher/` uses sample data.

## Build

### Prerequisites

Install these tools on either Windows or Linux before building:

- .NET SDK 10 (see `global.json`)
- JDK 21 (or an Android Studio JBR 21)
- Android SDK Platform 37, NDK `30.0.14904198 rc1`, and CMake `3.28.3`, `3.31.6`, or `3.22.1` (Gradle automatically picks from those versions under `$ANDROID_HOME/cmake/`)
- Git and Python 3.10+ (`python` on Windows, `python3` on Linux)
- A precompiled Terraria `1.4.4.9` / tModLoader `2026.09.3.1` directory for compile-only references (copied to ignored `build/game-references/`, never packaged in the APK)

Set `JAVA_HOME` and `ANDROID_HOME` in your environment, or create an ignored `android/local.properties` containing `sdk.dir=<path-to-android-sdk>`.

### Windows (PowerShell)

```powershell
git clone --recurse-submodules https://github.com/FireworkSky/tML-Pocket-Launcher.git tML-Pocket-Launcher
Set-Location tML-Pocket-Launcher

# Stage compile-only tModLoader references once (saved in build/game-references/source.txt)
.\scripts\build\prepare-game-references.ps1 -TmlRoot '<path-to-precompiled-tModLoader>'

# Run layout, managed, formatting, runtime, Gradle, and APK checks
.\scripts\checks\verify.ps1 -Android -Assemble
```

To build directly with Gradle without the full check suite:

```powershell
.\android\gradlew.bat -p android :app:assembleDebug --console=plain
```

### Linux

Gradle detects non-Windows hosts and runs `scripts/build/prepare-launcher-linux.py` automatically during `preBuild`, so no PowerShell is required on Linux.

```bash
git clone --recurse-submodules https://github.com/FireworkSky/tML-Pocket-Launcher.git tML-Pocket-Launcher
cd tML-Pocket-Launcher

# Point Gradle and the Linux prep script to your local SDK, JDK, and tML references
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/Android/Sdk
export TML_REFERENCE_ROOT=/path/to/precompiled-tModLoader

# Build managed hosts, bundled patches, native libraries, and the arm64 debug APK
./android/gradlew -p android :app:assembleDebug --console=plain
```

`TML_REFERENCE_ROOT` only needs to be exported on the first build; `prepare-launcher-linux.py` remembers the path in ignored `build/game-references/source.txt`. You can also verify packaged runtime and control assets inside the APK with:

```bash
python3 scripts/checks/check-runtime-assets.py android/app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

### Build outputs and variants

- ARM64 debug APK: `android/app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`
- ARM64 release APK: replace `:app:assembleDebug` with `:app:assembleRelease`
- Experimental ARMv7 test APK (`armeabi-v7a`, Android API 25, .NET 11): pass `-Parm32` (for example `./android/gradlew -p android -Parm32 :app:assembleDebug` or `.\android\gradlew.bat -p android -Parm32 :app:assembleDebug`); output is written to `android/app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk` (see [development](docs/development.md#building-the-armv7-test-apk))

Both Debug and Release builds (from Android Studio or the command line) include the Terraria PE converter. For the archived browser preview in `ui/launcher/`, run `npm ci` and `npm run dev` inside `ui/launcher`, then open `http://127.0.0.1:8769/preview.html`. See [development](docs/development.md), [renderer plugins](docs/renderer-plugin.md), and [Android behavior and limitations](docs/android-launcher.md) for more build options.

## Layout

| Directory          | Responsibility                                                             |
| ------------------ | -------------------------------------------------------------------------- |
| `android/`         | Kotlin/Java Compose app, native CoreCLR/SDL3/FNA3D host, PE converter      |
| `managed/`         | C# host, compatibility, stores, and bundled MobileJoystick gameplay mod    |
| `plugins/`         | Opt-in boss optimization patches (Calamity, Fargo's Souls, Wrath)          |
| `website/`         | GitHub Pages site and bilingual announcements                              |
| `ui/launcher/`     | Archived React/TypeScript browser preview                                  |
| `scripts/build/`   | Windows and Linux launcher asset preparation and renderer manifest scripts |
| `scripts/checks/`  | Layout, runtime, SDL JNI, and APK verification scripts                     |
| `scripts/website/` | Static site builder used by `.github/workflows/pages.yml`                  |
| `external/`        | Native submodules (`SDL`, `FNA3D`, `FAudio`, `tML-Pocket-Patches`)         |
| `docs/`            | User, architecture, renderer plugin, development, and branding docs        |

## Contributing

Read [CONTRIBUTING.md](CONTRIBUTING.md), [SECURITY.md](SECURITY.md) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Report issues with device/version information and sanitized logs. Do not upload credentials or game resources.

## License

The original launcher code is licensed under the GNU General Public License v3.0 (`GPL-3.0-only`). [Full license](LICENSE)

Third-party components are subject to their respective terms. The supplied MobileJoystick source has no separate license file. Terraria assets and third-party marks belong to their respective owners. [Third-party notices](THIRD_PARTY_NOTICES.md)

## Third-party components and licenses

The tables list the main libraries and assets shipped in the Android launcher. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for Android forks, bundled notice files, and the separate notices for the archived browser demo in `ui/launcher/`.

### Runtime, graphics, and resource loading

| Library or asset | Copyright / attribution | License | Official link |
| --- | --- | --- | --- |
| SDL 3.2.31 | Sam Lantinga | Zlib | [RotatingArtDev/SDL](https://github.com/RotatingArtDev/SDL/tree/8cddfc209463f76072304c0425024fed47c69361) |
| FNA3D | Ethan Lee | Zlib | [FNA-XNA/FNA3D](https://github.com/FNA-XNA/FNA3D) |
| FAudio | Ethan Lee, Luigi Auriemma, MonoGame Team | Zlib | [FNA-XNA/FAudio](https://github.com/FNA-XNA/FAudio) |
| Theorafile | Ethan Lee (Theorafile), Ryan C. Gordon (TheoraPlay) | Zlib | [FNA-XNA/Theorafile](https://github.com/FNA-XNA/Theorafile) |
| libogg / libtheora / libvorbis | Xiph.Org Foundation | BSD-3-Clause | [Xiph.Org](https://xiph.org/) |
| Arm ASTC Encoder 5.7.1 | Arm | Apache-2.0 | [ARM-software/astc-encoder](https://github.com/ARM-software/astc-encoder) |
| Mesa Turnip 26.3.1 | Mesa contributors (ARM64 KGSL build) | MIT | [nihui/mesa-turnip-android-driver](https://github.com/nihui/mesa-turnip-android-driver/releases/tag/26.3.1) |
| AdrenoTools | bylaws | BSD-2-Clause | [bylaws/libadrenotools](https://github.com/bylaws/libadrenotools) |
| LZ4 1.10.0 | Yann Collet | BSD-2-Clause | [lz4/lz4](https://github.com/lz4/lz4) |
| vgmstream | vgmstream contributors | ISC | [vgmstream/vgmstream](https://github.com/vgmstream/vgmstream) |
| SteamKit2 3.5.0 | Ryan Stecker & SteamRE Team | LGPL-2.1¹ | [SteamRE/SteamKit](https://github.com/SteamRE/SteamKit/tree/3.5.0) |
| Apache Commons Compress 1.28.0 | The Apache Software Foundation | Apache-2.0 | [Apache Commons](https://commons.apache.org/proper/commons-compress/) |
| XZ for Java 1.10 | Lasse Collin | Public Domain / 0BSD | [Tukaani XZ for Java](https://tukaani.org/xz/java.html) |

¹ SteamKit2's [NuGet metadata](https://www.nuget.org/packages/SteamKit2/3.5.0) declares `LGPL-2.1-only`. Its [bundled license text](android/app/src/main/assets/licenses/steamkit-license.txt) permits version 2.1 or later.

### Android app and bundled assets

| Library or asset | Copyright / attribution | License | Official link |
| --- | --- | --- | --- |
| Jetpack Compose & AndroidX | Google / Android Open Source Project | Apache-2.0 | [AndroidX](https://developer.android.com/jetpack/androidx) |
| Android Games Frame Pacing (Swappy) | Google / Android Open Source Project | Apache-2.0 | [Android Game SDK](https://developer.android.com/games/sdk/frame-pacing) |
| ZXing Core 3.5.3 | ZXing authors | Apache-2.0 | [zxing/zxing](https://github.com/zxing/zxing) |
| Pixelarticons 2.4.2 | Gerrit Halfmann | MIT | [halfmage/pixelarticons](https://github.com/halfmage/pixelarticons) |
| RAL-ControlPacks | RotatingArtDev, 阳光下 | MIT | [RotatingArtDev/RAL-ControlPacks](https://github.com/RotatingArtDev/RAL-ControlPacks) |
| UIGenerator (layout backdrop) | NotLe0n | MIT | [NotLe0n/UIGenerator](https://github.com/NotLe0n/UIGenerator) |

## Community and contact

- [Join the Discord community](https://discord.gg/EzChN5tDW)
- [Join the tML Pocket Launcher QQ group (Group 1)](https://qm.qq.com/q/260HNI4rsU)
- [Join the tML Pocket Launcher QQ Channel](https://pd.qq.com/s/dl5d1o946h)
- [Follow @tMLPocketLauncher on YouTube](https://www.youtube.com/@tMLPocketLauncher)
- [Report a problem on GitHub Issues](https://github.com/FireworkSky/tML-Pocket-Launcher/issues)
