# Features

[← Back to the overview](../README.md) · [Commands](COMMANDS.md)

Only one key is set from the start: **K** opens the map. All other keys can be assigned under Options → Controls → Key Binds.

## Map in the game

- Drag to move, scroll (or two fingers on a touchpad) to zoom. Close up you see the real block textures and, with **3D look**, real block shapes, water with depth and light at night. It looks like your resource pack.
- Overworld, Nether (roof and below it) and End; a height range can be shown on its own.
- **Height slider:** cuts the map open at any level, with roofs off, rooms and caves below. Places nobody has seen stay black.
- Lighting with soft shadows, biome borders and names, age of chunks, sun and moon with the world time.
- Zoomed out, blocks keep their texture grain instead of turning into flat colour.
- **Spawn light** (map settings, next to the biomes): marks red where no block light reaches, so monsters can spawn there at night. The map stays flat meanwhile. Not available in the Nether.
- **Search** for players, places, waypoints and biomes. Click a head to follow a player.
- Right-click: copy or share coordinates, waypoint, task, render a picture.
- Several worlds behind one server address (lobby, side worlds) each get their own map.

## Minimap

Round, square or in between; border colour, size and position as you like. Rotates with your view, can show a chunk grid, slime chunks, biome, light level and time. Hold a key to enlarge it. Underground it follows your height. Close up it is 3D like the big map. Zoom is stepless (slider or mouse wheel in the minimap settings), and for the text lines below you can set the size and switch the box behind them off.

## Creatures

Monsters, animals, villagers and (if you like) items appear with their faces on map and minimap, always smaller than player heads. Choose kinds, heads or dots, size and height range.

## Shared map

- What changes on the surface inside the public areas of the map appears on the website within about a second; what you explore elsewhere is kept for members.
- One line can serve several maps of the same server (for example a main map and an event map).
- The in-game map shows the shared map, other players and their waypoints; members also see caves others have seen.
- **Lite mode** (`/map lite`) for weak computers: no own map and no lighting; position and block changes keep running.
- A call for help to the members when you die and stay still.
- A shared map can be set to accept only the unmodified original mod; other copies are refused. Since the source is open, this is a hurdle, not a guarantee.

## Group tools

- **Waypoints:** shared sets and your own private ones, with categories and symbols from any block or item, marks in the world, temporary sets, restore of deleted points. A set can be copied into Xaero’s Minimap; your own Xaero waypoints are never overwritten.
- **Tasks:** “I’ll do it” and checking off, a list next to your inventory or pinned to the screen.
- **Drawing:** pen, line and rectangle, also offline and on group boards.
- **Inbox:** messages between members (not private, see [Privacy](../SECURITY.md)).
- **Events:** the team starts one; the task list shows up and deaths appear in chat.
- **History:** your routes, blocks, chests and deaths, on your computer; export as CSV.
- **Clan stats:** rankings, profiles and events, only after you agree.
- **Photos:** after a screenshot you can put it on the map. The small camera symbols can be hidden in the waypoint panel.

## Pictures

Save any rectangle as a PNG with 1 to 128 pixels per block, plus a `.json` file. A gallery inside the game shows them with zoom and full screen. Saved rectangles can be a goal: the mod shows where gaps remain.

| Area in blocks | Pixels at 128 px per block | File size (about) | Render time (about) |
|---|---|---|---|
| 168 × 233 | 21,504 × 29,824 (641 megapixels) | 78 MB | 19 seconds (measured) |
| 1,000 × 1,000 | 128,000 × 128,000 (16 gigapixels) | 2 GB | 8 minutes (estimated) |
| 10,000 × 10,000 | 1,280,000 × 1,280,000 | 200 GB | more than half a day (estimated) |

> **Do not open huge pictures with ordinary programs.** Photo viewers, browsers and file previews can freeze or crash on pictures of this size. Use the gallery inside the mod or a viewer made for gigapixel images, or render with 8 to 32 pixels per block.

## Xaero

The first time you join a server for which Xaero’s World Map already has a map, the mod takes it over: surface, cave layers, floors inside houses and biomes. It only fills what your map has never seen. Friends that Xaero receives from a server are shown too; these positions stay on your computer.

## Own map without a server

Everything above works without a line except the shared parts: your own map, waypoints, death points, pictures, history and drawings stay on your computer.
