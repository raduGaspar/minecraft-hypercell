package dev.pocketrooms.test;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import org.slf4j.LoggerFactory;

public final class RoomRoundTrip implements FabricClientGameTest {
    private static final BlockPos OUTER_DOORWAY = new BlockPos(0, 201, 3);
    private static final BlockPos FIRST_NEW_DOORWAY = new BlockPos(2, 201, 3);
    private static final BlockPos SECOND_NEW_DOORWAY = new BlockPos(4, 201, 3);
    private static final BlockPos INNER_DOORWAY = new BlockPos(4, 65, 2);
    private static final BlockPos ARRIVAL_FLOOR = new BlockPos(4, 64, 5);
    private static final BlockPos MARKER = new BlockPos(2, 65, 5);
    private static final Identifier ROOM = Identifier.fromNamespaceAndPath("pocket_rooms", "rooms");
    private static final Identifier DOORWAY = Identifier.fromNamespaceAndPath("pocket_rooms", "doorway");

    @Override
    public void runTest(ClientGameTestContext context) {
        TestWorldSave save;
        try (var world = context.worldBuilder().create()) {
            save = world.getWorldSave();
            var server = world.getServer();
            try {
                server.runCommand("fill -2 200 -2 4 200 5 minecraft:stone");
                server.runCommand("setblock 0 201 3 pocket_rooms:doorway");
                // A doorway from a pre-upgrade save has a block state and no block entity.
                server.runOnServer(game -> game.overworld().removeBlockEntity(OUTER_DOORWAY));
                server.runCommand("gamemode survival @a");
                server.runCommand("tp @a 0.5 201 0.5 0 0");
                context.waitFor(client -> client.player != null && client.player.blockPosition().equals(new BlockPos(0, 201, 0)));

                rightClickBlock(context, OUTER_DOORWAY);
                context.waitFor(client -> client.player != null
                    && client.player.level().dimension().identifier().equals(ROOM) && client.player.onGround());
                context.waitFor(client -> client.level.getBlockState(ARRIVAL_FLOOR).is(Blocks.BEDROCK));
                context.waitFor(client -> client.level.getBlockState(new BlockPos(0, 65, 5)).is(Blocks.BARRIER)
                    && client.level.getBlockState(new BlockPos(4, 70, 5)).is(Blocks.BARRIER));
                server.runCommand("execute in pocket_rooms:rooms run setblock 2 65 5 minecraft:diamond_block");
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

                rightClickBlock(context, INNER_DOORWAY);
                context.waitFor(client -> client.player != null && client.player.level().dimension().equals(Level.OVERWORLD)
                    && client.player.blockPosition().equals(new BlockPos(0, 201, 0)) && client.player.onGround());

                placeDoorway(context, server, FIRST_NEW_DOORWAY);
                placeDoorway(context, server, SECOND_NEW_DOORWAY);
                visitRoom(context, server, FIRST_NEW_DOORWAY, 32, Blocks.AIR, true);
                visitRoom(context, server, SECOND_NEW_DOORWAY, 64, Blocks.AIR, false);
            } finally {
                server.runCommand("clear @a");
            }
        }

        try (var world = save.open()) {
            var server = world.getServer();
            visitRoom(context, server, SECOND_NEW_DOORWAY, 64, Blocks.AIR, false);
            visitRoom(context, server, FIRST_NEW_DOORWAY, 32, Blocks.GOLD_BLOCK, false);
            visitRoom(context, server, OUTER_DOORWAY, 0, Blocks.DIAMOND_BLOCK, false);
        }
        LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms isolation and save/reload passed");
    }

    private static void placeDoorway(ClientGameTestContext context, TestServerContext server, BlockPos doorway) {
        teleportToEntrance(context, server, doorway, 2);
        server.runCommand("give @a pocket_rooms:doorway");
        context.waitFor(client -> !client.player.getMainHandItem().isEmpty());
        rightClickBlock(context, doorway.below());
        server.waitFor(game -> BuiltInRegistries.BLOCK.getKey(game.overworld().getBlockState(doorway).getBlock()).equals(DOORWAY));
        context.waitFor(client -> BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(doorway).getBlock()).equals(DOORWAY));
        server.runCommand("clear @a");
        context.waitFor(client -> client.player.getMainHandItem().isEmpty());
    }

    private static void visitRoom(ClientGameTestContext context, TestServerContext server, BlockPos doorway,
                                  int offset, Block marker, boolean placeMarker) {
        BlockPos outside = teleportToEntrance(context, server, doorway, 0);
        rightClickBlock(context, doorway);
        context.waitFor(client -> client.player.level().dimension().identifier().equals(ROOM)
            && client.player.blockPosition().equals(ARRIVAL_FLOOR.offset(offset, 1, 0)) && client.player.onGround());
        BlockPos markerPosition = MARKER.offset(offset, 0, 0);
        context.waitFor(client -> client.level.getBlockState(markerPosition).is(marker));
        if (placeMarker) {
            server.runCommand("execute in pocket_rooms:rooms run setblock "
                + (MARKER.getX() + offset) + " 65 5 minecraft:gold_block");
            context.waitFor(client -> client.level.getBlockState(markerPosition).is(Blocks.GOLD_BLOCK));
        }
        rightClickBlock(context, INNER_DOORWAY.offset(offset, 0, 0));
        context.waitFor(client -> client.player.level().dimension().equals(Level.OVERWORLD)
            && client.player.blockPosition().equals(outside) && client.player.onGround());
    }

    private static BlockPos teleportToEntrance(ClientGameTestContext context, TestServerContext server,
                                               BlockPos doorway, int z) {
        BlockPos outside = new BlockPos(doorway.getX(), doorway.getY(), z);
        server.runCommand("tp @a " + (outside.getX() + 0.5) + " " + outside.getY() + " " + (z + 0.5) + " 0 0");
        context.waitFor(client -> client.player != null && client.player.level().dimension().equals(Level.OVERWORLD)
            && client.player.blockPosition().equals(outside) && client.player.onGround());
        return outside;
    }

    private static void rightClickBlock(ClientGameTestContext context, BlockPos pos) {
        // Let the camera finish interpolating the last teleport before aiming.
        context.waitTicks(3);
        context.getInput().lookAt(pos);
        try {
            context.waitFor(client -> client.hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(pos));
        } catch (AssertionError timeout) {
            String target = context.computeOnClient(client -> client.hitResult instanceof BlockHitResult hit
                ? hit.getType() + " at " + hit.getBlockPos() : String.valueOf(client.hitResult));
            throw new AssertionError("Could not aim at " + pos + "; hit " + target, timeout);
        }
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
    }
}
