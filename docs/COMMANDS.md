# Commands

[← Back to the overview](../README.md) · [Features](FEATURES.md)

Almost everything can also be done with clicks in the map. An incomplete or unknown command is answered by the mod with help; it is never passed on to the Minecraft server.

## For everyone

| Command | What it does |
|---|---|
| `/map` | open the map (same as key **K**) |
| `/map help` | the important commands in chat |
| `/map on` · `/map off` | the whole mod; off records, shows and sends nothing |
| `/map connect [line]` | open the connection screen, or enter a line and start sharing |
| `/map status` | whether sharing runs, and if not, why |
| `/map position on` · `off` | whether others see where you are |
| `/map minimap` | minimap settings |
| `/map lite [on/off]` | lite mode for weak computers (old name: `/map mini`) |
| `/map autojoin [server/off]` | join a server (or your own world) once when the game starts; off by default |
| `/map xaeroimport` | take over Xaero’s map |
| `/map photo` | how to share screenshots |
| `/map report` | preview an error report and send it |
| `/map version` · `/map changelog` · `/map update` | installed version, what is new, install the newest |
| `/map reset` | forget the connection and reset the mod; your map and waypoints stay |

## Shortcuts to panels and lists

These work when typed but are not suggested by the game.

| Command | What it does |
|---|---|
| `/map maps` · `/map maps refresh` | maps you can contribute to |
| `/map world` · `/map world main` · `/map world own` | the world ID the map owner needs; correct a wrong lobby detection |
| `/map point` · `point add [name]` · `point remove <number>` · `point deaths` | your own waypoints; keep death points or not |
| `/map waypoints [set]` | copy a set into Xaero’s Minimap |
| `/map coords [set]` | list positions to copy |
| `/map seed <number>` | world seed, for slime chunks on servers |
| `/map creatures` | creature settings |
| `/map player <name>` | profile of a player |
| `/map tasks` · `/map mail` · `/map history` · `/map stats` | open that panel |
| `/mapstats` · `/mapstats ja` · `/mapstats nein` | clan stats: open, agree, refuse and delete |

## For owners and team of a map

Only suggested while the map server recognises you.

| Command | What it does |
|---|---|
| `/map admin` | administration panel |
| `/map team` | owner, team, players, bans, areas |
| `/map team add` · `remove` · `ban` · `unban` · `revert <player>` | members of the team, bans, take back contributions |
| `/map team member add` · `remove <player>` | members of the map |
| `/map team helper add` · `remove <player>` | helpers |
| `/map team hide <x1> <z1> <x2> <z2> [name]` · `unhide <number>` | deletion zones |
| `/map team lobby` | mark this world as the lobby |
| `/map team worlds <json\|off>` | set worlds and areas |
| `/map team discover on` · `off` | let members connect automatically |
| `/map team key` | new member key (owner only) |
| `/map event start <name>` · `/map event stop` | events |
| `/map lobby set [map]` | set the lobby with the admin key |
