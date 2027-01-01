# 4Dan Launcher

**4Dan Launcher v1.3** is a Java desktop launcher for **Minecraft: Java Edition**. This repository contains the launcher source code and the scripts needed to build, run, and test it.

The Java project is a standalone implementation; it does not depend on or reuse the earlier Python prototype. The interface includes dark and light themes, accent colours, custom wallpaper, and animated window transitions.

The displayed application version is stored in `resources/launcher.json` and is read from that resource at runtime.

## Features

### Minecraft builds

* Browse the official Minecraft version manifest and choose releases or snapshots.
* Create and manage named game builds.
* Download the Minecraft client, libraries, assets, and logging configuration. Newly downloaded files are checked against the hashes published in the version metadata.
* Cache Fabric, Forge, and OptiFine compatibility lists locally; refresh stale lists in the background so optional loader checks do not delay the build picker.
* Reuse cached Minecraft version metadata and verify cached files against the hashes published by Mojang. A local verification index avoids re-hashing unchanged files on every launch.
* Skip download tasks for verified libraries and assets that are already present. Native libraries are extracted again only when their source archive changes.
* Create **Vanilla**, **Fabric**, **Forge**, and **OptiFine** builds when the selected Minecraft version is supported by that loader.
* Each build has its own game directory, including separate `mods`, `resourcepacks`, `shaderpacks`, and `saves` folders.
* View local mod JAR files and open the selected build's game folder.

### Java runtime management

* Choose a Java executable manually in Settings.
* Enable automatic download of a compatible Java runtime from Adoptium (Temurin). This option is enabled by default. Windows, macOS, and Linux x64/ARM64 runtimes are selected using the detected operating system and CPU architecture.
* Set the amount of RAM allocated to Minecraft. The available maximum is calculated from detected system memory with a reserve left for the operating system.
* Add extra JVM arguments.

### Accounts

* Create local launcher profiles with a username and password. Passwords are stored as unique salted PBKDF2-HMAC-SHA256 hashes; plaintext passwords are not saved.
* The last selected local profile is remembered on the same computer. The password is not remembered.
* Connect an **Ely.by** profile and launch with its selected Minecraft profile. Two-factor authentication is supported.
* When Ely.by is connected, the launcher can display the player's skin head as the profile avatar.

### Modrinth and Discord

* Open the full Modrinth website in a separate Chromium-based app window. Microsoft Edge, Google Chrome, Brave, or Chromium must be installed.
* Optional Discord Rich Presence can show the current Minecraft activity. Enable it in Settings and keep Discord running.

### Interface and utility features

* English and Russian interface languages.
* Dark and light themes, accent-colour choices, and custom wallpaper.
* Optional falling-snow effect.
* Windows-only interface zoom; changing the zoom restarts the launcher to apply it.
* Optional automatic minimize after Minecraft starts.
* A Console page for launcher status and game output.
* **Report a bug** creates a local text report containing the description, system details, settings, and console output. The report is saved on your computer; it is not sent automatically.
* Smooth opacity transitions for the launcher's own minimize action and automatic minimize after game launch. Restoring the launcher from the taskbar also fades it back in when the desktop supports window transparency. The operating system controls its own minimize animation when the window is minimized directly through the taskbar, so that native minimize action may not use the launcher's fade-out.

## Requirements

* **Java Development Kit (JDK) 17 or newer** to build the source project.
* **Java 17 or newer** to run the built launcher JAR.
* An internet connection to retrieve Minecraft version metadata and download game files. Internet access is also needed for Fabric metadata, automatic Java-runtime downloads, Modrinth, and Ely.by when those features are used.
* A Chromium-based browser (Edge, Chrome, Brave, or Chromium) to open Modrinth in its app window.
* Discord running on the computer to use Discord Rich Presence.

The launcher can download a separate Java runtime for Minecraft when **Automatic Java download** is enabled. This does not remove the Java 17 requirement for building or starting the launcher itself.

## Build and run

Run the commands from the repository's root directory.

### Windows

Build the launcher:

```bat
build.bat
```

The resulting JAR is created at `build\\4DanLauncher.jar`.

Run the launcher directly:

```bat
java -jar build\\4DanLauncher.jar
```

Or use the helper script, which builds and then starts the launcher:

```bat
run.bat
```

### Linux and macOS

Make the scripts executable (once):

```bash
chmod +x build.sh run.sh test.sh
```

Build the launcher:

```bash
./build.sh
```

The resulting JAR is created at `build/4DanLauncher.jar`.

Run the launcher directly:

```bash
java -jar build/4DanLauncher.jar
```

Or build and run in one step:

```bash
./run.sh
```

## Run the self-tests

The repository includes an offline self-test suite.

**Windows:**

```bat
test.bat
```

**Linux and macOS:**

```bash
./test.sh
```

The test scripts compile the application and test sources, then run `com.fourdan.launcher.SelfTest`.
### Additional build details

