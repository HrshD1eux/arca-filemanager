<p align="center">
  <a href="https://hrshd1eux.github.io/arca-filemanager/">
    <img src="docs/assets/logo.png" width="120" height="120" alt="ARCA File Manager Logo" style="border-radius: 24px;" />
  </a>
</p>

<h1 align="center">ARCA File Manager</h1>

<p align="center">
  <b>Modern, Fast & Private Android File Manager</b><br>
  Built with Jetpack Compose & Material 3 • Completely Offline-First • Zero Tracking
</p>

<p align="center">
  <a href="https://hrshd1eux.github.io/arca-filemanager/">Website</a> •
  <a href="https://github.com/HrshD1eux/arca-filemanager/releases/latest">Download APK</a> •
  <a href="https://hrshd1eux.github.io/arca-filemanager/privacy.html">Privacy Policy</a>
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="License: GPL v3"></a>
  <a href="https://android.com"><img src="https://img.shields.io/badge/Platform-Android-3DDC84.svg?logo=android&logoColor=white" alt="Platform"></a>
  <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/Kotlin-2.0+-7F52FF.svg?logo=kotlin&logoColor=white" alt="Kotlin"></a>
  <a href="https://developer.android.com/jetpack/compose"><img src="https://img.shields.io/badge/UI-Jetpack%20Compose%20%7C%20Material%203-4285F4.svg" alt="Compose"></a>
</p>

---

## 📸 Screenshots

<table>
  <tr>
    <td align="center" width="20%">
      <a href="screenshots/01-home.png"><img src="screenshots/01-home.png" alt="Home Dashboard" width="180" /></a><br />
      <sub><b>Home Dashboard</b></sub>
    </td>
    <td align="center" width="20%">
      <a href="screenshots/02-browser.png"><img src="screenshots/02-browser.png" alt="File Browser" width="180" /></a><br />
      <sub><b>File Browser</b></sub>
    </td>
    <td align="center" width="20%">
      <a href="screenshots/03-arca-drop.png"><img src="screenshots/03-arca-drop.png" alt="ARCA Drop Wi-Fi Transfer" width="180" /></a><br />
      <sub><b>ARCA Drop (Wi-Fi)</b></sub>
    </td>
    <td align="center" width="20%">
      <a href="screenshots/04-vault.png"><img src="screenshots/04-vault.png" alt="Encrypted Vault" width="180" /></a><br />
      <sub><b>Private Vault</b></sub>
    </td>
    <td align="center" width="20%">
      <a href="screenshots/05-cleaner.png"><img src="screenshots/05-cleaner.png" alt="Storage Analyzer" width="180" /></a><br />
      <sub><b>Storage Analyzer</b></sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="20%">
      <a href="screenshots/06-images.png"><img src="screenshots/06-images.png" alt="Timeline Media Browser" width="180" /></a><br />
      <sub><b>Images Timeline</b></sub>
    </td>
    <td align="center" width="20%">
      <a href="screenshots/07-pdf-viewer.png"><img src="screenshots/07-pdf-viewer.png" alt="Built-in PDF Viewer" width="180" /></a><br />
      <sub><b>PDF Viewer</b></sub>
    </td>
    <td align="center" width="20%">
      <a href="screenshots/08-audio-player.png"><img src="screenshots/08-audio-player.png" alt="Background Audio Player" width="180" /></a><br />
      <sub><b>Audio Player</b></sub>
    </td>
    <td align="center" width="20%">
      <a href="screenshots/09-archive.png"><img src="screenshots/09-archive.png" alt="Archive Explorer" width="180" /></a><br />
      <sub><b>Archive Viewer</b></sub>
    </td>
    <td align="center" width="20%">
      <a href="screenshots/10-search.png"><img src="screenshots/10-search.png" alt="Instant Local Search" width="180" /></a><br />
      <sub><b>Instant Search</b></sub>
    </td>
  </tr>
</table>

---

## ✨ Features

- **🛡️ Fully Offline-First & Private:** No telemetry, no analytics SDKs, no cloud account requirements.
- **🎨 Obsidian Design & Fluid Physics:**
  - True Obsidian OLED dark base (`#0B0E14`) and Deep Slate elevated containers.
  - Zero-overhead GPU RenderNode spring micro-interactions (`bounceClick`).
  - Two-tone semantic iconography badges.
