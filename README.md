# Hypercell

**Expand inward.**

Standalone Fabric proof of concept for Minecraft Java 26.3 and Java 25.

From this directory, run `./gradlew.bat runClient` on Windows or
`sh ./gradlew runClient` on macOS/Linux. The development client uses this
project's `run/` directory and its own saves.

In survival, a Warden kill credited to a player has a 5% chance to drop one
Pocket Room Doorway in addition to the usual loot. Looting leaves the chance
at 5%.

1. Create a test world with commands enabled.
2. Run `/pocketrooms give_gateway` and place the doorway on level ground.
3. Right-click the doorway with an empty hand to enter the room.
4. Right-click the doorway inside to return to where you entered. If the saved
   spot is unavailable or unsafe, the exit uses the world's spawn point.

Standard rooms are 16 × 16 × 16 blocks including the protected floor, walls,
and ceiling. Their 14 × 14 × 14 interiors sit inside shells that meet at
chunk boundaries. Existing rooms keep their original size and coordinates.
If the usual landing spot is blocked, the mod searches the whole interior
for supported air. A one-block opening can be entered in a crawling pose.

Each fresh doorway gets a UUID on placement, and its room is built on first
use. New rooms inherit the Overworld, Nether, or End rules and the biome at
the doorway when you first open it. The room still starts empty. Moving an
entrance keeps the room's original dimension and biome. Rooms built before
biome inheritance keep their Void biome until reset. Mine either gateway with a pickaxe
to move it. The room-side gateway can be placed within its own room and still
acts as the exit.

Combine unused doorways of the same size in a crafting grid. Two side by
side double X, two stacked vertically double Y, and a filled 2 × 2 square
doubles both. Two in the same row with one empty cell between them double Z.
A full 3 × 3 doubles all three axes. Crafted doorways can be combined again,
up to 256 blocks on each axis. The tooltip shows the outer size, usable size,
and interior block count. New rooms begin at the pocket dimension's minimum
build height. Rooms beyond 32 × 32 × 16 generate over multiple ticks. Use
their entrance again after the room is ready.

New layouts start at the northwest corner of the pocket dimension's own
world border, rounded inward to a chunk boundary. Rooms fill each row toward
the east and wrap south. The border is visible and can be set independently
for each pocket dimension with `/execute in pocket_rooms:rooms run worldborder`.
Changing a border affects new placements. Existing gateways keep their saved
room coordinates.

If the room-side gateway is lost, use `/pocketrooms recover_gateway` inside
the room. It places a replacement in a clear spot without overwriting your
build. `/pocketrooms exit` also returns you along your entry path. Both
commands are available to regular players.

## Resetting a test world

Have everyone leave the pocket rooms, then run `/pocketrooms reset confirm`.
This clears all room blocks, entities, and buffered items across the three
pocket dimensions. The outside worlds and their doorways stay in place.
Wait for the reset confirmation, then use any outside doorway to create a
fresh room. The layout restarts at the current northwest border corner. The
give and reset commands require operator permissions.

## Hopper automation

Visit a room once to create it. The top and four sides of each gateway
accept items. The bottom is output-only. The inside gateway starts on the
floor, so mine and raise it to leave space for a receiving hopper.

- Outside gateway input → room gateway → inside hopper below.
- Inside gateway input → outside gateway → outside hopper below.

Each direction has its own five-slot buffer. Full buffers back up into the
sending hopper, and buffered items stay with the room when gateways move.
There is one active outside gateway per room for automation. Items share
one input stream so any filters belong in the room's build.

The mod keeps the room's chunk ticking while the outside gateway's chunk is
ticking. The room's ticket expires shortly after the outside gateway stops
ticking. Keep the outside chunk active if the farm needs to run unattended.

Entrances also work inside other rooms. The built-in exit in the inner room
returns you to the room you just came from. Mine and move a doorway between
rooms and the Overworld to keep using the same linked room.

You can rename a doorway in an anvil before placing it or after picking it up.
The name stays with the doorway through placement and pickup. The UUID keeps
the room linked even when you change the name. To inspect the UUID of a placed
doorway, run `/data get block <x> <y> <z> room_id` with commands enabled.

Existing doors keep their rooms, including the original demo doorway. That
doorway can be mined and moved in the same way.

Run `./gradlew.bat build` to build the mod jar in `build/libs/`. Fabric API
is required when installing the jar outside the development client.

Run `./gradlew.bat runClientGameTest` to verify room isolation, save and reload,
anvil renaming, and moving doorways.
