# Arclight Launcher Discord Rich Presence

Arclight Launcher publishes Rich Presence through the official Discord Social SDK and the Discord app installed and
signed in on the same Android device. No Discord login, bot, OAuth token, or account linking is required.

The Developer Portal application is **Arclight Launcher** with application ID
`1581345049021648978`. Set the Arclight logo as that application's icon in the Developer Portal.

## What friends see

Every activity is named **Arclight Launcher** and uses the public Arclight logo as its large image.

| Launcher / game state | Details | State |
|---|---|---|
| Launcher open | Launcher open | Browsing profiles |
| Launching | Launching Minecraft | Minecraft version and mod loader |
| Loading | Playing Minecraft | Starting · Minecraft version |
| Main menu | Playing Minecraft | Main menu · Minecraft version |
| Singleplayer | Playing Minecraft | Singleplayer · Minecraft version |
| LAN host | Playing Minecraft | Multiplayer · LAN · Minecraft version |
| Multiplayer server | Playing Minecraft | Multiplayer · Minecraft version |

The elapsed timer starts when the launcher opens or when the game process starts. No profile, world, player, or
server name/address is published. Multiplayer status does not include server icons, server pings, player counts,
party data, or MOTD. No activity buttons are sent.

## Logo

The large presence image uses the Arclight logo stored at
`app/src/main/res/drawable-nodpi/arclight_logo.png` in this public repository. Discord requires this image URL to be
publicly reachable over HTTPS. The Developer Portal application icon should use the same Arclight logo.

## How the place is detected

The game process reads Minecraft's log:

- `Connecting to <host>, <port>` → Multiplayer. The host and port are used only to classify the scene and are never
  included in the presence.
- `Preparing level "<name>"` or `Starting integrated minecraft server version` → Singleplayer. The world name is
  not published.
- LAN hosting log messages → Multiplayer · LAN. The world name is not published.
- Main-menu, disconnect, and world-exit messages update the displayed state.

## Processes and troubleshooting

Only one process talks to Discord at a time. The launcher publishes its home activity, releases the SDK connection
when the game starts, and the game process takes over after a short delay. Exiting the game clears its activity.

For presence to appear:

- Install Discord on the same phone and sign in.
- In Discord, enable Settings → Activity privacy → **Share your activity**.
- Keep the Rich Presence switch enabled in Arclight Launcher's Settings → Discord.
- The application name comes from the Discord Developer Portal and should remain **Arclight Launcher**.
