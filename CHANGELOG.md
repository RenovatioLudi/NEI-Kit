# Changelog

## 0.1.1
Fixes where the port behaved differently from NEI Kit.

- Ctrl+V takes materials from storage network terminals NEI can pull from, not only from AE2 with the mod on the server.
- Shift with NEI's pull key leaves out what the Preparation Area already holds.
- Double-clicking a stack in your inventory also gathers it from the Preparation Area, and a stack shared by two recipes is gathered in full.
- Shift-clicking the area's crafting result crafts only what fits in your inventory. Ctrl with the drop key drops one craft.
- Holding Ctrl+V pulls once.
- A bucket is used up by one recipe; only containers that can give up part of their fluid are shared between recipes. Editing the chain cancels a pull that is waiting for a machine.
- A step that needs something another step hands back, such as an empty bucket, waits for it.
- A fluid in the crafting plan shows its name and picture instead of "Air".
- Recipe categories from other mods are kept by their ID, so hidden categories and assigned machines survive a change of language.
- Settings have tooltips.
- The Preparation Area can also be opened from NEI's recipe screen.

## 0.1.0
- First version, ported from NEI Kit 1.3.3: the crafting plan on the HUD and on your local network, machine markers, pulling only craftable materials, the Preparation Area, and ordering and hiding recipe tabs.
- AE2 support, optional: Ctrl+V takes craftable materials from ME terminals, ME crafting terminals use the Preparation Area's items first, and AE2's missing marks in JEI count them.
