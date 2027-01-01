# Performance

Measured on 2027-01-01 with **Milo’s Map 0.67.0** on **Minecraft 26.4.1** (commit `618ff83b`). Normal cases are the median of 3 separate game starts per case.

[← Back to the overview](../README.md)

## Test environment

| Item | Value |
|---|---:|
| Computer | Apple Mac (Mac16,8) |
| Processor | Apple M4 Pro, 12 cores |
| Memory | 24 GB, normal test heap 8192 MB |
| Graphics | Apple M4 Pro (Vulkan) |
| Operating system | macOS 27.3 |
| Java | 26.0.2 |
| Game window | 3024 x 1692 pixels, GUI scale 7 |
| Render distance | 12 chunks |
| Frame limit | none (VSync off, limit 260) |
| Fabric Loader / Fabric API | 0.20.1 / 0.170.1+26.4.1 |

## Method

- Every run is a new game with an empty game folder, the same world seed and the same scripted gameplay. Only one map mod is ever loaded.
- The script does not teleport through a fixed route: it plays. It walks into a village, breeds animals, builds and breaks blocks by hand, lights TNT, mines with a pickaxe and then uncovers a large area of the map in fast creative flight with direction changes, climbs and dives, the way a player with an elytra would.
- **Other players:** the Fabric Carpet mod places additional fake players in the world. Some stay close together in the village and build and break; others are scattered over the map and keep loading fresh chunks. They create real chunk traffic, real entities and real block changes around the measured player.
- The script knows none of the map mods: it uses only their map key, the mouse and the mouse wheel, so all of them get exactly the same input.
- After the gameplay part the map itself is used the way a player would: opened, dragged in strokes, zoomed in steps, looked at up close, and the height cut is pulled through the world.
- **Frame times** are taken from every single frame. “Game thread” is the time the main thread works per frame; it is the fairest comparison, because frames per second are also limited by the screen and the graphics card.
- **Temporary allocation** is how much memory the whole Java process allocates per second in that situation. High values do not necessarily stay in memory, but they make the garbage collector work.
- **Memory** is sampled every 25 ms inside the game. The peak is the highest heap actually used at one moment, not the sum of separate peaks of different heap areas. “Estimated Java footprint” is heap in use + non-heap in use + direct buffers; it is a lower bound. **Process memory (RSS)** is what the operating system itself reports for the game process, sampled every 500 ms from outside. That is the closest number to what you see in a task manager: it includes everything Java does not count itself (graphics buffers, native code, thread stacks) and it does not shrink immediately when Java frees objects.
- **GC** counts garbage-collection time. When the heap is nearly full, this number and the loading times usually rise before the game actually crashes.
- **Loading time** is the time until the open map stops changing: the screen is sampled every tick (about 50 ms) until nothing changes for 2 seconds; the last change counts.
- Settings of all mods are the defaults.

## Without other mods

Only Fabric Loader, Fabric API and the map mod under test. The normal heap is deliberately larger than the usual default, so the memory limit does not hide the real use.

### Frames per second (higher is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 120 | 120 | 120 |
| village, standing | 120 | 120 | 120 |
| village with animals | 120 | 120 | 120 |
| village with other players | 120 | 120 | 120 |
| building and breaking | 120 | 120 | 120 |
| TNT explosions | 120 | 120 | 120 |
| second TNT wave | 120 | 120 | 120 |
| mining by hand | 119 | 120 | 120 |
| uncovering the map, fast flight 1 | 120 | 120 | 120 |
| uncovering the map, fast flight 2 | 120 | 119 | 119 |
| uncovering the map, fast flight 3 | 119 | 119 | 119 |
| standing after the flight | 120 | 118 | 119 |
| opening the map (3 s) | – | 119 | 120 |
| map open | – | 118 | 118 |
| dragging the map | – | 118 | 119 |
| zooming the map | – | 118 | 119 |
| zoomed in close | – | 118 | 119 |
| dragging, close | – | 119 | 119 |
| height slider (cut) | – | 118 | – |
| playing on after the map | – | 118 | 118 |

