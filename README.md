<div align="center">
  <img src="docs/assets/readme-banner.svg" alt="Arclight Launcher — Minecraft: Java Edition on Android" width="100%">
  <br>
  <strong>Your Minecraft instances, friends and worlds — together on Android.</strong>
  <br><br>
  <a href="#getting-started">Getting started</a> ·
  <a href="#cs-friends">CS Friends</a> ·
  <a href="#build-information">Build information</a> ·
  <a href="#licence--credits">Licence</a>
</div>

<br>

Arclight Launcher is a Minecraft: Java Edition launcher built for phones. It brings instance management, touch controls, content and multiplayer tools into one landscape interface.

> **Version 1.0** · Android 8.0 or later · ARM64 device

---

> **Migration note:** the source in this repository has had embedded service credentials removed. CS Friends, the live server directory and related online features are unavailable or limited until a secure service configuration is designed. The copied older APK predates this cleanup; see [security and migration notes](SECURITY-MIGRATION.md).

## At a glance

| | |
| --- | --- |
| **Your instances** | Create separate profiles for different Minecraft versions, loaders, Java runtimes and renderer settings. Loader options include Fabric, Quilt, Forge and NeoForge. |
| **Mods & packs** | Browse Modrinth and CurseForge for mods, modpacks, resource packs and shaders, or manage your own files. |
| **Made for touch** | Adjust the on-screen controls, use the virtual mouse, or connect a keyboard, mouse or gamepad. |
| **Accounts** | Microsoft, Ely.by, custom authentication and offline accounts are available. Server authentication requirements vary. |
| **Game tools** | Manage worlds and backups, record gameplay, check logs and tune graphics from the launcher. |
| **Appearance & presence** | Personalize profiles and account appearance, and use the optional Discord Rich Presence integration. |
| **Server directory** | Browse server cards, see available status information and join with your selected Java instance. |

Compatibility and performance depend on the device, Minecraft version, mods and renderer. Some features require internet access or extra downloads.

## CS Friends

CS Friends is the launcher's social and world-sharing hub. The CS account is separate from the Minecraft account you use to play. Its service is shared with CS Launcher Plus; cross-launcher features depend on service availability and compatibility.

### Friends and presence

- Create a CS account, sign in, change your password or sign out.
- Share your friend code, send requests, accept or decline requests, and remove friends.
- See friends grouped by hosting, online and offline status. Available presence can show their world and game version.
- Pin friends and use the inbox and notification bell for activity. The friends panel is available in the launcher and in the game menu.

### Chat and invites

- Send direct text messages and reply to a particular message.
- Share a screenshot or a photo from your gallery; open and save received photos.
- Send a world invite to one friend or invite all friends while hosting. Invites and hosting notifications can offer a **Join** action.
- Receive notifications for friend requests, invites and returning hosts. Chat notifications are limited to pinned friends and depend on Android notification permissions.

Chat photos are uploaded to a public storage location so they can be shared; don't send sensitive pictures. Joining and notifications depend on the friends service, network and device settings.

### Share a world

1. Open a single-player world to LAN in Minecraft.
2. Choose **Host World** from the in-game banner or the CS menu.
3. Choose an available address and relay, then invite friends or copy the address.

Opening to LAN alone does **not** automatically publish the world. Hosting starts only when you choose it.

- **Relays:** choose CS Relay or e4mc; the launcher includes a fallback path when a relay is unavailable.
- **Addresses:** CS Relay offers username or custom subdomain choices, plus an option to lock a name to a CS account. e4mc assigns its own address.
- **Host controls:** copy the address, invite friends, view guests, kick a player, stop sharing or retry a failed connection.
- **Access options:** anyone with the address, friends only or invited players. These rules match player names; offline names can be impersonated, so don't treat them as strong identity verification.
- **Player limit:** up to 12 players including the host. A version translator may be set up when supported; it doesn't guarantee compatibility between every version or mod.

World hosting depends on the relay, network and account configuration. The current live CS Relay connection has not been verified end-to-end on Android. **24/7 hosting is not available**; the related screen is informational only. Custom MOTD and server-icon controls are disabled in this edition.

## Getting started

1. Build Arclight Launcher from this repository, or check [Releases](https://github.com/Xeirlo1/PublicFork/releases) for an APK.
2. Install and open Arclight Launcher.
3. Add a Minecraft account, create an instance and choose a version.
4. Install the instance and select **Play**. To use CS Friends, create or sign in to a CS account as well.

This source repository is public; an APK is available only when a release has been published. Arclight Launcher currently uses application ID `pro.cslauncher.x` and installs separately from older package IDs. Accounts and private files are not transferred automatically—keep the old app and back up your worlds before moving anything.

## Build information

The Arclight Android APK is built by [GitHub Actions](.github/workflows/android.yml). The workflow uses JDK 17, Android SDK 34, NDK r26d and CMake; it restores pinned runtime, renderer and engine payloads before compiling. A clean checkout alone does not include those generated assets.

The main workflow runs core and app tests, Android API checks and lint, then builds and verifies a signed release APK. A successful main-branch build publishes **only the APK** to GitHub Releases. Future builds require private payload-read and signing secrets, as described in [security and migration notes](SECURITY-MIGRATION.md). Release access follows repository visibility. Documentation-only commits can use `[skip ci]` when no build is needed.

| Directory | Contents |
| --- | --- |
| `app/` | Android interface and platform integration |
| `core/` | Launcher core, profiles, installation and tests |
| `hostagent/` | Java world-hosting agent |
| `relay-server/` | CS Relay server source |
| `tools/` | Build tools, native tooling and server directory panel template |
| `docs/` | Architecture, compatibility and feature notes |

Some older documents describe earlier builds; the workflow is the source of truth for the current build configuration.

## Current limitations

- **Execute JAR** currently runs headless Java programs only. It does not yet provide graphical Forge, Fabric or OptiFine installer windows.
- A complete folder-picker import from CSL2 / CS Launcher Plus is not yet available.
- Minecraft 26.2 can encounter an LWJGL mismatch with mods such as Sodium. The launcher reports the mismatch; a matching Android LWJGL 3.4.1 component is still pending.
- The Starling-based CS Engine is not playable yet. The existing engine remains separate from that work.

A successful build is not a substitute for testing on a physical device. Back up important worlds before changing launchers, versions or loaders.

## Licence & credits

Arclight Launcher is a modified build based on **CS Launcher X by Craft Studio Team**. For original project material that the team has the right to license, the intended terms are [GNU GPL v3](LICENSE) with the [Craft Studio Team attribution notice](LICENSE-NOTICE.md). Distributors of covered launchers must keep the source available to their recipients under the GPL and preserve a clear in-app credit.

Third-party components retain their own licences. The inherited source, bundled SDKs and combined distribution still need a rights and licence-compatibility review before the whole project is publicly released as open source; see the [licence notice](LICENSE-NOTICE.md) and [dependency credits](docs/DEPENDENCIES_AND_LICENSES.md).

---

<div align="center">
  <strong>Arclight Launcher</strong><br><sub>Includes work from CS Launcher X by Craft Studio Team.</sub><br>
  <sub>CS Launcher X is independent and is not affiliated with Mojang or Microsoft. Minecraft is a trademark of Mojang Synergies AB.</sub>
</div>
