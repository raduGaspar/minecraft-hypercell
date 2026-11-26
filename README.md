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

All doorways in this prototype open the same demo room. There is no farm capture
or copying. The custom dimension uses Minecraft's flat generator with no terrain
layers. Minecraft handles collision and cross-dimension teleportation. The mod
creates the shell and stores each player's return location using Fabric's
persistent attachment API.

Run `./gradlew.bat build` to build the mod jar in `build/libs/`. Fabric API
is required when installing the jar outside the development client.

Run `./gradlew.bat runClientGameTest` to verify the round trip in a fresh
Minecraft test world, including survival movement and Creative floor protection.
