# Privacy and security

[← Back to the overview](README.md)

The mod only watches. It never moves the player, clicks, changes the inventory or otherwise plays for you, and it sends no gameplay packets to the Minecraft server.

## What leaves your computer

| When | What | Who can see it |
|---|---|---|
| No line entered | No map data. | – |
| No line, joining a multiplayer server | The mod may download the public list of maps of this project and the directories listed there. No Minecraft name, UUID or key is sent; the contacted servers see your internet address, as with any connection. | – |
| You click a connection offer | Proof of your Minecraft account (Mojang’s player certificate), so the map server can give you a personal line. | the map server |
| Connecting | The mod version and a fingerprint of its jar file, so a map server can accept only unmodified releases. | the map server |
| Sharing is on | Block name, height and biome colour of what you see (never pictures), your Minecraft name and UUID. | inside public areas everyone, elsewhere members of the map |
| Sharing is on, caves | Blocks underground and inside buildings, also what was recorded earlier. | members of the map only |
| Sharing is on, position | Your position and whether you are away (AFK: one yes/no after three minutes without input, never which keys). `/map position off` turns it off. | members everywhere; in public areas everyone |
| Maps that offer history | Your own placed and broken blocks, coarse movement (at most one point every 15 seconds), death points, time of day of the world. | you and the team of the map |
| You write or draw | Messages and drawings. **Messages are not private:** the team of the map can read all of them (every look is logged), and after two days unread they may be passed on to Discord. | members / team |
| Photos | A screenshot, only after you agree, with place and viewing direction. | those who see the map |
| Clan stats | Counted values, only after you agree (`/mapstats`). Saying no deletes them. | members |
| `/map report` | First shown to you in full, sent only when you press Send: versions, player name, mod list, system and graphics information, settings, your note and the end of the game log (keys, tokens, IP addresses, e-mail addresses, chat lines and user folders removed; server or player names may remain). Kept for seven days. | owner and team of the map, developer |

Nothing is read or sent from **lock zones** of a map, or from worlds the map owner has not allowed. The operator of the map server is responsible for the data on it; the author of the mod has no access to a map server that is not their own.

## Other connections

- **Updates:** once per game start the mod reads `download/fassung.json` from this repository on GitHub. It downloads only when you click the button or run `/map update`, checks the SHA-256 sum and swaps the file after the game has closed. A map server cannot make the mod download anything.
- **Map in the game:** while a line is set, map tiles are loaded from the map server and its website like a browser would, with a daily limit of requests.

## Where your data lives locally

The map is stored in `<Minecraft>/milos-map/`, pictures in its `exports/` folder, your connection line in `<Minecraft>/config/`. Do not share that folder of the config with others.

## Reporting a security problem

Please open an [issue](https://github.com/JosuaM/milos-map/issues) with the title “Security” **without details**. The maintainer will ask you for them privately. Only the newest release is fixed.