### Game thread per frame in ms (lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 1.92 | 2.38 | 3.04 |
| village, standing | 1.81 | 2.44 | 2.97 |
| village with animals | 1.85 | 2.19 | 2.88 |
| village with other players | 1.71 | 2.08 | 2.72 |
| building and breaking | 1.79 | 2.16 | 2.74 |
| TNT explosions | 1.60 | 1.99 | 2.54 |
| second TNT wave | 1.57 | 1.91 | 2.52 |
| mining by hand | 1.49 | 1.74 | 2.34 |
| uncovering the map, fast flight 1 | 1.46 | 1.91 | 2.41 |
| uncovering the map, fast flight 2 | 1.56 | 1.94 | 2.54 |
| uncovering the map, fast flight 3 | 1.57 | 2.02 | 2.61 |
| standing after the flight | 1.32 | 1.62 | 2.27 |
| opening the map (3 s) | – | 1.28 | 2.38 |
| map open | – | 1.29 | 2.34 |
| dragging the map | – | 1.26 | 2.34 |
| zooming the map | – | 1.11 | 2.25 |
| zoomed in close | – | 0.92 | 2.64 |
| dragging, close | – | 0.89 | 2.51 |
| height slider (cut) | – | 1.24 | – |
| playing on after the map | – | 1.96 | 2.58 |

### 99th percentile frame time in ms (stutter, lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 8.6 | 8.6 | 8.6 |
| village, standing | 8.6 | 11.6 | 8.6 |
| village with animals | 8.6 | 8.6 | 8.6 |
| village with other players | 8.6 | 8.7 | 8.7 |
| building and breaking | 8.7 | 8.7 | 8.7 |
| TNT explosions | 8.7 | 8.7 | 8.7 |
| second TNT wave | 8.7 | 9.6 | 10.2 |
| mining by hand | 9.9 | 9.1 | 8.7 |
| uncovering the map, fast flight 1 | 9.0 | 8.8 | 8.8 |
| uncovering the map, fast flight 2 | 8.7 | 8.8 | 8.9 |
| uncovering the map, fast flight 3 | 10.6 | 9.6 | 9.0 |
| standing after the flight | 8.6 | 11.6 | 8.7 |
| opening the map (3 s) | – | 10.1 | 8.7 |
| map open | – | 9.6 | 8.6 |
| dragging the map | – | 9.6 | 8.6 |
| zooming the map | – | 11.6 | 8.6 |
| zoomed in close | – | 16.0 | 9.2 |
| dragging, close | – | 11.1 | 8.7 |
| height slider (cut) | – | 18.4 | – |
| playing on after the map | – | 11.4 | 10.3 |

### Temporary allocation and garbage collection

| Situation | no map, MB/s | Milo, MB/s | Xaero, MB/s | Milo GC ms | Xaero GC ms |
|---|---:|---:|---:|---:|---:|
| standing still | 151 | 298 | 180 | 15 | 0 |
| village, standing | 342 | 415 | 370 | 10 | 10 |
| village with animals | 156 | 183 | 177 | 8 | 10 |
| village with other players | 720 | 772 | 785 | 60 | 39 |
| building and breaking | 1067 | 1129 | 1011 | 112 | 90 |
| TNT explosions | 1258 | 1186 | 1152 | 179 | 156 |
| second TNT wave | 1179 | 1151 | 1169 | 134 | 134 |
| mining by hand | 1115 | 1198 | 1137 | 250 | 210 |
| uncovering the map, fast flight 1 | 1163 | 1213 | 1193 | 510 | 469 |
| uncovering the map, fast flight 2 | 1157 | 1231 | 1222 | 771 | 680 |
| uncovering the map, fast flight 3 | 1261 | 1312 | 1262 | 834 | 696 |
| standing after the flight | 1179 | 1179 | 1194 | 104 | 57 |
| opening the map (3 s) | – | 1197 | 897 | 28 | 37 |
| map open | – | 1137 | 467 | 77 | 48 |
| dragging the map | – | 1151 | 520 | 200 | 174 |
| zooming the map | – | 1251 | 505 | 417 | 214 |
| zoomed in close | – | 1083 | 573 | 110 | 0 |
| dragging, close | – | 1108 | 546 | 227 | 118 |
| height slider (cut) | – | 4957 | – | 256 | – |
| playing on after the map | – | 1219 | 1400 | 303 | 338 |

