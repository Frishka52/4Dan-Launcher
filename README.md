# 4Dan Launcher

A Java desktop launcher for Minecraft: Java Edition, built as a clean restart of the earlier Python prototype. The UI is inspired by the supplied dark/purple launcher reference. The Java project does not import or reuse the Python implementation.

## Build and run

**Requirements:** An internet connection is needed to retrieve Minecraft metadata, game files, Modrinth projects, Fabric metadata, and (when selected) Ely.by support files.

## Included features

* **Local launcher profiles:** register and sign in with a local username/password. Passwords are stored as unique salted PBKDF2-HMAC-SHA256 hashes, never as plaintext. The last selected local profile is restored on the next start; the password is not stored. Existing 2.0 installs with exactly one profile are migrated automatically; with multiple profiles, sign in once to choose the one to remember. The in-game UUID is generated using Minecraft's offline-profile convention.
* **Minecraft versions:** retrieve the official Mojang version manifest, choose releases or snapshots, create named builds, download the client JAR, libraries, assets, and logging configuration, and verify newly downloaded files with their published hashes.
* **Vanilla and Fabric:** each build has its own game directory and its own `mods`, `resourcepacks`, `shaderpacks`, and `saves` folders. Fabric metadata is read from Fabric Meta and the selected loader is included in the launch classpath.
* **Modrinth web app:** opens the full `https://modrinth.com/` website in a separate Chromium app-mode window without tabs or an address bar. Microsoft Edge, Google Chrome, Brave or Chromium must be installed. The previous in-launcher Modrinth API catalogue is no longer the main Modrinth page.
* **Ely.by:** connect an Ely.by profile, launch using its selected profile and access token, and load `authlib-injector` automatically. The Ely.by session is saved to the operating system credential store (Windows DPAPI, macOS Keychain, or Linux Secret Service via `secret-tool`) and refreshed on startup. The password itself is never saved.
* **Discord Rich Presence:** optional desktop IPC activity. Enable presence in Settings; the Application ID is a source-code constant in `src/com/fourdan/launcher/LauncherFrame.java` (`DISCORD\_APPLICATION\_ID`). Replace the placeholder string near the top of that file with your numeric ID from the Discord Developer Portal, then rebuild. The launcher checks Discord's IPC `READY` handshake, searches the documented IPC locations, retries once after a stale connection, and writes useful errors to the Console. Discord must be running.
* **Settings:** Russian/English labels, dark/light palette, accent choices, custom wallpaper, RAM allocation based on detected physical memory (with a reserve for the operating system), custom Java executable, extra JVM arguments, Discord presence toggle, and minimize-after-launch setting.
* **Console:** launch status and game output are shown in the Console page.

## Important account and compatibility notes

### Local 4Dan profiles are not Microsoft accounts

The built-in registration/login is a **local launcher profile**, not a Mojang/Microsoft authentication service. Vanilla local profiles work for single-player and servers that allow offline-mode identities. They are not a substitute for a paid Microsoft/Minecraft account and cannot join servers that require official Microsoft authentication.

### Ely.by

The launcher uses Ely.by's documented `POST /auth/authenticate` protocol. The Ely.by password is sent only to `https://authserver.ely.by` over HTTPS and is not saved. The access and client tokens are stored in the current OS user's secure credential store. On startup, the launcher calls `POST /auth/refresh` to rotate the access token; if the saved token has been revoked/expired or the credential store is unavailable, reconnect from Profile. Two-factor authentication is supported by retrying with the Ely.by one-time code.

Ely.by's documentation recommends OAuth 2.0 as the more secure/user-friendly flow. Their OAuth code exchange requires an application `client\_secret`; embedding a private secret in a public desktop launcher is not safe, so this build uses the documented direct launcher authentication endpoint instead. Ely.by skin availability also depends on the server supporting Ely.by's skin/authentication system.

### Supported loaders and Java

This version implements Vanilla and Fabric. Forge, NeoForge, OptiFine, automatic Java-runtime downloads, Microsoft sign-in, and Modrinth modpack import are not included. Minecraft versions declare their Java requirement; the launcher checks the selected Java executable and reports when it is too old. Select a compatible Java executable in Settings when your system default is unsuitable.

### Discord

Create a Discord application and copy its Application ID into the `DISCORD\_APPLICATION\_ID` constant near the top of `src/com/fourdan/launcher/LauncherFrame.java`. Replace `PASTE\_YOUR\_DISCORD\_APPLICATION\_ID\_HERE` with the numeric ID, keep the quotation marks, rebuild the JAR, and enable Discord in Settings. Rich Presence will only appear while the Discord desktop app is running and local IPC is available.

## Data folders

* Launcher data/configuration: `%APPDATA%\\4DanLauncher` on Windows, `\~/Library/Application Support/4DanLauncher` on macOS, and `\~/.local/share/4dan-launcher` on Linux.
* Minecraft files and per-build folders are stored under the launcher's data directory in `.minecraft`.
* `accounts.json`, `settings.json`, `builds.json`, and `cache.json` are ordinary JSON files. `cache.json` stores the last selected local profile ID. Ely.by tokens are not written to JSON; they are stored with the operating system credential service (or, on Windows, in a DPAPI-encrypted file).

## API references

* [Mojang version metadata](https://piston-meta.mojang.com/mc/game/version_manifest_v2.json)
* [Modrinth API: Search projects](https://docs.modrinth.com/api/operations/searchprojects/)
* [Ely.by Minecraft authentication](https://docs.ely.by/en/minecraft-auth.html)
* [Ely.by OAuth documentation](https://docs.ely.by/en/oauth.html)
* [Ely.by authlib-injector instructions](https://docs.ely.by/en/authlib-injector.html)
* [Discord Rich Presence documentation](https://discord.com/developers/docs/activities/rich-presence)

