package dev.pocketrooms.test;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

public final class RoomRoundTrip implements FabricClientGameTest {
    private static final BlockPos OUTER_DOORWAY = new BlockPos(0, 201, 3);
    private static final BlockPos FIRST_NEW_DOORWAY = new BlockPos(2, 201, 3);
    private static final BlockPos SECOND_NEW_DOORWAY = new BlockPos(4, 201, 3);
    private static final BlockPos MOVED_DOORWAY = new BlockPos(6, 201, 3);
    private static final BlockPos MOVED_LEGACY_DOORWAY = new BlockPos(8, 201, 3);
    private static final int FIRST_ROOM = 16;
    private static final int SECOND_ROOM = 32;
    private static final BlockPos NESTED_DOORWAY = new BlockPos(SECOND_ROOM + 6, -63, 5);
    private static final BlockPos INNER_DOORWAY = new BlockPos(4, -63, 2);
    private static final BlockPos MOVED_GATEWAY = new BlockPos(6, -63, 5);
    private static final BlockPos ARRIVAL_FLOOR = new BlockPos(4, -64, 5);
    private static final BlockPos MARKER = new BlockPos(2, -63, 5);
    private static final Identifier ROOM = Identifier.fromNamespaceAndPath("pocket_rooms", "rooms");
    private static final Identifier NETHER_ROOM = Identifier.fromNamespaceAndPath("pocket_rooms", "rooms_nether");
    private static final Identifier END_ROOM = Identifier.fromNamespaceAndPath("pocket_rooms", "rooms_end");
    private static final Identifier DOORWAY = Identifier.fromNamespaceAndPath("pocket_rooms", "doorway");

    @Override
    public void runTest(ClientGameTestContext context) {
        verifyDefaultBorder(context);
        verifyMaxRoom(context);
        TestWorldSave save;
        try (var world = context.worldBuilder().create()) {
            save = world.getWorldSave();
            var server = world.getServer();
            setPocketBorder(server, ROOM, 0, 0, 128);
            verifyWardenLoot(server);
            try {
                server.runCommand("fill -2 200 -2 8 200 5 minecraft:stone");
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
                context.waitFor(client -> client.level.getBlockState(new BlockPos(0, -63, 5)).is(Blocks.BARRIER)
                    && client.level.getBlockState(new BlockPos(4, -49, 5)).is(Blocks.BARRIER));
                server.runCommand("execute in pocket_rooms:rooms run setblock 2 -63 5 minecraft:diamond_block");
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

                server.runCommand("gamemode survival @a");
                context.waitFor(client -> !client.player.isCreative());
                mineDoorway(context, server, INNER_DOORWAY);
                placeHeldDoorway(context, server, MOVED_GATEWAY);
                context.waitFor(client -> client.player.getMainHandItem().isEmpty());

                rightClickBlock(context, MOVED_GATEWAY);
                context.waitFor(client -> client.player != null && client.player.level().dimension().equals(Level.OVERWORLD)
                    && client.player.blockPosition().equals(new BlockPos(0, 201, 0)) && client.player.onGround());

                placeDoorway(context, server, FIRST_NEW_DOORWAY);
                placeDoorway(context, server, SECOND_NEW_DOORWAY);
                server.runCommand("fillbiome 0 196 0 15 207 15 minecraft:desert");
                visitRoom(context, server, FIRST_NEW_DOORWAY, FIRST_ROOM, Blocks.AIR, true);
                server.runCommand("fillbiome 0 196 0 15 207 15 minecraft:ocean");
                visitRoom(context, server, SECOND_NEW_DOORWAY, SECOND_ROOM, Blocks.AIR, false);
                server.runOnServer(game -> {
                    for (var room : game.getAllLevels()) {
                        if (room.dimension().identifier().equals(ROOM)
                            && (!room.getBlockState(new BlockPos(31, -63, 5)).is(Blocks.BARRIER)
                                || !room.getBlockState(new BlockPos(32, -63, 5)).is(Blocks.BARRIER))) {
                            throw new AssertionError("Adjacent room walls should touch at the chunk boundary");
                        }
                        if (room.dimension().identifier().equals(ROOM)) {
                            verifyBiome(room, FIRST_ROOM, Biomes.DESERT);
                            verifyBiome(room, SECOND_ROOM, Biomes.OCEAN);
                            var desertSpawns = room.environmentAttributes().getValue(EnvironmentAttributes.NATURAL_MOB_SPAWNS,
                                MARKER.offset(FIRST_ROOM, 0, 0));
                            if (desertSpawns.getMobsToSpawn(MobCategory.MONSTER).unwrap().stream()
                                .noneMatch(spawn -> spawn.value().type().equals(EntityTypes.HUSK))) {
                                throw new AssertionError("Desert room did not inherit the husk spawn entry");
                            }
                        }
                    }
                });
            } finally {
                server.runCommand("clear @a");
            }
        }

        try (var world = save.open()) {
            var server = world.getServer();
            visitRoom(context, server, SECOND_NEW_DOORWAY, SECOND_ROOM, Blocks.AIR, false);
            visitRoom(context, server, FIRST_NEW_DOORWAY, FIRST_ROOM, Blocks.GOLD_BLOCK, false);
            visitRoom(context, server, OUTER_DOORWAY, 0, Blocks.DIAMOND_BLOCK, false);
            server.runCommand("gamemode survival @a");
            context.waitFor(client -> !client.player.isCreative());

            mineDoorway(context, server, FIRST_NEW_DOORWAY);
            context.waitFor(client -> "Workshop".equals(client.player.getMainHandItem().getHoverName().getString()));
            renameDoorway(server, "Farm");
            context.waitFor(client -> "Farm".equals(client.player.getMainHandItem().getHoverName().getString()));
            placeHeldDoorway(context, server, MOVED_DOORWAY);
            context.waitFor(client -> client.player.getMainHandItem().isEmpty());
            context.getInput().holdKey(options -> options.keyShift);
            try {
                server.waitFor(game -> game.getPlayerList().getPlayers().getFirst().isShiftKeyDown());
                visitRoom(context, server, MOVED_DOORWAY, FIRST_ROOM, Blocks.GOLD_BLOCK, false);
                server.runOnServer(game -> {
                    var room = game.getLevel(ResourceKey.create(Registries.DIMENSION, ROOM));
                    verifyBiome(room, FIRST_ROOM, Biomes.DESERT);
                    verifyBiome(room, SECOND_ROOM, Biomes.OCEAN);
                });
            } finally {
                context.getInput().releaseKey(options -> options.keyShift);
            }

            moveDoorwayThroughAnotherRoom(context, server);

            server.runCommand("gamemode creative @a");
            context.waitFor(client -> client.player.isCreative());
            mineDoorway(context, server, OUTER_DOORWAY);
            server.runCommand("gamemode survival @a");
            context.waitFor(client -> !client.player.isCreative());
            placeHeldDoorway(context, server, MOVED_LEGACY_DOORWAY);
            context.waitFor(client -> client.player.getMainHandItem().isEmpty());
            visitRoom(context, server, MOVED_LEGACY_DOORWAY, 0, Blocks.DIAMOND_BLOCK, false);
            recoverLostGateway(context, server);
            transferItemsBetweenDimensions(context, server);
        }
        try (var world = save.open()) {
            verifyBufferedItemsAfterReload(world.getServer());
            verifyTestCommands(context, world.getServer());
            verifyTightRoomLandings(context, world.getServer());
        }
        verifyLegacyLayout(context);
        verifyExpandedRooms(context);
        LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms isolation, save/reload, relocation, and nested doorways passed");
    }