### Loading time of the map in ms (lower is better)

| Action | Milo’s Map | Xaero |
|---|---:|---:|
| first opening of the map | 114 | 695 |
| zooming out | 48 | 149 |
| zooming back in | 49 | 149 |
| zooming in close | 199 | 149 |
| zooming back out | 98 | 149 |
| opening the map again | 57 | 699 |

### Start and memory

|  | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| game start to main menu (s) | 9.4 | 8.7 | 9.7 |
| joining the world (s) | 3.5 | 3.5 | 3.6 |
| highest heap use (MB) | 6708 | 8176 | 8181 |
| highest reserved heap (MB) | 7088 | 8192 | 8192 |
| highest direct buffers (MB) | 47 | 54 | 52 |
| highest estimated Java footprint (MB) | 6983 | 8453 | 8463 |
| highest process memory RSS (MB) | 7181 | 7720 | 7667 |
| process memory RSS after clean-up (MB) | 4785 | 5801 | 5222 |
| heap after clean-up (MB) | 2687 | 2162 | 2311 |
| estimated footprint after clean-up (MB) | 2939 | 2438 | 2581 |
| garbage collections | 285 | 368 | 330 |
| GC time total (ms) | 3296 | 5709 | 4828 |
| GC share of run time (%) | 1.0 | 1.3 | 1.1 |
| peak thread count | 56 | 88 | 57 |

## With a full mod set

The maintainer’s everyday mod set (performance, HUD and building tools, list below; without voice chat, which needs a microphone) plus the map mod under test.

### Frames per second (higher is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 120 | 120 | 120 |
| village, standing | 120 | 120 | 120 |
| village with animals | 120 | 120 | 120 |
| village with other players | 120 | 120 | 120 |
| building and breaking | 120 | 120 | 120 |
| TNT explosions | 120 | 120 | 120 |
| second TNT wave | 120 | 120 | 120 |
| mining by hand | 120 | 120 | 119 |
| uncovering the map, fast flight 1 | 120 | 120 | 120 |
| uncovering the map, fast flight 2 | 120 | 119 | 119 |
| uncovering the map, fast flight 3 | 119 | 119 | 119 |
| standing after the flight | 118 | 118 | 118 |
| opening the map (3 s) | – | 120 | 120 |
| map open | – | 118 | 120 |
| dragging the map | – | 119 | 119 |
| zooming the map | – | 119 | 119 |
| zoomed in close | – | 118 | 118 |
| dragging, close | – | 119 | 119 |
| height slider (cut) | – | 117 | – |
| playing on after the map | – | 118 | 118 |

### Game thread per frame in ms (lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 1.78 | 2.19 | 2.91 |
| village, standing | 1.93 | 2.48 | 3.01 |
| village with animals | 1.91 | 2.18 | 2.89 |
| village with other players | 1.77 | 2.06 | 2.72 |
| building and breaking | 1.74 | 2.06 | 2.67 |
| TNT explosions | 1.52 | 1.81 | 2.43 |
| second TNT wave | 1.40 | 1.70 | 2.34 |
| mining by hand | 1.48 | 1.73 | 2.39 |
| uncovering the map, fast flight 1 | 1.35 | 1.81 | 2.28 |
| uncovering the map, fast flight 2 | 1.40 | 1.82 | 2.31 |
| uncovering the map, fast flight 3 | 1.35 | 1.84 | 2.31 |
| standing after the flight | 1.16 | 1.34 | 2.09 |
| opening the map (3 s) | – | 1.33 | 2.37 |
| map open | – | 1.31 | 2.34 |
| dragging the map | – | 1.25 | 2.35 |
| zooming the map | – | 1.04 | 2.25 |
| zoomed in close | – | 0.88 | 2.64 |
| dragging, close | – | 0.85 | 2.51 |
| height slider (cut) | – | 1.16 | – |
| playing on after the map | – | 1.82 | 2.32 |

