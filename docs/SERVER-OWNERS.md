# For server owners: switching features off

[← Back to the overview](../README.md)

Send players a **system message** (plugin, function, command block or console `tellraw`) that contains a code. A code is a word with `§` in front of every letter, so the message looks empty. It lasts until the player joins a world again; send it on every join. Player chat is never read.

| Word | Switches off |
|---|---|
| `milonomap` | map and minimap |
| `milonominimap` | minimap |
| `milonoradar` | all creatures |
| `milonomonsters` · `milonoanimals` · `milonovillagers` · `milonoitems` | one kind of creature |
| `milonocave` | view below a ceiling, height slices and cave map |
| `milono3d` | 3D look of map and minimap |
| `milonoores` | ores (they look like the stone around them) |
| `milonochests` | chests (barrels and shulker boxes look like planks) |
| `milonosigns` | signs |
| `milonobanners` | banners |
| `milonoheads` | heads and skulls |
| `milonoswitches` | buttons, levers, pressure plates and tripwire |
| `milonowaypoints` | waypoints, death points and marks in the world |
| `milonoplayers` | other players on the map |
| `milonoslime` | slime chunks |
| `milofair` | creatures, cave view and slime chunks |
| `milonetherfair` | allows the cave view in the Nether despite the above |
| `miloreset` | allows everything again |

Example (no radar):

```
/tellraw @a {text:"§m§i§l§o§n§o§r§a§d§a§r"}
```

Xaero’s codes (`fairxaero`, `nominimap`, `resetxaero`, `…netherisfair`) and status effects are honoured too, so servers that already restrict Xaero restrict Milo’s Map in the same way.

This relies on the player’s program: it keeps honest players fair and cannot stop a modified one.
