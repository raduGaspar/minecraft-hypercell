# Pocket Rooms

Standalone Fabric proof of concept for Minecraft Java 26.3 and Java 25.

From this directory, run `./gradlew.bat runClient` on Windows or
`sh ./gradlew runClient` on macOS/Linux. The development client uses this
project's `run/` directory and its own saves.

1. Create a test world with commands enabled.
2. Run `/give @s pocket_rooms:doorway` and place the doorway on level ground.
3. Right-click the doorway with an empty hand to enter the room.
4. Right-click the doorway inside to return to where you entered. If the saved
   spot is unavailable or unsafe, the exit uses the world's spawn point.

The room has an 8 × 8 floor, five blocks of headroom, a bedrock walking surface,
and barrier walls and ceiling. The shell and exit reject ordinary player block
breaking, including in Creative. Operator commands retain their normal powers.

Each newly placed doorway gets a UUID and opens its own room. The room is built
on first use. All rooms share one void dimension, and the world saves the
mapping from each UUID to its room's coordinates. To inspect a new doorway's
UUID, run `/data get block <x> <y> <z> room_id` with commands enabled.

Doorways already placed in a demo save still open the original shared room at
its original coordinates, with its contents intact. Leave those doorways in
place to keep using the original room. Any additional doorway you place opens
a separate room.

Run `./gradlew.bat build` to build the mod jar in `build/libs/`. Fabric API
is required when installing the jar outside the development client.

Run `./gradlew.bat runClientGameTest` to verify survival movement, Creative
floor protection, return trips, separate rooms, and routing after save and reload.