* Forge (1.7.10 and newer) and OptiFine builds are available when the selected Minecraft version has a compatible loader release; unavailable combinations are disabled in the build picker.
* The Discord application ID is read from `resources/discord.json` (encrypted to keep it out of plain sight; the key ships with the launcher).

## Important account and compatibility notes

### Local profiles are not Microsoft accounts

The built-in registration and login system creates **local launcher profiles**. It is not a Mojang or Microsoft authentication service. Local profiles use Minecraft's offline-profile UUID convention and can be used for single-player and servers that allow offline-mode identities. They are not a substitute for a paid Minecraft account and cannot join servers that require official Microsoft authentication.

### Ely.by authentication and token storage

The launcher uses Ely.by's documented `POST /auth/authenticate` and `POST /auth/refresh` endpoints. The Ely.by password is sent to `https://authserver.ely.by` over HTTPS and is not saved. Session tokens are stored for the current operating-system user using:

* **Windows:** DPAPI-protected data in the launcher data folder.
* **macOS:** Keychain.
* **Linux:** the Secret Service credential store, accessed through `secret-tool`.

The saved access token is refreshed on startup. If the token expires or is revoked, or the operating-system credential store is unavailable, reconnect from the Profile page. On Linux, a Secret Service provider and the `secret-tool` command are needed to persist the Ely.by session.

This build uses Ely.by's documented direct launcher-authentication endpoint rather than embedding an OAuth client secret in a public desktop application. Ely.by skin availability also depends on the server supporting Ely.by's skin/authentication system.

### Supported loaders and features not included

This version supports **Vanilla, Fabric, Forge, and OptiFine**. NeoForge and Microsoft sign-in are not included. The Modrinth button opens the Modrinth website in a separate browser app window; it is not an embedded Modrinth catalogue. Modrinth modpack import and the in-launcher resource-pack, mod-management, and shader-management controls are not active features yet; files can still be managed directly in each build's game directory.

### Platform-specific behaviour

* Interface zoom is available on Windows only and requires a launcher restart to apply.
* Window fade animations require desktop support for native window transparency. If the operating system or desktop compositor does not support it, minimize/restore transitions fall back to the normal window-state change.
* The launcher's own minimize button and the automatic minimize-after-launch setting use the launcher's fade-out. A minimize action initiated directly by the operating system (for example, clicking the taskbar minimize control) is governed by the window manager.

## Data folders and privacy

Launcher data is stored in the current user's application-data directory:

* **Windows:** `%APPDATA%\\4DanLauncher`
* **macOS:** `\~/Library/Application Support/4DanLauncher`
* **Linux:** `\~/.local/share/4dan-launcher`

Minecraft files are stored under the launcher's `.minecraft` directory. Per-build game data is kept separately under `.minecraft/instances`.

The launcher uses local JSON files such as `accounts.json`, `settings.json`, `builds.json`, and `cache.json` for profiles, settings, build definitions, and the last-selected profile/build. Local account passwords are represented by salted hashes, not plaintext. Ely.by session tokens are stored separately through the operating system's credential service (or in a DPAPI-protected Windows file), not in those JSON files.

Bug reports are written to the `reports` subfolder in the launcher data directory. They are not uploaded or sent automatically. Review a report before sharing it.

## API and service references

* [Mojang version metadata](https://piston-meta.mojang.com/mc/game/version_manifest_v2.json)
* [Fabric Meta](https://meta.fabricmc.net/)
* [Adoptium Temurin](https://adoptium.net/temurin/)
* [Modrinth](https://modrinth.com/)
* [Ely.by Minecraft authentication](https://docs.ely.by/en/minecraft-auth.html)
* [Ely.by OAuth documentation](https://docs.ely.by/en/oauth.html)
* [Ely.by authlib-injector instructions](https://docs.ely.by/en/authlib-injector.html)
* [Discord Rich Presence documentation](https://discord.com/developers/docs/activities/rich-presence)

## License

MIT License



Copyright (c) 2027 Frishka



Permission is hereby granted, free of charge, to any person obtaining a copy

of this software and associated documentation files (the "Software"), to deal

in the Software without restriction, including without limitation the rights

to use, copy, modify, merge, publish, distribute, sublicense, and/or sell

copies of the Software, and to permit persons to whom the Software is

furnished to do so, subject to the following conditions:



The above copyright notice and this permission notice shall be included in all

copies or substantial portions of the Software.



THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR

IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,

FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE

AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER

LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,

OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE

SOFTWARE.

## First start and build folders

- A new installation opens a one-time setup (language, colours, memory, profile). To see it again, close the launcher and set `"setupDone": false` in `settings.json`.
- Build folders in `.minecraft/instances` are named after the version and loader, for example `1.21.4` or `1.20.1-Forge`. Older folders are renamed at start-up; their contents are not touched.
