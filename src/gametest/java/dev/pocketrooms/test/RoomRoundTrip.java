package dev.pocketrooms.test;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import org.slf4j.LoggerFactory;

public final class RoomRoundTrip implements FabricClientGameTest {
    private static final BlockPos OUTER_DOORWAY = new BlockPos(0, 201, 3);
    private static final BlockPos INNER_DOORWAY = new BlockPos(4, 65, 2);
    private static final BlockPos ARRIVAL_FLOOR = new BlockPos(4, 64, 5);
    private static final Identifier ROOM = Identifier.fromNamespaceAndPath("pocket_rooms", "rooms");

    @Override
    public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            var server = world.getServer();
            try {
                server.runCommand("fill -2 200 -2 4 200 5 minecraft:stone");
                server.runCommand("setblock 0 201 3 pocket_rooms:doorway");
                server.runCommand("gamemode survival @a");
                server.runCommand("tp @a 0.5 201 0.5 0 0");
                context.waitFor(client -> client.player != null && client.player.blockPosition().equals(new BlockPos(0, 201, 0)));

                useDoorway(context, OUTER_DOORWAY);
                context.waitFor(client -> client.player != null
                    && client.player.level().dimension().identifier().equals(ROOM) && client.player.onGround());
                context.waitFor(client -> client.level.getBlockState(ARRIVAL_FLOOR).is(Blocks.BEDROCK));
                context.waitFor(client -> client.level.getBlockState(new BlockPos(0, 65, 5)).is(Blocks.BARRIER)
                    && client.level.getBlockState(new BlockPos(4, 70, 5)).is(Blocks.BARRIER));
                context.getInput().lookAt(INNER_DOORWAY);
                double startZ = context.computeOnClient(client -> client.player.getZ());
                context.getInput().holdKeyFor(options -> options.keyUp, 6);
                context.waitFor(client -> client.player.onGround() && client.player.getZ() < startZ - 0.25);
                context.takeScreenshot("pocket-room");

                server.runCommand("gamemode creative @a");
                context.waitFor(client -> client.player.isCreative());
                BlockPos floor = context.computeOnClient(client -> client.player.blockPosition().below());
                context.getInput().lookAt(floor);
                context.waitFor(client -> client.hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(floor));
                context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
                context.waitTicks(10);
                server.runOnServer(game -> {
                    var player = game.getPlayerList().getPlayers().getFirst();
                    if (!player.level().getBlockState(floor).is(Blocks.BEDROCK)) {
                        throw new AssertionError("Creative broke the room floor");
                    }
                });

                useDoorway(context, INNER_DOORWAY);
                context.waitFor(client -> client.player != null && client.player.level().dimension().equals(Level.OVERWORLD)
                    && client.player.blockPosition().equals(new BlockPos(0, 201, 0)) && client.player.onGround());
                LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms round trip passed");
            } finally {
                server.runCommand("clear @a");
            }
        }
    }

    private static void useDoorway(ClientGameTestContext context, BlockPos pos) {
        context.getInput().lookAt(pos);
        context.waitFor(client -> client.hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(pos));
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
    }
}
