# NEI Kit

[![CurseForge downloads](https://cf.way2muchnoise.eu/1899633.svg)](https://www.curseforge.com/minecraft/mc-mods/nei-kit-modern)

A quality of life mod ported from [ChromaPIE's NEI Kit](https://github.com/ChromaPIE/nei-kit) (version 1.3.3, for Minecraft 1.7.10) to Minecraft 1.20.1 (Forge, Fabric) and 1.21.1, 26.1.2, 26.2, 26.3 and 26.4 (NeoForge, Fabric). Not affiliated with its author or the GTNH team.

## Requirements
The client needs NEI Rewrite 1.5.0 or newer. Without NEI Rewrite, only hiding recipe tabs works.

The server side is optional. Install the mod there as well to use the Preparation Area and to have machine markers count what is already in a machine's inputs (a modded machine's item slots only from within 8 blocks, tanks from up to 64). Fabric also needs Fabric API (0.92.0 or newer on 1.20.1).

## Following a crafting tree
Open the crafting tree of an NEI bookmark group and turn on the inventory snapshot. The HUD then lists the remaining steps in order:

- Red: a base material you still have to gather.
- Green: you can craft this now.
- Yellow: materials are missing.
- Purple: ready, using materials from the Preparation Area.
- Blue: the remaining steps can all be done at a crafting table with what you have.

Markers in the world point at nearby machines that can run each step.

If you turn on "Share crafting plan" in the settings, the mod also serves the plan as a web page for a phone or another computer on your local network, and prints the address in chat when you join a world.

## Pulling materials
In a container NEI can pull from, point at a bookmarked crafting chain and press Ctrl+V (Ctrl with NEI's pull key) to take only the materials for the steps you can craft now.

## AE2
AE2 is optional. It is supported on 1.20.1 (Forge, Fabric), 1.21.1 (NeoForge) and 26.1.2, 26.2 and 26.3 (NeoForge). With it:

- Ctrl+V works on ME terminals. It counts what the network stores and takes what the craftable steps need. The mod has to be on the server.
- ME crafting terminals use the Preparation Area's items before the network's, both when a recipe is put into the grid and when the grid is restocked as you craft.
- In JEI's recipe screen, AE2's missing marks count the Preparation Area's items.

## Preparation Area
A storage area for materials, kept with your player, including through death. Open it with the chest button in the bottom left of a container screen; on NEI's recipe screen the button is in the row next to NEI's own. Put plain chests in its chest slot to give it room: 27 slots per chest, up to 32 chests. Materials pulled from a chest, shulker box or ME terminal go there first; Ctrl-click the button to send them to your inventory first, or only there. You can craft in it with the stored items.

## Commands and settings
`/neikit` opens the settings and `/neikit help` lists the commands. Settings are saved in `config/neikit.properties`.

To choose which machines are marked, look at one and use `/neikit handler assign <category>`, then `/neikit handler manual_assign true` to mark only assigned blocks. `recipetabs.order` puts recipe tabs first and `recipetabs.hidden` hides them, by ID. The IDs are listed in `config/neikit-recipe-tabs.txt`.

## Not in this port
The GregTech multiblock features are left out. NEI's autocrafting cannot use what is in the Preparation Area, except on AE2's crafting terminals. AE2 has no build for Fabric after 1.20.1, and none yet for the 26.4 version this mod targets.

## Building
You need a Java 25 JDK, Python 3 and NEI Rewrite's development jars (`notenoughitems-DEV-<mc>-<loader>.jar`, built from its source). Point `NEI_DEV_DIR` at the folder that has them.

`tools/build.sh all` builds every version and puts the jars in `dist/dev/`. `tools/build.sh 26.2` builds one. The script runs Gradle offline, so on a new machine first fetch the dependencies for each version: `python3 tools/sync.py 26.2`, then `./gradlew build` in `Versions/26.2`.

License: MIT, like the original.
