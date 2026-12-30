# Technical details and contributing

[← Back to the overview](README.md)

## Build

Java 25 (JDK).

```
./gradlew build            # jar in build/libs/
./gradlew selfTest         # core without Minecraft
./gradlew build selfTest -Pcurseforge   # CurseForge edition, jar in build/curseforge/libs/
./gradlew runClientGameTest   # real game, opens a window briefly
```

Only the newest Minecraft version is supported (`minecraft_version` in `gradle.properties`). Code that depends on the version lives in `src/mc<version>/java`.

## Layout

| Path (below `src/main/java/io/github/josuam/milosmap/`) | Content |
|---|---|
| `core/` | storage format, drawing of the map, height cuts, Xaero import; needs no Minecraft classes |
| `share/` | connection to the map server (`share/core/` without Minecraft) |
| `commands/` | the `/map` commands |
| `MapScreen`, `panel/` | the map screen and its panels |
| `minimap/`, `radar/`, `waypoints/`, `tasks/`, `inbox/`, `drawing/`, `trail/`, `stats/`, `photos/`, `report/` | one package per feature |

Outside of it: `src/gametest/` (tests in the real game), `src/optik/` (draws a recorded world without the game), `src/vergleich/` (speed comparison, see [Performance](docs/PERFORMANCE.md)).

## How the parts work together

The mod records the surface as seen from above, chunk by chunk, into its own files. Drawing happens on background threads; the game thread only takes copies. With a line, changes go over a WebSocket to the map server (a Cloudflare Worker), which checks the areas and hands them to the website and to other mods. The server side is in [milos-map-server](https://github.com/JosuaM/milos-map-server).

## Reporting bugs and ideas

- In the game: `/map report` shows everything it would send and then sends it.
- Or open an [issue](https://github.com/JosuaM/milos-map/issues) with your Minecraft version, mod version (`/map version`) and what you did.

This repository is mirrored from a development tree; every change appears here as a new commit. Pull requests are therefore taken over by hand, not merged directly. Code comments are partly German.