- **💾 Multi-Volume Storage Architecture:**
  - Automatic detection and mounted capacity telemetry for **Internal Storage**, **Removable SD Cards**, and **USB OTG Flash Drives**.
  - One-tap navigation across physical volumes with partitioned trash managers.
- **🔒 Atomic File Operations & Conflict Resolution:**
  - Transactional file transfers via atomic staging (`.arca_tmp_<UUID>`), completely preventing data loss during interrupted copies.
  - Interactive conflict resolution dialog: **Replace / Overwrite**, **Skip**, or **Keep Both (Auto-rename)** with batch "Apply to all" support.
- **⚡ High-Speed Search & Thumbnail Caching:**
  - **Instant Search:** Leverages Android's indexed `MediaStore.Files` SQLite engine for sub-50ms query responses across 100k+ files, with targeted filesystem traversal fallback for hidden dot-files and subfolders.
  - **100 MB Persistent Thumbnail Cache:** 2-tier caching (RAM LRU + WebP disk cache) for stutter-free scrolling through dense image and video directories.
- **🎵 Foreground Background Audio Player:**
  - Dedicated foreground service with `MediaSession` integration.
  - Uninterrupted audio playback with screen turned off or app backgrounded.
  - Full lockscreen and notification media controls (Play, Pause, Skip, Seek, Album Art).
- **🖼️ Built-in Media Viewers:**
  - **Photo Viewer:** Touch-isolated pinch-to-zoom and pan navigation without pager gesture conflicts.
  - **Video Player:** Full-screen playback with scrubbing timeline, orientation handling, and metadata inspection.
  - **Document & Code:** Integrated PDF page renderer and syntax-highlighted text reader.
- **📦 Multi-Archive Compression & Extraction:**
  - Full archive support: **7z**, **ZIP**, **TAR**, **GZ**, **BZ2**, **XZ**, and password-protected **RAR** extraction.
  - Resumable background extraction and integrity testing.
- **🔐 Hardware-Backed Encrypted Vault:**
  - AES-256-GCM encryption with Android KeyStore HSM backing. Unlocks via Biometrics or master PIN.
- **🌐 Network Storage & Zero-Cloud Wi-Fi Transfer:**
  - Seamless SFTP, FTP, SMB 2/3, and WebDAV client integration.
  - **ARCA Drop:** Two-way local Wi-Fi browser portal with pure-Kotlin QR code, 6-digit session PIN (`HttpOnly; SameSite=Strict` cookie + Host-header DNS-rebinding guard), streaming ZIP folder downloads, drag-and-drop uploads, shared text snippets, and Android Share Sheet target (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`).
  - Built-in local FTP server for high-speed Wi-Fi PC file transfers.
- **📊 Storage Analyzer & Categories:**
  - Honest storage breakdown accounting for Installed Apps, Android OS partitions, media, and loose unclassified storage.
  - Category views with responsive sort controls (ascending/descending, chronological date grouping), full multi-selection suite, batch ZIP compression, and overflow actions.
  - Largest files detection, duplicate scanner (SHA-256), old files audit, and empty folder cleanup.
- **⚡ Lean & Minified:**
  - Release APK size of only **4.4 MB** via optimized R8 rule shrinking and resource optimization.
- **🔄 In-App Updater:**
  - Resumable background release updates directly from GitHub Releases.

---

## 🛠️ Building from Source

### Prerequisites
- Android Studio Ladybug / Meerkat or later
- JDK 17 or higher
- Android SDK (API 35)

### Build Commands
```bash
# Clone the repository
git clone https://github.com/HrshD1eux/arca-filemanager.git
cd arca-filemanager

# Run unit tests
./gradlew testDebugUnitTest

# Assemble Release APK
./gradlew assembleRelease
```

---

## 📄 License

ARCA File Manager is free software: you can redistribute it and/or modify it under the terms of the **[GNU General Public License v3.0 (GPLv3)](LICENSE)** as published by the Free Software Foundation.

```
Copyright (C) 2026 ARCA Contributors & hrshd1eux Studio

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
GNU General Public License for more details.
```

Third-party libraries used in ARCA remain under their respective licenses as detailed in the app's *About & Legal Information* section.
