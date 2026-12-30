# Performance

[← Back to the overview](../README.md)

> **These numbers are from version 0.53.2 (28 December 2026).** Later versions draw the 3D map differently. A new measurement, with loading times, a full mod set and the time until a change shows on the website, replaces this page.

## Test environment

| Item | Value |
|---|---|
| Computer | MacBook Pro (Apple M4 Pro) |
| Processor | Apple M4 Pro, 12 cores |
| Memory | 24 GB |
| Graphics | Apple M4 Pro (built in) |
| Operating system | macOS |
| Game | Minecraft 26.4.1, Fabric Loader, Fabric API; no other mods |
| Window | 1920 × 1080 |
| Render distance | 12 chunks |

## Method

Every run is a new game with the same world seed and the same scripted route: stand, fly 960 blocks in spectator mode, open the map, drag, zoom. Only one map mod is loaded at a time. Two to three runs per case, median. The weather was not fixed in these runs; it was the same for all mods.

**Game thread per frame** is the time the main thread works for one frame. It is the fairest comparison, because frames per second are also limited by the screen. All cases reached about 120 frames per second.

## Game thread per frame in ms (lower is better)

| Situation | no map mod | Xaero | Milo’s Map 0.53.2 |
|---|---:|---:|---:|
| standing still | 1.75 | 3.28 | 2.08 |
| flying | 2.02 | 3.48 | 2.40 |
| map open | 1.68 | 2.44 | 1.68 |
| dragging the map | 1.68 | 2.41 | 1.51 |
| zooming the map | 1.62 | 2.34 | 1.56 |
| zoomed in close (3D), standing | 1.52 | 2.36 | 1.77 |
| zoomed in close (3D), dragging | 1.49 | 2.30 | 1.64 |
| height slider | – | – | 2.71 |

Runs vary by about 0.2 ms (Xaero while standing by 1.2 ms).

## Memory

| | no map mod | Xaero | Milo’s Map 0.53.2 |
|---|---:|---:|---:|
| used after clean-up (MB) | 522 | 613 | 757 |
| allocated per second while zooming (MB/s) | 60 | 17 | 198 |

**Where Xaero is better:** while zooming and using the height slider Milo’s Map works on background threads (about 150 % of one core, up to 620 % on the slider; Xaero about 20 %) and it needs about 140 MB more memory. In return it draws with lighting and in 3D.

## Simulated weak PC

Not a real computer: 1.5 GB memory for the game, 2 cores, render distance 6, only the efficiency cores of the Mac. The graphics card stays the fast one. Two runs per case; frames per second (game thread per frame in ms).

| Situation | no map mod | Xaero | Milo’s Map 0.53.2 |
|---|---:|---:|---:|
| standing still | 110 (4.6) | 76 (9.3) | 92 (5.3) |
| flying | 116 (3.5) | 101 (6.4) | 110 (4.1) |
| map open | 116 (3.0) | 118 (3.6) | 104 (3.7) |
| dragging the map | 116 (3.1) | 119 (3.5) | 109 (3.7) |
| zooming the map | 116 (3.1) | 120 (3.4) | 86 (4.5) |
| zoomed in close (3D), standing | 119 (2.7) | 118 (3.3) | 114 (3.8) |

## Network use per player

Measured against a map server on the same computer, one player sharing as a member, including caves.

| Situation | Upload | Download |
|---|---:|---:|
| standing still | 0.4 KB/s | 0.1 KB/s |
| building, 4 blocks per second | 0.5 KB/s | 0.3 KB/s |
| walking through new land | 6 KB/s | 1.7 KB/s |
| flying through new land, 33 blocks per second | 16.5 KB/s, peaks 65 KB/s | 5.6 KB/s |
| map open, idle | 0.1 KB/s | 0.1 KB/s |

## Disk space

About 0.8 KB per chunk in normal land and 1.6 KB in dense building. An hour of elytra flight over new land is about 100 MB; standing and building needs next to nothing.

## Limits of these numbers

One computer, a freshly generated world instead of a built-up server, and Xaero in one particular version. The relation between the cases is more useful than the absolute values.
