# Hypercell

**Expand inward.**

Minecraft Java Edition **26.3** | **Fabric** with Fabric API | **Java 25**

## Features

- Player-credited Warden kills have a 5% chance to drop a doorway. Looting leaves the chance at 5%.
- Right-click a placed doorway to enter. The inner gateway returns you along your entry path. Mine gateways with a pickaxe to move them and use an anvil to rename the entrance.
- Rooms start empty and keep the dimension rules and biome of their entrance at first use. Their protected shells sit in rows within the Hypercell dimension's own world border.
- Craft matching unused doorways into rooms up to **256 x 256 x 256**. The item tooltip shows the outer and usable dimensions.
- Hoppers move items in both directions. Gateways accept input on the top and sides and output through the bottom. An active exterior gateway keeps its room ticking.

## Commands

- `/hypercell exit` - Leave your current Hypercell room.
- `/hypercell recover_gateway` - Replace a lost inner gateway from inside a Hypercell room.
- `/hypercell give_gateway` - **Development and testing, operator-only.** Give yourself a doorway.
- `/hypercell reset confirm` - **Development and testing, admin-only.** Clear all Hypercell rooms and item buffers once everyone leaves. Exterior gateways stay in place.
- `/data get block <x> <y> <z> room_id` - Inspect a placed doorway's room ID. Requires operator permissions.
- `/execute in pocket_rooms:rooms run worldborder set <size>` - Set the border of Hypercell's Overworld dimension. Use `pocket_rooms:rooms_nether` or `pocket_rooms:rooms_end` for the other two. Requires operator permissions.

The development and testing commands are also available in release builds with the listed permissions.

## Running

```text
# Windows
.\gradlew.bat build
.\gradlew.bat runClient
.\gradlew.bat runClientGameTest

# macOS / Linux
./gradlew build
./gradlew runClient
./gradlew runClientGameTest

# The build writes the mod JAR to build/libs/.
# The development client keeps its saves under run/.
```
