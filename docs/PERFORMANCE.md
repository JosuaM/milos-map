# Performance

Measured on 2026-12-30 with **Milo’s Map 0.59.0** on **Minecraft 26.4.1** (commit `f5a94634`). All numbers are the median of 3 separate game starts per case.

[← Back to the overview](../README.md)

## Test environment

| Item | Value |
|---|---:|
| Computer | Apple Mac (Mac16,8) |
| Processor | Apple M4 Pro, 12 cores |
| Memory | 24 GB, game limited to 4096 MB |
| Graphics | Apple M4 Pro (Vulkan) |
| Operating system | macOS 27.3 |
| Java | 26.0.2 |
| Game window | 3024 x 1692 pixels, GUI scale 7 |
| Render distance | 12 chunks |
| Frame limit | none (VSync off, limit 260) |
| Fabric Loader / Fabric API | 0.20.1 / 0.170.1+26.4.1 |

## Method

- Every run is a new game with an empty game folder, the same world seed and the same scripted route. Only one map mod is ever loaded.
- The script knows none of the map mods: it uses only their map key, the mouse and the mouse wheel, so all of them get exactly the same input.
- Order of a run: stand, fly 960 blocks in spectator mode, open the map, zoom, drag, zoom again, check memory.
- **Frame times** are taken from every single frame. “Game thread” is the time the main thread works per frame; it is the fairest comparison, because frames per second are also limited by the screen and the graphics card.
- **Loading time** is the time until the open map stops changing: the screen is sampled every tick (about 50 ms) until nothing changes for 2 seconds; the last change counts.
- Settings of all mods are the defaults.

## Without other mods

Only Fabric Loader, Fabric API and the map mod under test.

### Frames per second (higher is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 120 | 120 | 120 |
| flying, 960 blocks | 120 | 120 | 120 |
| standing after the flight | 120 | 120 | 120 |
| opening the map (3 s) | – | 120 | 120 |
| map open | – | 120 | 120 |
| dragging the map | – | 120 | 120 |
| zooming the map | – | 120 | 120 |
| zoomed in close | – | 120 | 120 |
| dragging, close | – | 120 | 120 |
| height slider (cut) | – | 119 | – |

### Game thread per frame in ms (lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 1.34 | 1.45 | 2.38 |
| flying, 960 blocks | 1.58 | 1.84 | 2.67 |
| standing after the flight | 1.29 | 1.43 | 2.16 |
| opening the map (3 s) | – | 1.34 | 2.26 |
| map open | – | 1.54 | 2.42 |
| dragging the map | – | 1.48 | 2.34 |
| zooming the map | – | 1.22 | 2.30 |
| zoomed in close | – | 1.25 | 2.32 |
| dragging, close | – | 1.26 | 2.30 |
| height slider (cut) | – | 1.59 | – |

### 99th percentile frame time in ms (stutter, lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 9.2 | 9.3 | 9.5 |
| flying, 960 blocks | 9.5 | 9.4 | 9.5 |
| standing after the flight | 9.3 | 9.4 | 9.5 |
| opening the map (3 s) | – | 9.9 | 8.8 |
| map open | – | 9.7 | 8.9 |
| dragging the map | – | 9.6 | 8.9 |
| zooming the map | – | 9.6 | 8.9 |
| zoomed in close | – | 9.7 | 9.3 |
| dragging, close | – | 9.8 | 9.3 |
| height slider (cut) | – | 10.5 | – |

### Loading time of the map in ms (lower is better)

| Action | Milo’s Map | Xaero |
|---|---:|---:|
| first opening of the map | 144 | 697 |
| zooming out | 49 | 148 |
| zooming back in | 49 | 149 |
| zooming in close | 448 | 149 |
| zooming back out | 50 | 150 |
| opening the map again | 57 | 699 |

### Start and memory

|  | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| game start to main menu (s) | 7.9 | 7.5 | 8.3 |
| joining the world (s) | 2.9 | 2.9 | 2.8 |
| highest memory use (MB) | 2112 | 4241 | 2167 |
| memory after clean-up (MB) | 520 | 736 | 607 |

## With a full mod set

The maintainer’s everyday mod set (performance, HUD and building tools, list below; without voice chat, which needs a microphone) plus the map mod under test.

### Frames per second (higher is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 120 | 120 | 120 |
| flying, 960 blocks | 120 | 120 | 120 |
| standing after the flight | 120 | 120 | 120 |
| opening the map (3 s) | – | 120 | 120 |
| map open | – | 120 | 120 |
| dragging the map | – | 120 | 120 |
| zooming the map | – | 120 | 120 |
| zoomed in close | – | 120 | 120 |
| dragging, close | – | 120 | 120 |
| height slider (cut) | – | 119 | – |

### Game thread per frame in ms (lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 1.19 | 1.34 | 2.14 |
| flying, 960 blocks | 1.62 | 1.88 | 2.73 |
| standing after the flight | 1.30 | 1.37 | 2.09 |
| opening the map (3 s) | – | 1.38 | 2.30 |
| map open | – | 1.61 | 2.33 |
| dragging the map | – | 1.68 | 2.30 |
| zooming the map | – | 1.16 | 2.24 |
| zoomed in close | – | 1.12 | 2.31 |
| dragging, close | – | 1.29 | 2.26 |
| height slider (cut) | – | 1.46 | – |

### 99th percentile frame time in ms (stutter, lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 9.4 | 9.3 | 9.5 |
| flying, 960 blocks | 9.5 | 9.5 | 9.5 |
| standing after the flight | 9.3 | 9.4 | 9.5 |
| opening the map (3 s) | – | 9.6 | 8.9 |
| map open | – | 9.6 | 8.8 |
| dragging the map | – | 9.6 | 8.8 |
| zooming the map | – | 9.6 | 8.8 |
| zoomed in close | – | 9.8 | 9.2 |
| dragging, close | – | 9.7 | 9.3 |
| height slider (cut) | – | 10.8 | – |

