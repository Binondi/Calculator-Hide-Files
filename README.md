![App banner](media/banner.png)

<div align="center">

# Calculator Hide File App for Android

<a href="https://github.com/Binondi/Calculator-Hide-Files/releases/latest">
  <img alt="Latest Release" src="https://img.shields.io/badge/Releases-v2.1.11-000000?logo=github&logoColor=white&style=for-the-badge">
</a>
<a href="https://github.com/Binondi/Calculator-Hide-Files/releases">
  <img alt="Downloads" src="https://img.shields.io/badge/Downloads-12K%2B-111111?logo=github&logoColor=white&style=for-the-badge">
</a>
<a href="LICENSE">
  <img alt="GNU GPL v3.0 License" src="https://img.shields.io/badge/License-GPL--3.0-000000?logo=gnu&logoColor=white&style=for-the-badge">
</a>

<br>

<a href="https://github.com/Binondi/Calculator-Hide-Files">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-000000?logo=android&logoColor=white&style=for-the-badge">
</a>
<a href="https://github.com/Binondi/Calculator-Hide-Files">
  <img alt="Offline Privacy" src="https://img.shields.io/badge/Internet-Zero%20Permissions-111111?logo=shield&logoColor=white&style=for-the-badge">
</a>
<a href="https://github.com/Binondi/Calculator-Hide-Files">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Android-000000?logo=kotlin&logoColor=white&style=for-the-badge">
</a>

<br><br>
</div>

<div align="center">

<h4>Download</h4>

<a href="https://calculatorhidefiles.in"><img src="https://calculatorhidefiles.in/badge/download_badge.png" alt="Download from Official Website" height="80"></a>
<a href="https://github.com/binondi/Calculator-Hide-Files/releases"><img src="https://github.com/machiav3lli/oandbackupx/blob/034b226cea5c1b30eb4f6a6f313e4dadcbb0ece4/badge_github.png" alt="Get it on GitHub" height="80"></a>
<a href="https://apt.izzysoft.de/fdroid/index/apk/devs.org.calculator"><img src="https://gitlab.com/IzzyOnDroid/repo/-/raw/master/assets/IzzyOnDroid.png" alt="Get it on IzzyOnDroid" height="80"></a>
<a href="https://www.androidfreeware.net/download-apk-devs-org-calculator.html"><img src="https://www.androidfreeware.net/images/androidfreeware-badge.png" alt="AndroidFreeware" height="80"></a>
<a href="https://www.openapk.net/calculator/devs.org.calculator/"><img src="https://www.openapk.net/images/openapk-badge.png" alt="Get it on OpenApk" height="80"></a>
<a href="https://t.me/thecodebotog"><img src="https://s1.ax1x.com/2023/01/12/pSnTZ0f.png" alt="Get it on Telegram Channel" height="80"></a>

</div>

## Why Choose This App?
The **Calculator Hide File App** is a **100% offline, open-source** privacy vault with **zero internet permissions**, allowing you to inspect every line of code yourself and guarantee your privacy remains uncompromised.

---

## About Calculator Hide File App

The **Calculator Hide File App** is an **Android file-hiding app** disguised as a **fully functional scientific & standard calculator**. It securely conceals photos, videos, audio, notes, and documents behind a **secret numeric passcode** and protects them with **chunked AES-256-GCM authenticated encryption**.

> **Why Choose This App?**
> - Hide images, videos, audio, notes & documents behind a working calculator.
> - **Chunked AES-256-GCM (`ENC3`) Encryption** - safely encrypts & decrypts large videos (100 MB+) without `OutOfMemoryError` crashes.
> - **Zero-Disk Embedded Video Thumbnails** - instant, encrypted video previews decrypted in memory.
> - **Disaster-Proof Reinstall Recovery** - encrypted metadata and thumbnails live inside the file itself.
> - **100% Offline & Open Source** - zero internet permissions, no ads, no trackers.

---

## Features