### 99th percentile frame time in ms (stutter, lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 8.5 | 8.6 | 8.5 |
| village, standing | 8.6 | 9.6 | 8.6 |
| village with animals | 8.6 | 8.6 | 8.6 |
| village with other players | 8.6 | 8.6 | 8.6 |
| building and breaking | 8.6 | 8.6 | 8.7 |
| TNT explosions | 8.6 | 8.6 | 8.7 |
| second TNT wave | 8.6 | 8.7 | 8.7 |
| mining by hand | 8.8 | 8.7 | 8.8 |
| uncovering the map, fast flight 1 | 8.6 | 8.6 | 8.7 |
| uncovering the map, fast flight 2 | 8.6 | 8.6 | 8.7 |
| uncovering the map, fast flight 3 | 8.6 | 8.9 | 8.8 |
| standing after the flight | 8.7 | 8.7 | 8.7 |
| opening the map (3 s) | – | 9.6 | 8.7 |
| map open | – | 8.9 | 8.7 |
| dragging the map | – | 9.5 | 8.6 |
| zooming the map | – | 10.1 | 8.7 |
| zoomed in close | – | 10.2 | 9.9 |
| dragging, close | – | 9.8 | 8.6 |
| height slider (cut) | – | 17.3 | – |
| playing on after the map | – | 9.3 | 9.1 |

### Temporary allocation and garbage collection

| Situation | no map, MB/s | Milo, MB/s | Xaero, MB/s | Milo GC ms | Xaero GC ms |
|---|---:|---:|---:|---:|---:|
| standing still | 113 | 249 | 145 | 12 | 0 |
| village, standing | 315 | 380 | 345 | 9 | 30 |
| village with animals | 113 | 135 | 140 | 0 | 0 |
| village with other players | 569 | 642 | 635 | 54 | 28 |
| building and breaking | 771 | 830 | 813 | 84 | 75 |
| TNT explosions | 800 | 805 | 854 | 102 | 115 |
| second TNT wave | 843 | 862 | 832 | 108 | 107 |
| mining by hand | 811 | 902 | 861 | 194 | 228 |
| uncovering the map, fast flight 1 | 859 | 950 | 901 | 379 | 366 |
| uncovering the map, fast flight 2 | 886 | 937 | 900 | 652 | 573 |
| uncovering the map, fast flight 3 | 915 | 982 | 940 | 1010 | 926 |
| standing after the flight | 833 | 911 | 895 | 116 | 80 |
| opening the map (3 s) | – | 922 | 624 | 0 | 0 |
| map open | – | 836 | 476 | 50 | 0 |
| dragging the map | – | 858 | 517 | 239 | 128 |
| zooming the map | – | 946 | 497 | 337 | 133 |
| zoomed in close | – | 805 | 548 | 85 | 32 |
| dragging, close | – | 805 | 529 | 242 | 111 |
| height slider (cut) | – | 4594 | – | 305 | – |
| playing on after the map | – | 1035 | 1025 | 293 | 304 |

### Loading time of the map in ms (lower is better)

| Action | Milo’s Map | Xaero |
|---|---:|---:|
| first opening of the map | 74 | 693 |
| zooming out | 47 | 149 |
| zooming back in | 50 | 149 |
| zooming in close | 249 | 149 |
| zooming back out | 49 | 149 |
| opening the map again | 49 | 699 |

### Start and memory

