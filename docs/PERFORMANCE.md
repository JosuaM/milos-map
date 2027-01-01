# Performance

Measured on 2027-01-01 with **Milo’s Map 0.67.0** on **Minecraft 26.4.1** (commit `probe`). Normal cases are the median of 1 separate game starts per case.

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
| Fabric Loader / Fabric API | 0.20.1 / 0.169.4+26.4.1 |

## Method

- Every run is a new game with an empty game folder, the same world seed and the same scripted route. Only one map mod is ever loaded.
- The script knows none of the map mods: it uses only their map key, the mouse and the mouse wheel, so all of them get exactly the same input.
- Order of a run: stand, fly 960 blocks in spectator mode, open the map, zoom, drag, zoom again, use the height cut, clean up memory.
- **Frame times** are taken from every single frame. “Game thread” is the time the main thread works per frame; it is the fairest comparison, because frames per second are also limited by the screen and the graphics card.
- **Temporary allocation** is how much memory the whole Java process allocates per second in that situation. High values do not necessarily stay in memory, but they make the garbage collector work.
- **Memory** is sampled every 25 ms. The peak is the highest heap actually used at one moment, not the sum of separate peaks of different heap areas. “Estimated Java footprint” is heap in use + non-heap in use + direct buffers. It is a useful lower bound, not the exact process memory of the operating system.
- **GC** counts garbage-collection time. When the heap is nearly full, this number and the loading times usually rise before the game actually crashes.
- **Loading time** is the time until the open map stops changing: the screen is sampled every tick (about 50 ms) until nothing changes for 2 seconds; the last change counts.
- Settings of all mods are the defaults.

## Without other mods

Only Fabric Loader, Fabric API and the map mod under test. The normal heap is deliberately larger than the usual default, so the memory limit does not hide the real use.

### Frames per second (higher is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | – | 87 | – |
| flying, 960 blocks | – | 87 | – |
| standing after the flight | – | 90 | – |
| opening the map (3 s) | – | 89 | – |
| map open | – | 90 | – |
| dragging the map | – | 90 | – |
| zooming the map | – | 89 | – |
| zoomed in close | – | 90 | – |
| dragging, close | – | 90 | – |
| height slider (cut) | – | 89 | – |

### Game thread per frame in ms (lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | – | 2.24 | – |
| flying, 960 blocks | – | 3.71 | – |
| standing after the flight | – | 1.86 | – |
| opening the map (3 s) | – | 1.33 | – |
| map open | – | 1.19 | – |
| dragging the map | – | 1.22 | – |
| zooming the map | – | 1.62 | – |
| zoomed in close | – | 1.07 | – |
| dragging, close | – | 1.22 | – |
| height slider (cut) | – | 1.80 | – |

### 99th percentile frame time in ms (stutter, lower is better)

| Situation | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| standing still | – | 20.1 | – |
| flying, 960 blocks | – | 27.7 | – |
| standing after the flight | – | 22.2 | – |
| opening the map (3 s) | – | 21.2 | – |
| map open | – | 22.0 | – |
| dragging the map | – | 21.2 | – |
| zooming the map | – | 24.5 | – |
| zoomed in close | – | 17.0 | – |
| dragging, close | – | 24.4 | – |
| height slider (cut) | – | 21.2 | – |

### Temporary allocation and garbage collection

| Situation | no map, MB/s | Milo, MB/s | Xaero, MB/s | Milo GC ms | Xaero GC ms |
|---|---:|---:|---:|---:|---:|
| standing still | – | 76 | – | 0 | – |
| flying, 960 blocks | – | 469 | – | 190 | – |
| standing after the flight | – | 86 | – | 0 | – |
| opening the map (3 s) | – | 153 | – | 0 | – |
| map open | – | 77 | – | 0 | – |
| dragging the map | – | 80 | – | 0 | – |
| zooming the map | – | 681 | – | 52 | – |
| zoomed in close | – | 42 | – | 0 | – |
| dragging, close | – | 36 | – | 0 | – |
| height slider (cut) | – | 1326 | – | 65 | – |

### Loading time of the map in ms (lower is better)

| Action | Milo’s Map | Xaero |
|---|---:|---:|
| first opening of the map | 405 | – |
| zooming out | 140 | – |
| zooming back in | 157 | – |
| zooming in close | 58 | – |
| zooming back out | 102 | – |
| opening the map again | 141 | – |

### Start and memory

|  | no map mod | Milo’s Map | Xaero |
|---|---:|---:|---:|
| game start to main menu (s) | – | 10.3 | – |
| joining the world (s) | – | 2.4 | – |
| highest heap use (MB) | – | 3310 | – |
| highest reserved heap (MB) | – | 3392 | – |
| highest direct buffers (MB) | – | 52 | – |
| highest estimated Java footprint (MB) | – | 3537 | – |
| heap after clean-up (MB) | – | 1003 | – |
| estimated footprint after clean-up (MB) | – | 1231 | – |
| garbage collections | – | 85 | – |
| GC time total (ms) | – | 780 | – |
| GC share of run time (%) | – | 0.6 | – |
| peak thread count | – | 60 | – |

## Conclusion in plain terms


**Bottom line:** In this test Milo’s Map is stronger in **nothing decisive** and weaker in **nothing decisive**. The practical rule is simple: with enough heap, use the detailed map without hesitation; with a small heap, watch GC time and zoom loading, because detailed tiles, close-up 3D rendering and the height cut are the first places where memory pressure becomes visible. Xaero remains the safer minimalist choice when memory is very tight.

### Ganz einfach auf Deutsch

- **Kurz gesagt:** Milo’s Map ist in diesem Test stark bei **nichts Entscheidendes** und schwach bei **nichts Entscheidendes**. Mit genug RAM ist das meist kein Problem. Wenn der RAM voll ist, räumt Java ständig auf: Dann werden besonders nahes Zoomen, Verschieben und der Höhenregler langsam oder ruckelig.
- **Die wichtigste Baustelle:** beim Zoomen, Verschieben und Höhenregler weniger Speicher verbrauchen. Nicht das normale Fliegen ist das Problem, sondern die detaillierte Kartenarbeit.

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

Compared against: –.

<details><summary>Full list of the run with the mod set</summary>

- fabric-api 0.169.4+26.4.1
- fabricloader 0.20.1
- milos_map 0.67.0
- minecraft 26.4.1
- mixinextras 0.5.5

</details>

## Limits of these numbers

- One computer. Another processor or graphics card gives other numbers; the relation between the mods is more useful than the absolute values.
- A spectator flight in a freshly generated world is not a built-up server.
- Frame rates vary by several percent from run to run; small differences mean nothing.
- The estimated Java footprint is not exactly the process memory shown by the operating system. It is deliberately transparent and reproducible instead.
- Xaero is a separate project by other authors. The comparison shows these versions in this situation, not which mod is better for you.