- **Dual Functionality** - Fully working standard & scientific **calculator** with calculation history + hidden **file vault**.
- **Secret Passcode Access** - Unlock your private vault by entering your secret PIN and pressing `=`.
- **Move or Copy When Hiding Files** - Choose whether to **Move** files (delete originals from gallery/storage) or **Copy** files (keep originals intact), with a *"Remember my choice"* option and a configurable **Hide File Action** setting in Vault Settings (*Ask every time*, *Move*, or *Copy*).
- **Shake to Close** - Instantly lock the vault by shaking your phone, with adjustable sensitivity slider and vibration feedback in Vault Settings.
- **Screenshot Restriction** - Blocks screenshots and screen recording inside the hidden vault (`FLAG_SECURE`), toggleable in Vault Settings.
- **Material 3 Expressive UI** - Built with `Theme.Material3Expressive.DynamicColors`, wavy progress indicators, expressive toggle groups, grouped rounded option bottom sheets, and updated Lottie onboarding illustrations.
- **Password Backup Prompt** - Dedicated backup bottom sheet (Copy / Share) shown when setting or changing your encryption password.
- **Smart Legacy Migration** - One-tap migration engine that upgrades older `AES/CBC` files to the authenticated `ENC3` format, with safeguards preventing key changes while unmigrated legacy files exist.
- **Optimized Large Folders** - Off-main-thread folder loading, sorting, and key-banner checks (`Dispatchers.IO`), in-memory metadata caching, and sequential decryption for smooth scrolling in folders with hundreds of files.
- **No Root Required** - Works out of the box on Android 8.0+ (API 26+).

---

## Cryptographic & Security Architecture

### 1. Chunked Authenticated Encryption (`ENC3` v2 - AES-256-GCM)
- Uses **AES-256 in Galois/Counter Mode (GCM)**, providing both confidentiality and authenticated integrity against tampering or truncation.
- **1 MB Chunked Streaming (`FORMAT_VERSION_CHUNKED = 2`)**: Large files (such as high-bitrate videos) are encrypted and decrypted in **1 MB chunks** (`CHUNK_SIZE = 1024 * 1024`), keeping memory usage low and avoiding Android `OpenSSLAeadCipher` heap `OutOfMemoryError` crashes.
- **Per-Chunk IV & AAD Binding**: Each chunk derives a unique 12-byte IV (`basePayloadIv XOR chunkIndex`) and authenticates both `chunkIndex` and `isLastChunk` (`1` or `0`) via `updateAAD(...)`, preventing chunk reordering, duplication, or truncation.
- **Backward Compatibility**: Automatically detects and decrypts older single-stream `ENC3` (`v1`) files as well as legacy `AES/CBC/PKCS5Padding` `.enc` files.

### 2. Custom-Key Enforcement & Key Derivation (PBKDF2)
- Encryption keys are derived using **`PBKDF2WithHmacSHA256`** (`10,000` iterations) with a unique **16-byte cryptographic salt** and **12-byte GCM IV** per file.
- **No Default Key for New `ENC3` Encryption**: `SecurityUtils.encryptFile` strictly requires a user-configured custom encryption password (`hasCustomKey`). Files are never newly encrypted with a fallback device key.
- **Previous Key History**: Previously used custom keys are retained in `previous_custom_keys` so files encrypted before a password change remain decryptable.
- **Migration Safeguard**: Setting or changing the encryption password outside migration is blocked while unmigrated legacy files exist, preventing accidental key mismatches.

### 3. Self-Contained `ENC3` Binary Container
Every `ENC3` file embeds its own encrypted metadata (and video thumbnail for `v2` videos) directly inside the file header-independent of the Room SQLite database:

```text
+---------------------------------------------------------------------------------------------------+
| Magic ("ENC3") | Ver (0x02) | Salt (16B) | MetaIV (12B) | MetaLen (4B) | EncMeta (AES-GCM)        |
+---------------------------------------------------------------------------------------------------+
| ThumbLen (4B) | [If > 0: ThumbIV (12B) + EncThumb (AES-GCM JPEG)] | BasePayloadIV (12B)           |
+---------------------------------------------------------------------------------------------------+
| Chunk 0: [Len (4B)][Ciphertext + 16B GCM Tag] | Chunk 1: ... | Last Chunk (isLastChunk = 1 AAD)   |
+---------------------------------------------------------------------------------------------------+
```

- **Zero Database Dependency**: Even if the app is uninstalled or app data is wiped, filenames, extensions, file types, and video thumbnails survive inside the `.enc` file itself.

---

## Decryption & Preview Architecture

### 1. Zero-Disk Embedded Video Thumbnails
- When encrypting a `v2` video, a `360×360` JPEG frame is extracted, encrypted with AES-256-GCM, and stored in the `ENC3` header.
- When browsing a folder, `FileAdapter` reads only the small thumbnail header directly into memory (`ByteArray`) and loads it into Glide with `DiskCacheStrategy.NONE`:
  - **No plaintext video thumbnails are written to disk** for `v2` videos.
  - **Instant folder loading** without decrypting multi-hundred-megabyte video payloads.
- For older `v1` or legacy videos without an embedded header thumbnail, the app falls back to extracting a cached JPEG frame (with heap-availability checks on `v1` files to prevent OOM).