|  | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| game start to main menu (s) | 9.4 | 9.4 | 10.3 |
| joining the world (s) | 3.5 | 3.5 | 3.3 |
| highest heap use (MB) | 8176 | 8182 | 8181 |
| highest reserved heap (MB) | 8192 | 8192 | 8192 |
| highest direct buffers (MB) | 9 | 8 | 12 |
| highest estimated Java footprint (MB) | 8443 | 8474 | 8471 |
| highest process memory RSS (MB) | 7556 | 7431 | 7721 |
| process memory RSS after clean-up (MB) | 5068 | 5829 | 4988 |
| heap after clean-up (MB) | 1679 | 4584 | 1757 |
| estimated footprint after clean-up (MB) | 1945 | 4878 | 2047 |
| garbage collections | 226 | 321 | 272 |
| GC time total (ms) | 2919 | 5445 | 4435 |
| GC share of run time (%) | 0.9 | 1.2 | 1.0 |
| peak thread count | 65 | 93 | 66 |

## Simulated weak PC

1.5 GB memory for the game, 2 cores, render distance 6, on a Mac only the efficiency cores. Simulated on the same machine: the graphics card stays the fast one.

### Frames per second (higher is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 56 | 52 | 25 |
| village, standing | 116 | 70 | 69 |
| village with animals | 66 | 66 | 34 |
| village with other players | 101 | 59 | 53 |
| building and breaking | 105 | 70 | 62 |
| TNT explosions | 111 | 96 | 74 |
| second TNT wave | 114 | 103 | 85 |
| mining by hand | 105 | 90 | 80 |
| uncovering the map, fast flight 1 | 114 | 105 | 88 |
| uncovering the map, fast flight 2 | 114 | 110 | 102 |
| uncovering the map, fast flight 3 | 113 | 107 | 110 |
| standing after the flight | 119 | 117 | 114 |
| opening the map (3 s) | – | 111 | 120 |
| map open | – | 108 | 118 |
| dragging the map | – | 112 | 118 |
| zooming the map | – | 112 | 118 |
| zoomed in close | – | 118 | 118 |
| dragging, close | – | 117 | 117 |
| height slider (cut) | – | 51 | – |
| playing on after the map | – | 117 | 90 |

### Game thread per frame in ms (lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 10.15 | 8.68 | 21.31 |
| village, standing | 4.96 | 7.38 | 9.60 |
| village with animals | 8.34 | 7.50 | 16.11 |
| village with other players | 6.54 | 10.67 | 12.57 |
| building and breaking | 6.04 | 9.38 | 11.11 |
| TNT explosions | 5.14 | 7.12 | 9.25 |
| second TNT wave | 4.62 | 6.27 | 8.04 |
| mining by hand | 4.78 | 6.38 | 8.20 |
| uncovering the map, fast flight 1 | 3.80 | 5.24 | 7.28 |
| uncovering the map, fast flight 2 | 2.62 | 3.93 | 5.54 |
| uncovering the map, fast flight 3 | 2.63 | 3.21 | 4.99 |
| standing after the flight | 2.51 | 2.77 | 5.26 |
| opening the map (3 s) | – | 4.09 | 3.73 |
| map open | – | 4.07 | 3.55 |
| dragging the map | – | 4.05 | 3.64 |
| zooming the map | – | 2.67 | 3.48 |
| zoomed in close | – | 2.38 | 3.57 |
| dragging, close | – | 2.36 | 3.63 |
| height slider (cut) | – | 3.24 | – |
| playing on after the map | – | 2.98 | 5.22 |

