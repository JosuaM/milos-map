# Milo’s Map

**A map for Minecraft that a whole group builds together.** Play with the mod, and what you see appears on a shared web map and in the game, for everybody on the same map.

Client-side [Fabric](https://fabricmc.net/) mod for Minecraft Java **26.4.1**. Nothing to install on the Minecraft server.

**[Download](download/)** · [Features](docs/FEATURES.md) · [Commands](docs/COMMANDS.md) · [Privacy & security](SECURITY.md) · [Performance](docs/PERFORMANCE.md) · [Server owners](docs/SERVER-OWNERS.md) · [Changelog](CHANGELOG.md) (German)

![A village drawn by Milo’s Map, seen from above](bilder/dorf.jpg)

## What you get

| | |
|---|---|
| **Shared web map** | Changed blocks show up on the website within about a second. |
| **Map in the game** | Press **K**. Zoom from the whole area down to single blocks, in 3D when close. |
| **Minimap** | Round or square, stepless zoom, with players, waypoints and creatures. |
| **Caves and rooms** | A height slider cuts the map open. Shared caves are visible to members of the map only. |
| **Spawn light** | Marks red where monsters can spawn. |
| **Group tools** | Waypoints, tasks, drawings, messages, events and history. |
| **Huge pictures** | Save any rectangle as a PNG with up to 128 pixels per block. |
| **Xaero import** | Take over the map you already have. |

All of it in detail: [Features](docs/FEATURES.md).

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) 0.20.0 or newer for Minecraft 26.4.1, and the [Fabric API](https://modrinth.com/mod/fabric-api). Minecraft needs Java 25 (the official launcher brings it).
2. Put `milos-map.jar` from [`download/`](download/) into your `mods` folder.
3. Start the game and press **K**.

The mod tells you in chat when there is a newer version; `/map update` installs it. It was formerly called *High Resolution Map Picture*: remove the old jar, settings and maps move over on the first start.

## Join a shared map

- **You are a member of a map:** join the server. The mod offers the connection in chat; click it.
- **You got a line from the owner:** type `/map connect`, paste the line, done. The line contains your key, so do not pass it on.

Without a line the mod works as a private map on your computer.

> **Before you share:** block names, heights and colours of what you see go to the map server, also underground and outside the public areas (there only members see it). Your position is shown to the others; `/map position off` turns that off. Everything that leaves your computer is listed in [Privacy & security](SECURITY.md).

## Your own web map

Want a live web map for your own server? [**milos-map-server**](https://github.com/JosuaM/milos-map-server) sets up the website and the map server in your own free Cloudflare account (instructions in German).

## Technical details

The source code is public and in this repository. How it is built, tested and laid out: [Contributing](CONTRIBUTING.md). Speed, memory and loading times compared with Xaero: [Performance](docs/PERFORMANCE.md).

## Disclaimer

Milo’s Map is free software and comes **“as is”, without any warranty**. To the extent the law allows, the author is not liable for damage or other consequences of using it, including lost data or a ban from a Minecraft server.

- **You are responsible for following the rules of the server you play on.** Check whether maps, radar and cave views are allowed there.
- Server owners can [switch features off](docs/SERVER-OWNERS.md). That only works with the unmodified mod; the source is open, so anyone can change it. The author has no control over modified copies and is not responsible for them.
- Not affiliated with Mojang, Microsoft or Xaero.

*Deutsch:* Nutzung auf eigene Gefahr, ohne Gewähr. Für die Regeln des Servers ist jeder Spieler selbst verantwortlich. Für veränderte Kopien der Mod haftet der Autor nicht. Die gesetzliche Haftung bei Vorsatz und grober Fahrlässigkeit bleibt unberührt.

## License

MIT, see [LICENSE](LICENSE).