### 2. Sequential 1-by-1 Decryption & Crash Protection
- **Serialized Decryption (`decryptLock` + `limitedParallelism(1)`)**: Encrypted files and previews decrypt strictly **one file at a time** (1st → 2nd → 3rd), preventing parallel memory spikes.
- **`largeHeap="true"` & Graceful OOM Handling**: Configured `android:largeHeap="true"` and explicit `OutOfMemoryError` handling during decryption/encryption so oversized legacy files fail safely without crashing.
- **Lifecycle-Safe Dialogs & Launchers**: `FileManager` uses a `DefaultLifecycleObserver` (`onDestroy`) and `NonCancellable` cleanup to prevent `WindowLeaked` errors, and safely guards `registerForActivityResult` when used from adapters (`PreviewActivity` / `ImagePreviewAdapter`).

### 3. Reinstall Recovery (Both `ENC3` & Legacy `.enc`)
- **`ENC3` Files**: Re-entering your custom encryption password automatically restores filenames, file types, and previews from the self-contained header.
- **Legacy `.enc` Files (No DB Metadata)**: Tapping or decrypting an older `.enc` file after a reinstall opens the **Choose File Type** bottom sheet (Image, Video, Audio, or custom extension) and attempts decryption with the current custom key first, automatically falling back to the legacy device key if needed.

---

## Screenshots

<div align="center">
  <img src="media/Screenshot_1.jpg" alt="Calculator Hide File App - Home Screen" width="32%">
  <img src="media/Screenshot_2.jpg" alt="Calculator Hide File App - Secure File Storage" width="32%">
  <img src="media/Screenshot_3.jpg" alt="Calculator Hide File App - Passcode Protection" width="32%">
</div>

<div align="center">
  <img src="media/Screenshot_4.jpg" alt="Calculator Hide File App - Hidden Files Manager" width="32%">
  <img src="media/Screenshot_5.jpg" alt="Calculator Hide File App - Hidden Files Manager" width="32%">
  <img src="media/Screenshot_6.jpg" alt="Calculator Hide File App - Hidden Files Manager" width="32%">
</div>

<div align="center">
  <img src="media/Screenshot_7.jpg" alt="Calculator Hide File App - Hidden Files Manager" width="32%">
  <img src="media/Screenshot_8.jpg" alt="Calculator Hide File App - Hidden Files Manager" width="32%">
  <img src="media/Screenshot_9.jpg" alt="Calculator Hide File App - Hidden Files Manager" width="32%">
</div>

<div align="center">
  <img src="media/Screenshot_10.jpg" alt="Calculator Hide File App - Hidden Files Manager" width="32%">
  <img src="media/Screenshot_11.jpg" alt="Calculator Hide File App - Hidden Files Manager" width="32%">
  <img src="media/Screenshot_12.jpg" alt="Calculator Hide File App - Hidden Files Manager" width="32%">
</div>

---

## How It Works

1. **Use as a Regular Calculator**
   - Perform standard or scientific arithmetic operations like a normal calculator.
2. **Enter Secret Passcode**
   - Set your numeric PIN during onboarding (or type your passcode and press `=` to unlock the hidden file manager).
3. **Manage & Encrypt Hidden Files**
   - Import files using **Move** (removes originals) or **Copy** (keeps originals).
   - Organize files into hidden folders, copy/move between folders, or encrypt them with your custom AES-256-GCM password.

---

## Calculator Vault Pro (Optional Upgrade)

Want extra privacy & organization tools? **Calculator Vault Pro** is **free to install and use** with all Free features included forever - you only pay if you choose to unlock Pro tools inside the app.

### Free vs Pro Feature Comparison

| Feature | Free | Pro |
| :--- | :---: | :---: |
| Working Calculator Disguise & Secret PIN Unlock | ✅ | ✅ |
| Chunked AES-256-GCM Encryption (`ENC3` Container) | ✅ | ✅ |
| Embedded Zero-Disk Encrypted Video Thumbnails | ✅ | ✅ |
| Move or Copy Import + Configurable Vault Settings | ✅ | ✅ |
| Shake to Close & Screenshot Restriction | ✅ | ✅ |
| Disaster-Proof Reinstall File Recovery | ✅ | ✅ |
| Built-in Photo Viewer & Custom Video Player | ✅ | ✅ |
| **Custom Vault Storage Location** (Any Folder / SD Card + Migration) | ❌ | ✅ |
| **Nested Subfolders** (Folders Inside Folders) | ❌ | ✅ |
| **4 Working App Disguises** (Notes, Weather, Calendar, Unit Converter) | ❌ | ✅ |
| **App Icon & Name Switcher** | ❌ | ✅ |
| **Decoy Vault PIN & Custom Stealth Unlock Triggers** | ❌ | ✅ |
| **Encrypted Full Vault Backups & Restore** | ❌ | ✅ |
| **Per-Folder PIN & Biometric Lock** | ❌ | ✅ |
| **Offline AES-256-GCM Password Manager** | ❌ | ✅ |
| **Intruder Selfie & 30-Day Secret Trash Recovery** | ❌ | ✅ |