### 99th percentile frame time in ms (stutter, lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | 45.8 | 324.4 | 111.7 |
| village, standing | 19.3 | 71.2 | 37.3 |
| village with animals | 88.6 | 123.9 | 127.4 |
| village with other players | 22.1 | 43.4 | 41.0 |
| building and breaking | 29.2 | 63.3 | 49.1 |
| TNT explosions | 18.7 | 25.0 | 29.8 |
| second TNT wave | 17.2 | 24.1 | 23.7 |
| mining by hand | 33.3 | 46.6 | 39.5 |
| uncovering the map, fast flight 1 | 17.1 | 26.1 | 27.2 |
| uncovering the map, fast flight 2 | 14.9 | 24.4 | 22.5 |
| uncovering the map, fast flight 3 | 13.8 | 25.5 | 18.5 |
| standing after the flight | 13.8 | 17.8 | 15.1 |
| opening the map (3 s) | – | 19.6 | 11.4 |
| map open | – | 28.0 | 15.1 |
| dragging the map | – | 22.6 | 11.9 |
| zooming the map | – | 19.3 | 12.2 |
| zoomed in close | – | 14.7 | 10.6 |
| dragging, close | – | 12.5 | 11.8 |
| height slider (cut) | – | 109.5 | – |
| playing on after the map | – | 15.9 | 60.4 |

### Temporary allocation and garbage collection

| Situation | no map, MB/s | Milo, MB/s | Xaero, MB/s | Milo GC ms | Xaero GC ms |
|---|---:|---:|---:|---:|---:|
| standing still | 66 | 86 | 66 | 44 | 111 |
| village, standing | 53 | 69 | 77 | 106 | 76 |
| village with animals | 156 | 69 | 80 | 190 | 177 |
| village with other players | 81 | 87 | 89 | 235 | 289 |
| building and breaking | 75 | 90 | 74 | 279 | 139 |
| TNT explosions | 71 | 74 | 84 | 178 | 252 |
| second TNT wave | 68 | 78 | 79 | 253 | 206 |
| mining by hand | 96 | 110 | 106 | 429 | 327 |
| uncovering the map, fast flight 1 | 112 | 117 | 124 | 1599 | 1343 |
| uncovering the map, fast flight 2 | 107 | 101 | 97 | 1524 | 1141 |
| uncovering the map, fast flight 3 | 120 | 125 | 113 | 3165 | 1558 |
| standing after the flight | 80 | 75 | 105 | 91 | 137 |
| opening the map (3 s) | – | 78 | 70 | 193 | 0 |
| map open | – | 85 | 70 | 90 | 0 |
| dragging the map | – | 152 | 74 | 693 | 183 |
| zooming the map | – | 118 | 70 | 736 | 268 |
| zoomed in close | – | 68 | 73 | 55 | 53 |
| dragging, close | – | 65 | 78 | 295 | 154 |
| height slider (cut) | – | 289 | – | 3112 | – |
| playing on after the map | – | 89 | 328 | 242 | 1663 |

### Loading time of the map in ms (lower is better)

| Action | Milo’s Map | Xaero |
|---|---:|---:|
| first opening of the map | 340 | 18677 |
| zooming out | 48 | 147 |
| zooming back in | 58 | 154 |
| zooming in close | 3519 | 149 |
| zooming back out | 1057 | 150 |
| opening the map again | 61 | 644 |

### Start and memory

|  | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| game start to main menu (s) | 22.6 | 23.1 | 23.4 |
| joining the world (s) | 29.3 | 30.1 | 29.1 |
| highest heap use (MB) | 1523 | 1533 | 1521 |
| highest reserved heap (MB) | 1536 | 1536 | 1536 |
| highest direct buffers (MB) | 11 | 7 | 12 |
| highest estimated Java footprint (MB) | 1758 | 1789 | 1771 |
| highest process memory RSS (MB) | 2577 | 2637 | 2599 |
| process memory RSS after clean-up (MB) | 2534 | 2511 | 2549 |
| heap after clean-up (MB) | 815 | 1271 | 1196 |
| estimated footprint after clean-up (MB) | 1046 | 1532 | 1448 |
| garbage collections | 153 | 355 | 198 |
| GC time total (ms) | 10214 | 20844 | 14586 |
| GC share of run time (%) | 2.7 | 4.2 | 3.0 |
| peak thread count | 38 | 64 | 40 |

## What happens when memory gets tight

“Finished” means that the whole scripted route reached its end and wrote a result. A missing result is therefore part of the measurement, not hidden. Peak use is compared with the Java heap limit; the process memory is what the operating system reports for the whole game process.