### Loading time of the map in ms (lower is better)

| Action | Milo’s Map | Xaero |
|---|---:|---:|
| first opening of the map | 101 | 698 |
| zooming out | 49 | 149 |
| zooming back in | 49 | 150 |
| zooming in close | 500 | 150 |
| zooming back out | 99 | 149 |
| opening the map again | 51 | 698 |

### Start and memory

|  | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| game start to main menu (s) | 8.0 | 8.2 | 8.9 |
| joining the world (s) | 2.7 | 2.7 | 2.8 |
| highest memory use (MB) | 2110 | 4243 | 2159 |
| memory after clean-up (MB) | 509 | 745 | 609 |

## Simulated weak PC

1.5 GB memory for the game, 2 cores, render distance 6, on a Mac only the efficiency cores. Simulated on the same machine: the graphics card stays the fast one.

### Frames per second (higher is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 29 | 32 | 54 |
| flying, 960 blocks | 30 | 31 | 49 |
| standing after the flight | 29 | 29 | 37 |
| opening the map (3 s) | – | 28 | 33 |
| map open | – | 29 | 31 |
| dragging the map | – | 29 | 30 |
| zooming the map | – | 29 | 30 |
| zoomed in close | – | 30 | 29 |
| dragging, close | – | 29 | 30 |
| height slider (cut) | – | 30 | – |

### Game thread per frame in ms (lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 9.16 | 12.90 | 13.62 |
| flying, 960 blocks | 7.08 | 8.44 | 10.16 |
| standing after the flight | 5.21 | 5.97 | 8.40 |
| opening the map (3 s) | – | 7.60 | 6.19 |
| map open | – | 7.33 | 5.34 |
| dragging the map | – | 7.42 | 5.22 |
| zooming the map | – | 7.02 | 5.01 |
| zoomed in close | – | 6.82 | 4.78 |
| dragging, close | – | 6.21 | 4.83 |
| height slider (cut) | – | 7.42 | – |

### 99th percentile frame time in ms (stutter, lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 110.5 | 83.1 | 64.3 |
| flying, 960 blocks | 74.1 | 73.3 | 73.1 |
| standing after the flight | 70.7 | 73.4 | 73.8 |
| opening the map (3 s) | – | 74.2 | 72.4 |
| map open | – | 72.5 | 71.8 |
| dragging the map | – | 72.4 | 72.0 |
| zooming the map | – | 70.7 | 70.2 |
| zoomed in close | – | 71.0 | 70.8 |
| dragging, close | – | 70.8 | 69.8 |
| height slider (cut) | – | 79.9 | – |

### Loading time of the map in ms (lower is better)

| Action | Milo’s Map | Xaero |
|---|---:|---:|
| first opening of the map | 145 | 436 |
| zooming out | 1193 | 77 |
| zooming back in | 19298 | 51 |
| zooming in close | 5094 | 185 |
| zooming back out | 927 | 200 |
| opening the map again | 104 | 557 |

### Start and memory

|  | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| game start to main menu (s) | 21.7 | 21.8 | 22.4 |
| joining the world (s) | 28.9 | 30.2 | 32.2 |
| highest memory use (MB) | 1191 | 2312 | 1129 |
| memory after clean-up (MB) | 359 | 551 | 408 |

## Network use and disk space (measured with 0.53.2)

Against a map server on the same computer, one player sharing as a member, including caves.

| Situation | Upload | Download |
|---|---:|---:|
| standing still | 0.4 KB/s | 0.1 KB/s |
| building, 4 blocks per second | 0.5 KB/s | 0.3 KB/s |
| walking through new land | 6 KB/s | 1.7 KB/s |
| flying through new land, 33 blocks per second | 16.5 KB/s, peaks 65 KB/s | 5.6 KB/s |
| map open, idle | 0.1 KB/s | 0.1 KB/s |

Disk space: about 0.8 KB per chunk in normal land and 1.6 KB in dense building. An hour of elytra flight over new land is about 100 MB; standing and building needs next to nothing.

## Mods used

Compared against: xaerominimap 26.6.4, xaeroworldmap 1.47.5.

<details><summary>Full list of the run with the mod set</summary>

- fabric-api 0.170.1+26.4.1
- cloth-config 26.4.173
- commandkeys 3.106.0+26.4.1
- durability_alert 1.2-26.4
- fabric-language-kotlin 1.14.4+kotlin.2.5.0
- fabricloader 0.20.1
- forgeconfigapiport 26.4.4
- gammautils 3.2.3
- iris 1.12.5+mc26.4.1
- lithium 0.27.1+mc26.4
- malilib 0.31.1
- milos_map 0.59.0
- minecraft 26.4.1
- mixinextras 0.5.5
- modmenu 22.0.0-rc.3
- pingview 1.8
- shulkerboxtooltip 5.4.4+26.4
- sodium 0.9.4+mc26.4
- soundcontroller 1.4.1-mc26.4
- timechanger 1.1
- ukulib 2.3.0+26.4
- ukus-armor-hud 0.15.0+mc26.4

</details>

## Limits of these numbers

- One computer. Another processor or graphics card gives other numbers; the relation between the mods is more useful than the absolute values.
- A spectator flight in a freshly generated world is not a built-up server.
- Frame rates vary by several percent from run to run; small differences mean nothing.
- Xaero is a separate project by other authors. The comparison shows these versions in this situation, not which mod is better for you.
