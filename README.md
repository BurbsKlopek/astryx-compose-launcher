# Astryx Compose Launcher

A native **Kotlin + Jetpack Compose** 4K Android TV launcher with liquid-glass styling, live OpenGL ES shader & satellite wallpapers, weather particle FX, Gemini AI + A2UI v1.0 surfaces, AirPlay audio / Web Cast receiver, and a Wi-Fi Phone Companion.

## Highlights
- **Liquid-Glass 4K TV UI:** Centered floating circular app icons with translucent liquid-glass rims, hardware-accelerated gradient specular sheen, smooth spring-animated top-right quick-action pill (opening directly on Settings), and 60fps demand-driven Compose rendering.
- **Two Switchable Home Layouts:**
  - **Zenith Horizon** (default): Top-left live clock & weather pill, spring-animated top-right quick dock pill, and vertically centered floating circular app row.
  - **Classic Grid:** Full circular app grid with pinned favorites row.
- **Live Satellite, Weather & OpenGL ES Shader Wallpapers:**
  - **Live UK Sat** (EUMETSAT MTG-I1) & **Live Earth** (NOAA GOES-19) auto-refreshing imagery.
  - **7 Custom GLES 2.0 Shaders:** Aurora Borealis, Liquid Mesh, Deep Space, Ocean Caustics, Solar Plasma, Cyber Grid, and Bioluminescent Wave with offscreen FBO rendering and IGN anti-banding dither.
  - **Auto Live Weather Scenes:** Open-Meteo conditions with real-time 3D weather effects (`Clear Day`, `Golden Hour`, `Starry Night`, `Cloudy`, `Fog`, `Rain`, `Storm`, `Snow`).
- **5 Switchable Focus Animations & Themes:** `Kinetic Ripple`, `Magnetic Wave`, `Ambient Glow`, `Breathing Halo`, and `Minimal`, plus `Gothic`, `Neutral`, `Y2K`, and `Matcha` themes with custom accents.
- **Built-In Wireless & AI Features:**
  - **Phone Wi-Fi Companion:** Token-paired local HTTP web UI for city search, 4K custom wallpaper uploads, theme/HUD switching, and JSON backup/restore.
  - **AirPlay Audio & Cast Hub:** Built-in RAOP AirPlay 1 audio receiver, Google Cast discovery, and QR web cast player.
  - **Gemini AI & A2UI v1.0:** Voice orb + text prompts, Keystore AES-256-GCM encrypted API key storage, and live A2UI dashboard surfaces.
  - **Hardware HUD & OTA Updates:** Optional floating FPS/Hz/CPU/GPU/Net overlay and SHA-256 / signature-verified GitHub Releases self-updater.

## Build
```sh
./gradlew assembleRelease
```
The signed release R8 APK is generated at `app/build/outputs/apk/release/app-release.apk`.

## Support
If you enjoy Astryx Compose Launcher and want to support ongoing updates and new features:

[![Buy Me A Coffee](https://img.shields.io/badge/Buy%20Me%20A%20Coffee-burbsklopek-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=000000)](https://buymeacoffee.com/burbsklopek)