| Setup | Case | finished runs | peak heap MB | peak heap % of limit | peak process memory MB | GC ms | GC % | FPS uncovering | game thread uncovering ms | first map open ms | zoom close ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 4 GB heap | no map mod | 1/1 | 4093 | 99.9 | 5292 | 6441 | 1.9 | 119 | 1.51 | – | – |
| 4 GB heap | Milo’s Map | 1/1 | 4089 | 99.8 | 5342 | 11199 | 2.5 | 119 | 2.03 | 95 | 100 |
| 4 GB heap | Xaero | 1/1 | 4093 | 99.9 | 5302 | 9664 | 2.2 | 119 | 2.55 | 696 | 149 |
| 2 GB heap | no map mod | 1/1 | 2046 | 99.9 | 3212 | 10726 | 3.2 | 120 | 1.48 | – | – |
| 2 GB heap | Milo’s Map | 1/1 | 2046 | 99.9 | 3358 | 26616 | 6.0 | 119 | 2.15 | 112 | 149 |
| 2 GB heap | Xaero | 0/1 | – | – | – | – | – | – | – | – | – |
| weak PC, 1.5 GB heap | no map mod | 3/3 | 1523 | 99.2 | 2577 | 10214 | 2.7 | 114 | 3.80 | – | – |
| weak PC, 1.5 GB heap | Milo’s Map | 3/3 | 1533 | 99.8 | 2637 | 20844 | 4.2 | 105 | 5.24 | 340 | 3519 |
| weak PC, 1.5 GB heap | Xaero | 3/3 | 1521 | 99.0 | 2599 | 14586 | 3.0 | 88 | 7.28 | 18677 | 149 |

Read it this way: a high peak alone is not bad. It becomes bad when GC time rises sharply, loading becomes much slower, frames stutter, or the run does not finish.

## Overall scorecard

| Area | better in this test | measured as |
|---|---:|---:|
| memory footprint | Xaero | real process memory (RSS) left after clean-up in the normal 8 GB runs |
| work while uncovering the map | Milo’s Map | game-thread milliseconds per frame |
| opening the map | Milo’s Map | milliseconds until the picture is stable |
| zooming in close | Xaero | milliseconds until the picture is stable |
| temporary allocation while dragging | Xaero | MB/s allocated temporarily |
| tight memory | Xaero | total GC milliseconds on the simulated weak PC |

This scorecard is deliberately simple; the tables above contain the actual numbers and the cases where the difference is small.

## Conclusion in plain terms

- **Memory:** with the normal 8 GB heap both mods let Java grow to the ceiling before the collector steps in, so the peak says little. What counts is what stays: after clean-up the operating system still saw **5801 MB** of process memory with Milo’s Map against **5222 MB** with Xaero. In this test memory use is **a clear weakness** for Milo’s Map.
- **Main-thread work while uncovering the map:** Milo’s Map needed **1.91 ms per frame**, Xaero **2.41 ms**. That is about **21% less work** for Milo’s Map. On this fast machine both often reach the frame limit, so this number matters more than the FPS number.
- **Opening the map:** Milo’s Map was ready after **114 ms** on first opening and **57 ms** when opened again; Xaero needed **695 ms** and **699 ms**. This is a clear strength of Milo’s Map in this test.
- **Zooming in close:** Milo’s Map needed **199 ms**, Xaero **149 ms**. This detailed close view is one of Milo’s Map’s weak points: it draws real block shapes and therefore costs more time.
- **Why memory pressure happens:** while dragging the open map, Milo’s Map temporarily allocated about **1151 MB/s**, Xaero about **520 MB/s**. Temporary allocation is what forces the garbage collector to work when the heap is small.
- **When the heap is limited:** at 4 GB the finishing counts were no map mod 1/1, Milo’s Map 1/1, Xaero 1/1; at 2 GB they were no map mod 1/1, Milo’s Map 1/1, Xaero 0/1. The exact GC and loading numbers are in the pressure table above.
  A detail worth reading twice: at 2 GB Xaero’s game did not finish at all — its log filled with out-of-memory errors — while Milo’s Map slowed down under heavy garbage collection but reached the end. Milo’s Map holds its map data in a way the collector can drop under pressure; that costs collector time, but the game survives.