    private static void verifyDefaultBorder(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("worldborder set 128");
            server.runCommand("fill -2 200 -2 8 200 5 minecraft:stone");
            teleportToEntrance(context, server, FIRST_NEW_DOORWAY, 0);
            placeDoorway(context, server, SECOND_NEW_DOORWAY);
            BlockPos outside = teleportToEntrance(context, server, SECOND_NEW_DOORWAY, 0);
            rightClickBlock(context, SECOND_NEW_DOORWAY);
            int northwest = -29_999_984;
            waitForPosition(context, ROOM, new BlockPos(northwest + 4, -63, northwest + 5));
            rightClickBlock(context, new BlockPos(northwest + 4, -63, northwest + 2));
            waitForPosition(context, Level.OVERWORLD.identifier(), outside);
        }
        LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms default northwest corner and independent border passed");
    }

    private static void setPocketBorder(TestServerContext server, Identifier dimension, int west, int north, int size) {
        server.runOnServer(game -> {
            var border = game.getLevel(ResourceKey.create(Registries.DIMENSION, dimension)).getWorldBorder();
            border.setCenter(west + size / 2.0, north + size / 2.0);
            border.setSize(size);
        });
    }

    private static void verifyMaxRoom(ClientGameTestContext context) {
        var key = ResourceKey.create(Registries.DIMENSION, NETHER_ROOM);
        BlockPos table = new BlockPos(0, 201, 1);
        BlockPos deepExit = new BlockPos(-268, 1, 2);
        BlockPos maxExit = new BlockPos(-252, 1, 2);
        BlockPos farFloor = new BlockPos(-2, 0, 254);
        BlockPos farCeiling = farFloor.above(255);
        try (var world = context.worldBuilder().create()) {
            var server = world.getServer();
            setPocketBorder(server, NETHER_ROOM, -272, 0, 288);
            prepareExterior(context, server, Level.NETHER);
            server.runCommand("execute in minecraft:the_nether run setblock 0 201 1 minecraft:crafting_table");
            server.runCommand("execute in minecraft:the_nether run fillbiome 0 196 0 15 207 15 minecraft:warped_forest");
            server.runCommand("gamemode survival @a");

            craftDoorway(context, server, table, "16 × 16 × 32", "5880", 0, 2);
            placeHeldDoorway(context, server, FIRST_NEW_DOORWAY);
            BlockPos outside = teleportToEntrance(context, server, FIRST_NEW_DOORWAY, 0);
            rightClickBlock(context, FIRST_NEW_DOORWAY);
            server.waitFor(game -> BuiltInRegistries.BLOCK.getKey(game.getLevel(key).getBlockState(deepExit).getBlock())
                .equals(DOORWAY), 1200);
            rightClickBlock(context, FIRST_NEW_DOORWAY);
            waitForPosition(context, NETHER_ROOM, deepExit.offset(0, 0, 3));
            rightClickBlock(context, deepExit);
            waitForPosition(context, Level.NETHER.identifier(), outside);

            server.runCommand("item replace entity @a weapon.mainhand with pocket_rooms:doorway[pocket_rooms:room_size=wide]");
            expectSizeTooltip(context, "32 × 16 × 16", "5880");
            server.runCommand("item replace entity @a weapon.mainhand with pocket_rooms:doorway[pocket_rooms:room_size={width:128,height:128,depth:128}]");
            expectSizeTooltip(context, "128 × 128 × 128", "2000376");
            craftDoorway(context, server, table, "256 × 256 × 256", "16387064", 0, 1, 2, 3, 4, 5, 6, 7, 8);
            teleportToEntrance(context, server, table, 3);
            rightClickBlock(context, table);
            context.waitFor(client -> client.player.containerMenu instanceof CraftingMenu);
            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                var menu = (CraftingMenu) player.containerMenu;
                var slots = menu.getInputGridSlots();
                slots.get(0).set(player.getMainHandItem().copy());
                slots.get(1).set(player.getMainHandItem().copy());
                if (menu.getResultSlot().hasItem()) {
                    throw new AssertionError("A recipe exceeded the 256-block axis cap");
                }
                slots.get(1).set(new ItemStack(player.getMainHandItem().getItem()));
                if (menu.getResultSlot().hasItem()) {
                    throw new AssertionError("A recipe accepted mismatched doorway sizes");
                }
                slots.get(0).set(ItemStack.EMPTY);
                slots.get(1).set(ItemStack.EMPTY);
            });
            context.runOnClient(client -> client.player.closeContainer());
            placeHeldDoorway(context, server, SECOND_NEW_DOORWAY);
            outside = teleportToEntrance(context, server, SECOND_NEW_DOORWAY, 0);
            rightClickBlock(context, SECOND_NEW_DOORWAY);
            server.waitFor(game -> BuiltInRegistries.BLOCK.getKey(game.getLevel(key).getBlockState(maxExit).getBlock())
                .equals(DOORWAY), 2400);
            server.runOnServer(game -> {
                var room = game.getLevel(key);
                if (!room.getBlockState(farFloor).is(Blocks.BEDROCK) || !room.getBlockState(farCeiling).is(Blocks.BARRIER)
                    || !room.getBlockState(new BlockPos(-1, 128, 100)).is(Blocks.BARRIER)
                    || !room.isEmptyBlock(new BlockPos(-240, 128, 16))
                    || !room.getBiome(farCeiling).is(Biomes.WARPED_FOREST)) {
                    throw new AssertionError("Max room bounds, interior, or inherited biome are incorrect");
                }
            });
            rightClickBlock(context, SECOND_NEW_DOORWAY);
            waitForPosition(context, NETHER_ROOM, maxExit.offset(0, 0, 3));
            rightClickBlock(context, maxExit);
            waitForPosition(context, Level.NETHER.identifier(), outside);
            server.runCommand("pocketrooms reset confirm");
            server.waitFor(game -> {
                var room = game.getLevel(key);
                return room.isEmptyBlock(farFloor) && room.isEmptyBlock(farCeiling) && room.getBiome(farCeiling).is(Biomes.THE_VOID);
            }, 2400);
        }
        LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms depth recipe, full-grid recipe, Nether max room, and reset passed");
    }

    private static void verifyExpandedRooms(ClientGameTestContext context) {
        TestWorldSave save;
        BlockPos table = new BlockPos(0, 201, 1);
        BlockPos farSide = new BlockPos(85, -43, 5);
        try (var world = context.worldBuilder().create()) {
            save = world.getWorldSave();
            var server = world.getServer();
            setPocketBorder(server, ROOM, 16, 0, 80);
            server.runCommand("fill -2 200 -2 8 200 5 minecraft:stone");
            server.runCommand("setblock 0 201 1 minecraft:crafting_table");
            server.runCommand("gamemode survival @a");
            teleportToEntrance(context, server, table, 3);
            server.runCommand("fillbiome 0 196 0 15 207 15 minecraft:desert");

            craftDoorway(context, server, table, "32 × 16 × 16", "5880", 0, 1);
            placeHeldDoorway(context, server, FIRST_NEW_DOORWAY);
            context.waitFor(client -> client.player.getMainHandItem().isEmpty());
            setPocketBorder(server, ROOM, 16, 0, 16);
            teleportToEntrance(context, server, FIRST_NEW_DOORWAY, 0);
            rightClickBlock(context, FIRST_NEW_DOORWAY);
            context.waitTicks(5);
            server.runOnServer(game -> {
                if (game.getPlayerList().getPlayers().getFirst().level() != game.overworld()) {
                    throw new AssertionError("A room larger than the pocket border opened");
                }
            });
            setPocketBorder(server, ROOM, 16, 0, 80);
            visitRoom(context, server, FIRST_NEW_DOORWAY, 16, Blocks.AIR, false);

            craftDoorway(context, server, table, "16 × 32 × 16", "5880", 0, 3);
            placeHeldDoorway(context, server, SECOND_NEW_DOORWAY);
            context.waitFor(client -> client.player.getMainHandItem().isEmpty());
            visitRoom(context, server, SECOND_NEW_DOORWAY, 48, Blocks.AIR, false);

            craftDoorway(context, server, table, "32 × 32 × 16", "12600", 0, 1, 3, 4);
            placeHeldDoorway(context, server, MOVED_DOORWAY);
            context.waitFor(client -> client.player.getMainHandItem().isEmpty());
            visitRoom(context, server, MOVED_DOORWAY, 64, Blocks.AIR, false);
            server.runOnServer(game -> {
                var room = game.getLevel(ResourceKey.create(Registries.DIMENSION, ROOM));
                if (!room.getBlockState(new BlockPos(47, -63, 5)).is(Blocks.BARRIER)
                    || !room.getBlockState(new BlockPos(48, -63, 5)).is(Blocks.BARRIER)
                    || !room.getBlockState(new BlockPos(53, -33, 5)).is(Blocks.BARRIER)
                    || !room.getBlockState(new BlockPos(95, -43, 5)).is(Blocks.BARRIER)
                    || !room.isEmptyBlock(new BlockPos(80, -43, 5))
                    || !room.getBiome(new BlockPos(80, -43, 5)).is(Biomes.DESERT)) {
                    throw new AssertionError("Expanded rooms have incorrect bounds, adjacency, or biome");
                }
            });
            server.runCommand("execute in pocket_rooms:rooms run setblock 85 -43 5 minecraft:diamond_block");
            placeDoorway(context, server, MOVED_LEGACY_DOORWAY);
            BlockPos outside = teleportToEntrance(context, server, MOVED_LEGACY_DOORWAY, 0);
            rightClickBlock(context, MOVED_LEGACY_DOORWAY);
            waitForPosition(context, ROOM, new BlockPos(20, -63, 21));
            rightClickBlock(context, new BlockPos(20, -63, 18));
            waitForPosition(context, Level.OVERWORLD.identifier(), outside);
            mineDoorway(context, server, MOVED_LEGACY_DOORWAY);
            server.runCommand("clear @a pocket_rooms:doorway");
            context.waitFor(client -> client.player.getMainHandItem().isEmpty());
        }
        try (var world = save.open()) {
            var server = world.getServer();
            visitRoom(context, server, MOVED_DOORWAY, 64, Blocks.AIR, false);
            server.runOnServer(game -> {
                var room = game.getLevel(ResourceKey.create(Registries.DIMENSION, ROOM));
                if (!room.getBlockState(farSide).is(Blocks.DIAMOND_BLOCK)) {
                    throw new AssertionError("Expanded room contents did not persist");
                }
            });
            mineDoorway(context, server, MOVED_DOORWAY);
            expectSizeTooltip(context, "32 × 32 × 16", "12600");
            placeHeldDoorway(context, server, MOVED_LEGACY_DOORWAY);
            context.waitFor(client -> client.player.getMainHandItem().isEmpty());
            visitRoom(context, server, MOVED_LEGACY_DOORWAY, 64, Blocks.AIR, false);
            server.runCommand("pocketrooms reset confirm");
            server.waitFor(game -> {
                var room = game.getLevel(ResourceKey.create(Registries.DIMENSION, ROOM));
                return room.isEmptyBlock(farSide) && room.getBiome(farSide).is(Biomes.THE_VOID);
            });
        }
        LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms crafting, size tooltips, expanded geometry, and reset passed");
    }

    private static void craftDoorway(ClientGameTestContext context, TestServerContext server, BlockPos table,
                                     String size, String volume, int... slots) {
        teleportToEntrance(context, server, table, 3);
        rightClickBlock(context, table);
        context.waitFor(client -> client.player.containerMenu instanceof CraftingMenu);
        server.runOnServer(game -> {
            var player = game.getPlayerList().getPlayers().getFirst();
            var menu = (CraftingMenu) player.containerMenu;
            var doorway = BuiltInRegistries.ITEM.getValue(DOORWAY);
            ItemStack ingredient = player.getMainHandItem().is(doorway) ? player.getMainHandItem() : new ItemStack(doorway);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            for (int slot : slots) {
                menu.getInputGridSlots().get(slot).set(ingredient.copyWithCount(1));
            }
            menu.clicked(0, 0, ContainerInput.PICKUP, player);
            if (!menu.getCarried().is(doorway) || menu.getInputGridSlots().stream().anyMatch(slot -> slot.hasItem())) {
                throw new AssertionError("Crafting did not produce the doorway and consume its inputs");
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, menu.getCarried());
            menu.setCarried(ItemStack.EMPTY);
        });
        context.runOnClient(client -> client.player.closeContainer());
        expectSizeTooltip(context, size, volume);
    }

    private static void expectSizeTooltip(ClientGameTestContext context, String size, String volume) {
        context.waitFor(client -> {
            var tooltip = client.player.getMainHandItem().getTooltipLines(Item.TooltipContext.of(client.level), client.player, TooltipFlag.NORMAL);
            return tooltip.stream().anyMatch(line -> line.getString().endsWith(size))
                && tooltip.stream().anyMatch(line -> line.getString().endsWith("(" + volume + " blocks)"));
        });
    }

    private static void verifyWardenLoot(TestServerContext server) {
        server.runOnServer(game -> {
            var level = game.overworld();
            var player = game.getPlayerList().getPlayers().getFirst();
            var warden = EntityTypes.WARDEN.create(level, EntitySpawnReason.COMMAND);
            var loot = game.reloadableRegistries().getLootTable(EntityTypes.WARDEN.getDefaultLootTable().orElseThrow());
            var natural = new LootParams.Builder(level)
                .withParameter(LootContextParams.THIS_ENTITY, warden)
                .withParameter(LootContextParams.ORIGIN, warden.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, level.damageSources().generic())
                .create(LootContextParamSets.ENTITY);
            var playerKill = new LootParams.Builder(level)
                .withParameter(LootContextParams.THIS_ENTITY, warden)
                .withParameter(LootContextParams.ORIGIN, warden.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, level.damageSources().playerAttack(player))
                .withParameter(LootContextParams.LAST_DAMAGE_PLAYER, player)
                .create(LootContextParamSets.ENTITY);
            var random = RandomSource.create(2744L);
            var naturalRandom = RandomSource.create(2744L);
            int doorways = 0;
            for (int i = 0; i < 1024; i++) {
                var drops = loot.getRandomItems(playerKill, random);
                if (drops.stream().noneMatch(stack -> stack.is(Items.SCULK_CATALYST))) {
                    throw new AssertionError("Warden lost its normal loot");
                }
                doorways += drops.stream().filter(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(DOORWAY))
                    .mapToInt(stack -> stack.getCount()).sum();
                if (loot.getRandomItems(natural, naturalRandom).stream()
                    .anyMatch(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(DOORWAY))) {
                    throw new AssertionError("Warden dropped a doorway without player kill credit");
                }
            }
            if (doorways < 30 || doorways > 80) {
                throw new AssertionError("Expected about 51 doorways from 1024 player kills, got " + doorways);
            }
            LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms Warden loot passed with {} doorways in 1024 player rolls", doorways);
        });
    }

    private static void verifyTightRoomLandings(ClientGameTestContext context, TestServerContext server) {
        BlockPos outside = new BlockPos(4, 201, 0);
        context.runOnClient(client -> client.player.connection.sendCommand("pocketrooms exit"));
        waitForPosition(context, Level.OVERWORLD.identifier(), outside);
        server.runCommand("execute in pocket_rooms:rooms run fill 1 -63 1 14 -50 14 minecraft:stone replace minecraft:air");
        server.runCommand("execute in pocket_rooms:rooms run fill 8 -54 8 8 -53 8 minecraft:air");

        BlockPos gap = new BlockPos(8, -54, 8);
        rightClickBlock(context, SECOND_NEW_DOORWAY);
        waitForPosition(context, ROOM, gap);
        context.waitFor(client -> client.player.getPose() == Pose.STANDING);
        context.runOnClient(client -> client.player.connection.sendCommand("pocketrooms exit"));
        waitForPosition(context, Level.OVERWORLD.identifier(), outside);

        server.runCommand("execute in pocket_rooms:rooms run setblock 8 -53 8 minecraft:stone");
        rightClickBlock(context, SECOND_NEW_DOORWAY);
        waitForPosition(context, ROOM, gap);
        context.waitFor(client -> client.player.getPose() == Pose.SWIMMING);
        context.runOnClient(client -> client.player.connection.sendCommand("pocketrooms exit"));
        waitForPosition(context, Level.OVERWORLD.identifier(), outside);

        server.runCommand("execute in pocket_rooms:rooms run setblock 8 -54 8 minecraft:stone");
        rightClickBlock(context, SECOND_NEW_DOORWAY);
        context.waitTicks(10);
        server.runOnServer(game -> {
            var player = game.getPlayerList().getPlayers().getFirst();
            if (player.level() != game.overworld()) {
                throw new AssertionError("A room with no air gaps accepted a player");
            }
        });
        LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms standing and crawling landings passed");
    }

    private static void verifyTestCommands(ClientGameTestContext context, TestServerContext server) {
        var key = ResourceKey.create(Registries.DIMENSION, ROOM);
        server.runCommand("execute as @a run pocketrooms give_gateway");
        context.waitFor(client -> BuiltInRegistries.ITEM.getKey(client.player.getMainHandItem().getItem()).equals(DOORWAY));
        server.runCommand("clear @a pocket_rooms:doorway");
        context.waitFor(client -> client.player.getMainHandItem().isEmpty());

        BlockPos outside = teleportToEntrance(context, server, SECOND_NEW_DOORWAY, 0);
        rightClickBlock(context, SECOND_NEW_DOORWAY);
        context.waitFor(client -> client.player.level().dimension().identifier().equals(ROOM) && client.player.onGround());
        server.runCommand("pocketrooms reset confirm");
        server.runOnServer(game -> {
            if (!game.getLevel(key).getBlockState(ARRIVAL_FLOOR.offset(SECOND_ROOM, 0, 0)).is(Blocks.BEDROCK)) {
                throw new AssertionError("Reset erased an occupied room");
            }
        });
        context.runOnClient(client -> client.player.connection.sendCommand("pocketrooms exit"));
        waitForPosition(context, Level.OVERWORLD.identifier(), outside);
        server.runCommand("execute in pocket_rooms:rooms run summon minecraft:armor_stand 35.5 -63 4.5");
        server.runCommand("execute in pocket_rooms:rooms run setblock 36 -61 5 minecraft:air");
        server.runCommand("item replace block 4 203 3 container.0 with minecraft:gold_ingot 3");
        server.waitFor(game ->
            game.overworld().getBlockEntity(new BlockPos(4, 203, 3)) instanceof Container source
                && game.overworld().getBlockEntity(new BlockPos(4, 202, 3)) instanceof Container hopper
                && source.isEmpty() && hopper.isEmpty());

        server.runCommand("pocketrooms reset confirm");
        server.waitFor(game -> {
            var room = game.getLevel(key);
            return room.getBlockState(new BlockPos(36, -60, 5)).isAir()
                && room.getBlockState(MARKER).isAir()
                && room.getBlockState(MARKER.offset(FIRST_ROOM, 0, 0)).isAir()
                && room.getBiome(MARKER.offset(FIRST_ROOM, 0, 0)).is(Biomes.THE_VOID)
                && room.getEntitiesOfClass(ArmorStand.class, new AABB(
                    32, -64, 0, 48, -48, 16)).isEmpty();
        });
        server.runOnServer(game -> {
            if (!(game.overworld().getBlockEntity(new BlockPos(4, 199, 3)) instanceof Container chest)
                || chest.countItem(Items.COPPER_INGOT) != 7) {
                throw new AssertionError("Reset changed the Overworld chest");
            }
        });
        rightClickBlock(context, SECOND_NEW_DOORWAY);
        waitForPosition(context, ROOM, ARRIVAL_FLOOR.above());
        server.runOnServer(game -> {
            var room = game.getLevel(key);
            verifyBiome(room, 0, Biomes.OCEAN);
            var input = ItemStorage.SIDED.find(room, INNER_DOORWAY, Direction.DOWN);
            if (input == null || input.nonEmptyViews().iterator().hasNext()) {
                throw new AssertionError("Fresh room has no gateway or still contains the old input buffer");
            }
        });
        context.waitFor(client -> client.level.getBlockState(new BlockPos(4, -49, 5)).is(Blocks.BARRIER));
        rightClickBlock(context, INNER_DOORWAY);
        waitForPosition(context, Level.OVERWORLD.identifier(), outside);

        server.runCommand("pocketrooms reset confirm");
        server.waitFor(game -> game.getLevel(key).getBlockState(INNER_DOORWAY).isAir());
        rightClickBlock(context, SECOND_NEW_DOORWAY);
        waitForPosition(context, ROOM, ARRIVAL_FLOOR.above());
        LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms give and reset commands passed");
    }

    private static void transferItemsBetweenDimensions(ClientGameTestContext context, TestServerContext server) {
        var key = ResourceKey.create(Registries.DIMENSION, ROOM);
        BlockPos outside = teleportToEntrance(context, server, SECOND_NEW_DOORWAY, 0);
        rightClickBlock(context, SECOND_NEW_DOORWAY);
        waitForPosition(context, ROOM, ARRIVAL_FLOOR.offset(SECOND_ROOM, 1, 0));
        server.runCommand("execute in pocket_rooms:rooms run fill 36 -61 4 36 -61 5 minecraft:stone");
        mineDoorway(context, server, INNER_DOORWAY.offset(SECOND_ROOM, 0, 0));
        BlockPos elevatedGateway = new BlockPos(36, -60, 5);
        placeHeldDoorway(context, server, elevatedGateway);
        context.waitFor(client -> client.player.getMainHandItem().isEmpty());

        server.runCommand("execute in pocket_rooms:rooms run setblock 36 -62 5 minecraft:chest");
        server.runCommand("execute in pocket_rooms:rooms run setblock 36 -61 5 minecraft:hopper[facing=down]");
        server.runCommand("execute in pocket_rooms:rooms run setblock 36 -59 5 minecraft:hopper[facing=down]");
        server.runCommand("execute in pocket_rooms:rooms run setblock 36 -58 5 minecraft:chest");
        server.runCommand("execute in pocket_rooms:rooms run setblock 37 -60 5 minecraft:hopper[facing=west]");
        server.runCommand("execute in pocket_rooms:rooms run setblock 37 -59 5 minecraft:chest");
        server.runCommand("setblock 4 199 3 minecraft:chest");
        server.runCommand("setblock 4 200 3 minecraft:hopper[facing=down]");
        server.runCommand("setblock 4 202 3 minecraft:hopper[facing=down]");
        server.runCommand("setblock 4 203 3 minecraft:chest");
        server.runCommand("setblock 5 201 3 minecraft:hopper[facing=west]");
        server.runCommand("setblock 5 202 3 minecraft:chest");
        rightClickBlock(context, elevatedGateway);
        waitForPosition(context, Level.OVERWORLD.identifier(), outside);

        // Let the ordinary teleport ticket expire before sending anything.
        context.waitTicks(320);
        server.runOnServer(game -> {
            verifyGatewayFaces(game.overworld(), SECOND_NEW_DOORWAY);
            verifyGatewayFaces(game.getLevel(key), elevatedGateway);
        });
        server.runCommand("item replace block 4 203 3 container.0 with minecraft:raw_iron 12");
        server.runCommand("item replace block 5 202 3 container.0 with minecraft:coal 9");
        server.runCommand("execute in pocket_rooms:rooms run item replace block 36 -58 5 container.0 with minecraft:amethyst_shard 3");
        server.runCommand("execute in pocket_rooms:rooms run item replace block 37 -59 5 container.0 with minecraft:copper_ingot 7");
        server.waitFor(game -> {
            var exterior = game.overworld();
            var room = game.getLevel(key);
            return exterior.getBlockEntity(new BlockPos(4, 199, 3)) instanceof Container output
                && room.getBlockEntity(new BlockPos(36, -62, 5)) instanceof Container input
                && input.countItem(Items.RAW_IRON) == 12
                && input.countItem(Items.COAL) == 9
                && output.countItem(Items.COPPER_INGOT) == 7
                && output.countItem(Items.AMETHYST_SHARD) == 3
                && game.getPlayerList().getPlayers().getFirst().level() == exterior;
        });
        LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms hopper transfer passed in both directions without a player inside");

        server.runCommand("execute in pocket_rooms:rooms run setblock 36 -61 5 minecraft:air");
        server.runCommand("item replace block 4 203 3 container.0 with minecraft:emerald 5");
        server.waitFor(game ->
            game.overworld().getBlockEntity(new BlockPos(4, 203, 3)) instanceof Container source
                && game.overworld().getBlockEntity(new BlockPos(4, 202, 3)) instanceof Container hopper
                && source.isEmpty() && hopper.isEmpty());
    }

    private static void verifyGatewayFaces(ServerLevel level, BlockPos gateway) {
        for (Direction face : Direction.values()) {
            var storage = ItemStorage.SIDED.find(level, gateway, face);
            boolean output = face == Direction.DOWN;
            if (storage == null || storage.supportsInsertion() != !output || storage.supportsExtraction() != output) {
                throw new AssertionError("Incorrect gateway item access from " + face + " at " + gateway);
            }
        }
    }

    private static void verifyBufferedItemsAfterReload(TestServerContext server) {
        var key = ResourceKey.create(Registries.DIMENSION, ROOM);
        server.waitFor(game -> game.getLevel(key).isLoaded(new BlockPos(36, -61, 5)));
        server.runCommand("execute in pocket_rooms:rooms run setblock 36 -61 5 minecraft:hopper[facing=down]");
        server.waitFor(game -> game.getLevel(key).getBlockEntity(new BlockPos(36, -62, 5)) instanceof Container input
            && input.countItem(Items.EMERALD) == 5 && input.countItem(Items.RAW_IRON) == 12
            && input.countItem(Items.COAL) == 9);
        LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms buffered items survived save and reload");
    }

    private static void recoverLostGateway(ClientGameTestContext context, TestServerContext server) {
        BlockPos outside = teleportToEntrance(context, server, MOVED_LEGACY_DOORWAY, 0);
        rightClickBlock(context, MOVED_LEGACY_DOORWAY);
        waitForPosition(context, ROOM, ARRIVAL_FLOOR.above());
        mineDoorway(context, server, MOVED_GATEWAY);
        server.runCommand("clear @a pocket_rooms:doorway");
        context.waitFor(client -> client.player.getMainHandItem().isEmpty());

        context.runOnClient(client -> client.player.connection.sendCommand("pocketrooms exit"));
        waitForPosition(context, Level.OVERWORLD.identifier(), outside);
        rightClickBlock(context, MOVED_LEGACY_DOORWAY);
        waitForPosition(context, ROOM, ARRIVAL_FLOOR.above());
        context.runOnClient(client -> client.player.connection.sendCommand("pocketrooms recover_gateway"));
        context.waitFor(client -> BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(INNER_DOORWAY).getBlock()).equals(DOORWAY));
        context.waitFor(client -> client.level.getBlockState(MARKER).is(Blocks.DIAMOND_BLOCK));
        rightClickBlock(context, INNER_DOORWAY);
        waitForPosition(context, Level.OVERWORLD.identifier(), outside);
    }

    private static void verifyLegacyLayout(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            var server = world.getServer();
            setPocketBorder(server, ROOM, 0, 0, 128);
            var key = ResourceKey.create(Registries.DIMENSION, ROOM);
            server.runCommand("execute in pocket_rooms:rooms run forceload add 0 0");
            server.waitFor(game -> game.getLevel(key).isLoaded(ARRIVAL_FLOOR));
            server.runCommand("execute in pocket_rooms:rooms run fill 1 64 1 8 64 8 minecraft:bedrock");
            server.runCommand("execute in pocket_rooms:rooms run setblock 4 65 2 pocket_rooms:doorway");
            server.runCommand("execute in pocket_rooms:rooms run setblock 2 65 5 minecraft:diamond_block");
            server.runCommand("fill -2 200 -2 4 200 5 minecraft:stone");
            server.runCommand("setblock 0 201 3 pocket_rooms:doorway");
            server.runOnServer(game -> game.overworld().removeBlockEntity(OUTER_DOORWAY));
            server.runCommand("setblock 2 201 3 pocket_rooms:doorway");

            BlockPos outside = teleportToEntrance(context, server, OUTER_DOORWAY, 0);
            rightClickBlock(context, OUTER_DOORWAY);
            waitForPosition(context, ROOM, new BlockPos(4, 65, 5));
            context.waitFor(client -> client.level.getBlockState(new BlockPos(2, 65, 5)).is(Blocks.DIAMOND_BLOCK));
            rightClickBlock(context, new BlockPos(4, 65, 2));
            waitForPosition(context, Level.OVERWORLD.identifier(), outside);

            outside = teleportToEntrance(context, server, FIRST_NEW_DOORWAY, 0);
            rightClickBlock(context, FIRST_NEW_DOORWAY);
            waitForPosition(context, ROOM, ARRIVAL_FLOOR.offset(FIRST_ROOM, 1, 0));
            context.waitFor(client -> client.level.getBlockState(new BlockPos(20, -49, 5)).is(Blocks.BARRIER));
            rightClickBlock(context, INNER_DOORWAY.offset(FIRST_ROOM, 0, 0));
            waitForPosition(context, Level.OVERWORLD.identifier(), outside);
            verifyDimensionRooms(context, server);
        }
    }

    private static void verifyDimensionRooms(ClientGameTestContext context, TestServerContext server) {
        BlockPos arrival = new BlockPos(FIRST_ROOM + 4, 1, 5);
        BlockPos exit = new BlockPos(FIRST_ROOM + 4, 1, 2);
        BlockPos marker = new BlockPos(FIRST_ROOM + 2, 1, 5);
        BlockPos outside = new BlockPos(4, 201, 0);
        setPocketBorder(server, NETHER_ROOM, 16, 0, 128);
        setPocketBorder(server, END_ROOM, 16, 0, 128);

        prepareExterior(context, server, Level.NETHER);
        placeDoorway(context, server, SECOND_NEW_DOORWAY);
        teleportToEntrance(context, server, SECOND_NEW_DOORWAY, 0);
        rightClickBlock(context, SECOND_NEW_DOORWAY);
        waitForPosition(context, NETHER_ROOM, arrival);
        verifyPocketType(server, BuiltinDimensionTypes.NETHER, exit);
        server.runCommand("execute in pocket_rooms:rooms_nether run setblock 18 1 5 minecraft:gold_block");
        rightClickBlock(context, exit);
        waitForPosition(context, Level.NETHER.identifier(), outside);

        prepareExterior(context, server, Level.END);
        placeDoorway(context, server, SECOND_NEW_DOORWAY);
        teleportToEntrance(context, server, SECOND_NEW_DOORWAY, 0);
        rightClickBlock(context, SECOND_NEW_DOORWAY);
        waitForPosition(context, END_ROOM, arrival);
        verifyPocketType(server, BuiltinDimensionTypes.END, exit);
        context.waitFor(client -> client.level.getBlockState(marker).isAir());
        server.runCommand("execute in pocket_rooms:rooms_end run setblock 18 1 5 minecraft:diamond_block");
        rightClickBlock(context, exit);
        waitForPosition(context, Level.END.identifier(), outside);

        server.runCommand("execute in minecraft:the_nether run tp @a 4.5 201 0.5 0 0");
        waitForPosition(context, Level.NETHER.identifier(), outside);
        mineDoorway(context, server, SECOND_NEW_DOORWAY);
        server.runCommand("execute in minecraft:the_end run tp @a 4.5 201 0.5 0 0");
        waitForPosition(context, Level.END.identifier(), outside);
        placeHeldDoorway(context, server, MOVED_DOORWAY);
        server.runCommand("clear @a pocket_rooms:doorway");
        context.waitFor(client -> client.player.getMainHandItem().isEmpty());
        BlockPos movedOutside = teleportToEntrance(context, server, MOVED_DOORWAY, 0);
        rightClickBlock(context, MOVED_DOORWAY);
        waitForPosition(context, NETHER_ROOM, arrival);
        context.waitFor(client -> client.level.getBlockState(marker).is(Blocks.GOLD_BLOCK));
        server.runOnServer(game -> verifyGatewayFaces(game.getLevel(Level.END), MOVED_DOORWAY));
        rightClickBlock(context, exit);
        waitForPosition(context, Level.END.identifier(), movedOutside);

        server.runCommand("pocketrooms reset confirm");
        server.waitFor(game -> game.getLevel(ResourceKey.create(Registries.DIMENSION, NETHER_ROOM)).getBlockState(marker).isAir()
            && game.getLevel(ResourceKey.create(Registries.DIMENSION, END_ROOM)).getBlockState(marker).isAir());
        LoggerFactory.getLogger(RoomRoundTrip.class).info("Pocket Rooms Nether and End routing, relocation, and reset passed");
    }

    private static void prepareExterior(ClientGameTestContext context, TestServerContext server, ResourceKey<Level> dimension) {
        String commandPrefix = "execute in " + dimension.identifier() + " run ";
        server.runCommand(commandPrefix + "forceload add 0 0");
        server.waitFor(game -> game.getLevel(dimension).isLoaded(SECOND_NEW_DOORWAY));
        server.runCommand(commandPrefix + "fill 0 200 0 8 200 5 minecraft:stone");
        server.runCommand(commandPrefix + "tp @a 4.5 201 0.5 0 0");
        waitForPosition(context, dimension.identifier(), new BlockPos(4, 201, 0));
    }

    private static void verifyPocketType(TestServerContext server, ResourceKey<DimensionType> type, BlockPos exit) {
        server.runOnServer(game -> {
            var room = game.getPlayerList().getPlayers().getFirst().level();
            if (!room.dimensionTypeRegistration().is(type)) {
                throw new AssertionError("Unexpected pocket dimension type for " + room.dimension().identifier());
            }
            verifyGatewayFaces(room, exit);
            var source = type.equals(BuiltinDimensionTypes.NETHER) ? Level.NETHER : Level.END;
            verifyGatewayFaces(game.getLevel(source), SECOND_NEW_DOORWAY);
        });
    }

    private static void placeDoorway(ClientGameTestContext context, TestServerContext server, BlockPos doorway) {
        server.runCommand("give @a pocket_rooms:doorway");
        context.waitFor(client -> !client.player.getMainHandItem().isEmpty());
        if (doorway.equals(FIRST_NEW_DOORWAY)) {
            renameDoorway(server, "Workshop");
            context.waitFor(client -> "Workshop".equals(client.player.getMainHandItem().getHoverName().getString()));
        }
        placeHeldDoorway(context, server, doorway);
        server.runCommand("clear @a");
        context.waitFor(client -> client.player.getMainHandItem().isEmpty());
    }

    private static void placeHeldDoorway(ClientGameTestContext context, TestServerContext server, BlockPos doorway) {
        teleportToEntrance(context, server, doorway, doorway.getZ() - 1);
        rightClickBlock(context, doorway.below());
        server.waitFor(game -> BuiltInRegistries.BLOCK.getKey(game.getPlayerList().getPlayers().getFirst()
            .level().getBlockState(doorway).getBlock()).equals(DOORWAY));
        context.waitFor(client -> BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(doorway).getBlock()).equals(DOORWAY));
    }

    private static void mineDoorway(ClientGameTestContext context, TestServerContext server, BlockPos doorway) {
        int approach = doorway.getZ() == INNER_DOORWAY.getZ() ? doorway.getZ() + 3 : doorway.getZ() - 3;
        teleportToEntrance(context, server, doorway, approach);
        server.runCommand("give @a minecraft:diamond_pickaxe");
        context.waitFor(client -> !client.player.getMainHandItem().isEmpty());
        aimAtBlock(context, doorway);
        context.getInput().holdMouseFor(InputConstants.MOUSE_BUTTON_LEFT, 15);
        server.waitFor(game -> game.getPlayerList().getPlayers().getFirst().level().getBlockState(doorway).isAir());
        server.runCommand("clear @a minecraft:diamond_pickaxe");
        teleportToEntrance(context, server, doorway, doorway.getZ());
        server.runOnServer(game -> {
            var player = game.getPlayerList().getPlayers().getFirst();
            // The mine test still requires the real drop, even if it bounced away from the doorway.
            for (ItemEntity drop : player.level().getEntitiesOfClass(ItemEntity.class, new AABB(doorway).inflate(3),
                item -> BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).equals(DOORWAY))) {
                drop.teleportTo(player.getX(), player.getY(), player.getZ());
                drop.setDeltaMovement(Vec3.ZERO);
            }
        });
        context.waitFor(client -> BuiltInRegistries.ITEM.getKey(client.player.getMainHandItem().getItem()).equals(DOORWAY));
    }

    private static void moveDoorwayThroughAnotherRoom(ClientGameTestContext context, TestServerContext server) {
        mineDoorway(context, server, MOVED_DOORWAY);
        BlockPos outside = teleportToEntrance(context, server, SECOND_NEW_DOORWAY, 0);
        swapHands(context, true);
        rightClickBlock(context, SECOND_NEW_DOORWAY);
        waitForPosition(context, ROOM, ARRIVAL_FLOOR.offset(SECOND_ROOM, 1, 0));
        swapHands(context, false);
        placeHeldDoorway(context, server, NESTED_DOORWAY);
        context.waitFor(client -> client.player.getMainHandItem().isEmpty());

        BlockPos inside = teleportToEntrance(context, server, NESTED_DOORWAY, 2);
        rightClickBlock(context, NESTED_DOORWAY);
        waitForPosition(context, ROOM, ARRIVAL_FLOOR.offset(FIRST_ROOM, 1, 0));
        context.waitFor(client -> client.level.getBlockState(MARKER.offset(FIRST_ROOM, 0, 0)).is(Blocks.GOLD_BLOCK));
        rightClickBlock(context, INNER_DOORWAY.offset(FIRST_ROOM, 0, 0));
        waitForPosition(context, ROOM, inside);

        mineDoorway(context, server, NESTED_DOORWAY);
        context.waitFor(client -> "Farm".equals(client.player.getMainHandItem().getHoverName().getString()));
        swapHands(context, true);
        rightClickBlock(context, INNER_DOORWAY.offset(SECOND_ROOM, 0, 0));
        waitForPosition(context, Level.OVERWORLD.identifier(), outside);
        swapHands(context, false);
        placeHeldDoorway(context, server, MOVED_DOORWAY);
        context.waitFor(client -> client.player.getMainHandItem().isEmpty());
        visitRoom(context, server, MOVED_DOORWAY, FIRST_ROOM, Blocks.GOLD_BLOCK, false);
    }

    private static void swapHands(ClientGameTestContext context, boolean toOffhand) {
        context.getInput().pressKey(options -> options.keySwapOffhand);
        context.waitFor(client -> toOffhand ? client.player.getMainHandItem().isEmpty()
            : client.player.getOffhandItem().isEmpty());
    }

    private static void renameDoorway(TestServerContext server, String name) {
        server.runOnServer(game -> {
            var player = game.getPlayerList().getPlayers().getFirst();
            var anvil = new AnvilMenu(0, player.getInventory());
            anvil.getSlot(0).set(player.getMainHandItem().copy());
            anvil.setItemName(name);
            var result = anvil.getSlot(2).getItem();
            if (result.isEmpty() || !name.equals(result.getHoverName().getString())) {
                throw new AssertionError("Anvil did not produce a doorway named " + name);
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, result.copy());
        });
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
                + (MARKER.getX() + offset) + " -63 5 minecraft:gold_block");
            context.waitFor(client -> client.level.getBlockState(markerPosition).is(Blocks.GOLD_BLOCK));
        }
        rightClickBlock(context, offset == 0 ? MOVED_GATEWAY : INNER_DOORWAY.offset(offset, 0, 0));
        context.waitFor(client -> client.player.level().dimension().equals(Level.OVERWORLD)
            && client.player.blockPosition().equals(outside) && client.player.onGround());
    }

    private static BlockPos teleportToEntrance(ClientGameTestContext context, TestServerContext server,
                                               BlockPos doorway, int z) {
        BlockPos outside = new BlockPos(doorway.getX(), doorway.getY(), z);
        Identifier dimension = context.computeOnClient(client -> client.player.level().dimension().identifier());
        server.runCommand("execute in " + dimension + " run tp @a "
            + (outside.getX() + 0.5) + " " + outside.getY() + " " + (z + 0.5) + " 0 0");
        waitForPosition(context, dimension, outside);
        return outside;
    }

    private static void waitForPosition(ClientGameTestContext context, Identifier dimension, BlockPos pos) {
        context.waitFor(client -> client.player != null && client.player.level().dimension().identifier().equals(dimension)
            && client.player.blockPosition().equals(pos) && client.player.onGround());
    }

    private static void verifyBiome(ServerLevel room, int x, ResourceKey<Biome> expected) {
        for (BlockPos pos : BlockPos.betweenClosed(x, -64, 0, x + 15, -49, 15)) {
            if (!room.getBiome(pos).is(expected)) {
                throw new AssertionError("Expected " + expected.identifier() + " at " + pos + ", got " + room.getBiome(pos));
            }
        }
    }

    private static void rightClickBlock(ClientGameTestContext context, BlockPos pos) {
        aimAtBlock(context, pos);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
    }

    private static void aimAtBlock(ClientGameTestContext context, BlockPos pos) {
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
    }
}