> **Safe In-Place Upgrade:** Installing the Pro APK over the Free app keeps all your existing hidden photos, videos, folders, and PINs 100% intact.

### **[Download Calculator Pro APK (Free to Use)](https://github.com/Binondi/CalculatorVaultPro/releases/latest)** | **[View Pro Details](https://calculatorhidefiles.in/pro)**

---

## Download, Build & F-Droid Compatibility

### **[Click to Download Latest Version (v2.1.11)](https://github.com/Binondi/Calculator-Hide-Files/releases/latest)**

### Prerequisites
- **Android 8.0 (API 26) or higher**
- **Storage permissions** (`MANAGE_EXTERNAL_STORAGE` on Android 11+)

### Build from Source
```bash
git clone https://github.com/Binondi/Calculator-Hide-Files.git
cd Calculator-Hide-Files
./gradlew assembleRelease
```
- Release builds use **R8 minification and resource shrinking** (`isMinifyEnabled = true`, `isShrinkResources = true`).
- Built with **Java 17** and **KSP**, and configured without `foojay-resolver-convention` for clean offline **F-Droid / IzzyOnDroid** reproducible builds.

---

## Star History

<a href="https://www.star-history.com/#Binondi/Calculator-Hide-Files&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=Binondi/Calculator-Hide-Files&type=Date&theme=dark" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=Binondi/Calculator-Hide-Files&type=Date" />
    <img alt="Star History Chart" src="https://api.star-history.com/svg?repos=Binondi/Calculator-Hide-Files&type=Date" />
  </picture>
</a>

---

## Technologies Used

- **Language**: Kotlin & Java (Java 17)
- **UI & Architecture**: Material 3 Expressive (`material:1.14.0-alpha07`), ViewBinding, DataBinding, Android Jetpack, Room Database (KSP), Coroutines, Glide, Lottie
- **Cryptography**: Chunked AES-256-GCM (`ENC3`), PBKDF2WithHmacSHA256, `Android` `MediaMetadataRetriever` / `ThumbnailUtils`
- **Storage**: `MediaStore` API & `DocumentFile`

---

## Support the Project

If you find this app useful, please consider supporting development:

[![Sponsor on GitHub](https://img.shields.io/badge/Sponsor-GitHub-000000?style=for-the-badge&logo=GitHub-Sponsors&logoColor=white)](https://github.com/sponsors/Binondi)
[![Donate via PayPal](https://img.shields.io/badge/Donate-PayPal-111111?style=for-the-badge&logo=paypal&logoColor=white)](https://paypal.me/BinondiBorthakur56)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Donate-000000?style=for-the-badge&logo=buy-me-a-coffee&logoColor=white)](https://buymeacoffee.com/binondi)

---

## Contributing

We welcome contributions!

1. **Fork the repository**
2. **Create a new branch** (`git checkout -b feature-name`)
3. **Commit your changes** (`git commit -m "Add a new feature"`)
4. **Push to GitHub** (`git push origin feature-name`)
5. **Create a Pull Request**

---

## License

This project is licensed under the **GNU General Public License v3.0 (GPL-3.0)**.
- **Free & Open Source**: You are free to run, study, modify, and redistribute the software under the terms of the GNU General Public License v3.0.
- **Copyleft Enforcement**: Any modified versions or derivative works distributed must also be released under the GNU GPL v3.0 with complete source code provided.
- **Attribution & Copyright Preservation**: Original copyright notices and author credits must be retained in all copies or modified versions.
- **Trademark & Branding Rights Reserved**: The name *"Calculator Hide Files"*, logos, and app icons are proprietary trademarks of Binondi Borthakur and are not covered under the GPLv3 source code license.

See the full license terms in the [LICENSE](LICENSE) file.

---

## Contact

- **Email**: binondiborthakur56@gmail.com
- **GitHub**: [Binondi](https://github.com/Binondi)

---

### Thank You for Using Calculator Hide File App!
**Keep your files secure and hidden!**