- **On the simulated weak PC:** total GC time was **20844 ms** with Milo’s Map and **14586 ms** with Xaero. That shows how much harder the smaller heap has to work.

**Bottom line:** In this test Milo’s Map is stronger in **main-thread work while uncovering and opening speed** and weaker in **zooming in close and memory use**. The practical rule: with enough heap, use the detailed map without hesitation — it is lighter on the game thread and much faster to open. The price is temporary allocation: when memory gets tight, the collector has to work through zooming, dragging and the height cut. One result stands out: at the tightest heap Xaero’s game died of out-of-memory errors while Milo’s Map, despite heavy garbage collection, kept running to the end — being able to drop cached data under pressure is what saved it.

### Ganz einfach auf Deutsch

- **Kurz gesagt:** Milo’s Map ist in diesem Test stark bei **weniger Arbeit im Spielfaden und schnelleres Öffnen** und schwach bei **langsameres Nahzoomen und mehr RAM**. Auf einem normalen Rechner mit genug RAM merkst du von den Schwächen fast nichts: Die Karte ist schneller auf und das Spiel hat weniger Arbeit.
- **Und wenn der RAM ganz voll ist?** Genau dann passiert etwas Überraschendes: Xaero ist bei 2 GB einfach abgestürzt (Speicher alle), Milo’s Map ist zwar spürbar langsamer geworden, lief aber bis zum Ende durch. Milo kann nämlich Kartenbilder im Notfall wegwerfen und neu bauen.
- **Die wichtigste Baustelle:** beim Zoomen, Verschieben und Höhenregler weniger Speicher verbrauchen. Nicht das normale Spielen ist das Problem, sondern die detaillierte Kartenarbeit.

## Network use of the shared map

Milo’s Map sharing the world with twelve other players on a copy of the real map server software, everything on this computer: nothing touched the public server. The twelve mates behave like real players — most build and break close together in the village, some are scattered over the map and keep loading fresh chunks, so the measured player receives their positions, their map columns and the overview images like on a real server. Upload and download are counted inside the mod itself.

| Situation | upload KB/s | download KB/s |
|---|---:|---:|
| standing still | 15.6 | 5.5 |
| village with other players | 17.4 | 4.7 |
| building and breaking | 8.9 | 1.7 |
| TNT explosions | 11.5 | 0.5 |
| mining by hand | 12.1 | 7.2 |
| uncovering the map, fast flight 2 | 12.1 | 4.0 |
| uncovering the map, fast flight 3 | 13.6 | 11.7 |
| standing after the flight | 14.7 | 2.6 |
| map open | 19.0 | 0.5 |
| dragging the map | 8.2 | 0.5 |
| height slider (cut) | 1.6 | 278.8 |

Xaero has no shared map of this kind, so there is nothing to compare on the other side.

## Mods used

Compared against: xaerominimap 26.6.4, xaeroworldmap 1.47.5.

<details><summary>Full list of the run with the mod set</summary>

- fabric-api 0.170.1+26.4.1
- carpet 26.4.1+v261219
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
- milos_map 0.67.0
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
- The world is freshly generated; a years-old built-up server with hundreds of players would load the map mods harder.
- The other players are Carpet fake players: they load chunks and change blocks like real players, but they cause no real network traffic inside the game, because everything happens on one computer.
- Frame rates vary by several percent from run to run; small differences mean nothing.
- Process memory (RSS) is read every 500 ms from the operating system. It is the fairest total-memory number available, but it counts shared and graphics memory the way the OS does, which can differ slightly from a task manager on another system.
- Xaero is a separate project by other authors. The comparison shows these versions in this situation, not which mod is better for you.
