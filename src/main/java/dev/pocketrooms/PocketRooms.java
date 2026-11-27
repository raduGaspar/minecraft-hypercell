package dev.pocketrooms;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Continuation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.predicates.LootItemKilledByPlayerCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceCondition;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class PocketRooms implements ModInitializer {
    private static final Identifier DOORWAY_ID = id("doorway");
    private static final UUID LEGACY_ROOM_ID = new UUID(0, 0);
    private static final ResourceKey<Level> ROOMS = ResourceKey.create(Registries.DIMENSION, id("rooms"));
    private static final ResourceKey<Level> NETHER_ROOMS = ResourceKey.create(Registries.DIMENSION, id("rooms_nether"));
    private static final ResourceKey<Level> END_ROOMS = ResourceKey.create(Registries.DIMENSION, id("rooms_end"));
    private static final List<ResourceKey<Level>> POCKET_DIMENSIONS = List.of(ROOMS, NETHER_ROOMS, END_ROOMS);
    private static final ResourceKey<Block> DOORWAY_KEY = ResourceKey.create(Registries.BLOCK, DOORWAY_ID);

    private static final int ROOM_SIZE = 16;
    private static final int LEGACY_WIDTH = 10;
    private static final int LEGACY_HEIGHT = 7;
    private static final int LEGACY_SPACING = 32;
    private static final int FLOOR_Y = 64;
    private static final int GRID_WIDTH = 1024;
    private static final BlockPos ARRIVAL = new BlockPos(4, FLOOR_Y + 1, 5);
    private static final BlockPos EXIT = new BlockPos(4, FLOOR_Y + 1, 2);
    private static final List<Pose> LANDING_POSES = List.of(Pose.STANDING, Pose.CROUCHING, Pose.SWIMMING);

    private static final AttachmentType<GlobalPos> RETURN_POINT =
        AttachmentRegistry.createPersistent(id("return_point"), GlobalPos.CODEC);
    private static final AttachmentType<List<GlobalPos>> RETURN_PATH =
        AttachmentRegistry.createPersistent(id("return_path"), GlobalPos.CODEC.listOf());
    private static final AttachmentType<Map<UUID, Integer>> ROOM_SLOTS =
        AttachmentRegistry.createPersistent(id("room_slots"), Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.INT));
    private static final AttachmentType<Map<String, RoomSize>> ROOM_SIZES =
        AttachmentRegistry.createPersistent(id("room_sizes"), Codec.unboundedMap(Codec.STRING, RoomSize.CODEC));
    private static final AttachmentType<Integer> LAST_LEGACY_SLOT =
        AttachmentRegistry.createPersistent(id("last_legacy_slot"), Codec.INT);
    private static final AttachmentType<Map<UUID, BlockPos>> ROOM_GATEWAYS =
        AttachmentRegistry.createPersistent(id("room_gateways"), Codec.unboundedMap(UUIDUtil.STRING_CODEC, BlockPos.CODEC));
    private static final AttachmentType<Map<UUID, GlobalPos>> AUTOMATION_ENTRANCES =
        AttachmentRegistry.createPersistent(id("automation_entrances"), Codec.unboundedMap(UUIDUtil.STRING_CODEC, GlobalPos.CODEC));
    private static final AttachmentType<Map<UUID, UUID>> GATEWAY_TOKENS =
        AttachmentRegistry.createPersistent(id("gateway_tokens"), Codec.unboundedMap(UUIDUtil.STRING_CODEC, UUIDUtil.STRING_CODEC));
    private static final AttachmentType<Integer> RESET_CURSOR =
        AttachmentRegistry.createPersistent(id("reset_cursor"), Codec.INT);
    private static final AttachmentType<UUID> RESET_GENERATION =
        AttachmentRegistry.create(id("reset_generation"), builder -> builder.persistent(UUIDUtil.STRING_CODEC).copyOnDeath());
    private static final AttachmentType<CommandSourceStack> RESET_REQUESTER =
        AttachmentRegistry.create(id("reset_requester"));
    private static final DataComponentType<UUID> ROOM_ID = DataComponentType.<UUID>builder()
        .persistent(UUIDUtil.STRING_CODEC).networkSynchronized(UUIDUtil.STREAM_CODEC).build();
    private static final DataComponentType<RoomSize> ROOM_SIZE_COMPONENT = DataComponentType.<RoomSize>builder()
        .persistent(RoomSize.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(RoomSize.CODEC)).build();
    private static final DataComponentType<Boolean> ROOM_GATEWAY = DataComponentType.<Boolean>builder()
        .persistent(Codec.BOOL).build();
    private static final DataComponentType<UUID> GATEWAY_TOKEN = DataComponentType.<UUID>builder()
        .persistent(UUIDUtil.STRING_CODEC).networkSynchronized(UUIDUtil.STREAM_CODEC).build();
    private static final Block DOORWAY = new DoorwayBlock(
        BlockBehaviour.Properties.of().setId(DOORWAY_KEY).strength(2.0F, 3_600_000.0F).requiresCorrectToolForDrops().noLootTable()
    );
    private static final BlockEntityType<DoorwayEntity> DOORWAY_ENTITY =
        FabricBlockEntityTypeBuilder.create(DoorwayEntity::new, DOORWAY).build();

    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.BLOCK, DOORWAY_KEY, DOORWAY);
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, DOORWAY_ID, DOORWAY_ENTITY);
        Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id("room_id"), ROOM_ID);
        Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id("room_size"), ROOM_SIZE_COMPONENT);
        Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id("room_gateway"), ROOM_GATEWAY);
        Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id("gateway_token"), GATEWAY_TOKEN);
        var itemKey = ResourceKey.create(Registries.ITEM, DOORWAY_ID);
        Registry.register(BuiltInRegistries.ITEM, itemKey, new DoorwayItem(new Item.Properties().setId(itemKey)));
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, id("expand_doorway"), ExpandDoorwayRecipe.SERIALIZER);
        var wardenLoot = EntityTypes.WARDEN.getDefaultLootTable().orElseThrow();
        LootTableEvents.MODIFY.register((key, table, source, registries) -> {
            if (source.isBuiltin() && key.equals(wardenLoot)) {
                table.withPool(LootPool.lootPool()
                    .when(LootItemKilledByPlayerCondition.killedByPlayer())
                    .when(LootItemRandomChanceCondition.randomChance(0.05F))
                    .add(LootItem.lootTableItem(DOORWAY)));
            }
        });
        RoomItemTransfer.register();
        ItemStorage.SIDED.registerForBlockEntities((entity, side) ->
            entity instanceof DoorwayEntity doorway ? findItemStorage(doorway, side) : null, DOORWAY_ENTITY);
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) ->
            !isRoomInfrastructure(level, pos) && (!state.is(DOORWAY) || player.getMainHandItem().is(ItemTags.PICKAXES)));
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> {
            if (state.is(DOORWAY)) {
                dropDoorway(level, pos, entity);
            }
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) ->
            dispatcher.register(Commands.literal("pocketrooms")
                .then(Commands.literal("exit").executes(context -> {
                    var source = context.getSource();
                    var player = source.getPlayerOrException();
                    if (!isPocketDimension(player.level().dimension())) {
                        source.sendFailure(Component.translatable("message.pocket_rooms.inside_only"));
                        return 0;
                    }
                    exit(player);
                    return 1;
                }))
                .then(Commands.literal("recover_gateway").executes(context ->
                    recoverGateway(context.getSource(), context.getSource().getPlayerOrException())))
                .then(Commands.literal("give_gateway").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                    .executes(context -> {
                        var source = context.getSource();
                        if (!source.getPlayerOrException().addItem(new ItemStack(DOORWAY))) {
                            source.sendFailure(Component.translatable("message.pocket_rooms.inventory_full"));
                            return 0;
                        }
                        return 1;
                    }))
                .then(Commands.literal("reset").requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
                    .executes(context -> {
                        context.getSource().sendFailure(Component.translatable("message.pocket_rooms.reset_confirm"));
                        return 0;
                    })
                    .then(Commands.literal("confirm").executes(context -> startReset(context.getSource()))))));
        ServerTickEvents.END_SERVER_TICK.register(PocketRooms::tickResets);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.player;
            if (isPocketDimension(player.level().dimension())) {
                UUID generation = player.level().getAttached(RESET_GENERATION);
                if (generation != null && !generation.equals(player.getAttached(RESET_GENERATION))) {
                    saveReturnPath(player, returnPath(player).stream()
                        .filter(point -> !isPocketDimension(point.dimension())).toList());
                    exit(player);
                }
            }
        });
    }

    private static int startReset(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        List<ServerLevel> rooms = POCKET_DIMENSIONS.stream().map(server::getLevel).filter(Objects::nonNull).toList();
        if (rooms.isEmpty()) {
            source.sendFailure(Component.translatable("message.pocket_rooms.missing_room"));
            return 0;
        }
        if (isResetting(server)) {
            source.sendFailure(Component.translatable("message.pocket_rooms.reset_running"));
            return 0;
        }
        if (rooms.stream().anyMatch(room -> !room.players().isEmpty())) {
            source.sendFailure(Component.translatable("message.pocket_rooms.reset_occupied"));
            return 0;
        }
        UUID generation = UUID.randomUUID();
        for (ServerLevel room : rooms) {
            room.setAttached(RESET_GENERATION, generation);
            if (room.dimension().equals(ROOMS)) {
                room.setAttached(RESET_CURSOR, 0);
            } else if (room.hasAttached(ROOM_SLOTS)) {
                room.setAttached(RESET_CURSOR, 1);
            }
        }
        server.overworld().setAttached(RESET_REQUESTER, source);
        source.sendSuccess(() -> Component.translatable("message.pocket_rooms.reset_started"), false);
        return 1;
    }

    private static boolean isResetting(MinecraftServer server) {
        for (ResourceKey<Level> dimension : POCKET_DIMENSIONS) {
            ServerLevel room = server.getLevel(dimension);
            if (room != null && room.hasAttached(RESET_CURSOR)) {
                return true;
            }
        }
        return false;
    }

    private static void tickResets(MinecraftServer server) {
        boolean pending = false;
        for (ResourceKey<Level> dimension : POCKET_DIMENSIONS) {
            ServerLevel room = server.getLevel(dimension);
            if (room != null && room.hasAttached(RESET_CURSOR)) {
                tickReset(room);
                pending |= room.hasAttached(RESET_CURSOR);
            }
        }
        if (!pending && server.overworld().hasAttached(RESET_REQUESTER)) {
            CommandSourceStack requester = server.overworld().removeAttached(RESET_REQUESTER);
            requester.sendSuccess(() -> Component.translatable("message.pocket_rooms.reset_done"), false);
        }
    }

    private static void tickReset(ServerLevel room) {
        Integer slot = room.getAttached(RESET_CURSOR);
        if (slot == null || !room.players().isEmpty()) {
            return;
        }
        BlockPos corner = roomCorner(room, slot);
        RoomSize size = roomSize(room, slot);
        RoomItemTransfer.keepTicking(room, corner, size.width);
        for (int x = 0; x < size.width; x += ROOM_SIZE) {
            BlockPos chunk = corner.offset(x, 0, 0);
            if (!room.areEntitiesLoaded(ChunkPos.containing(chunk).pack()) || !room.isLoaded(chunk.offset(EXIT))) {
                return;
            }
        }

        clearRoom(room, corner, size);
        if (slot < lastRoomSlot(room)) {
            room.setAttached(RESET_CURSOR, nextRoomSlot(room, slot));
            return;
        }
        RoomItemTransfer.clearBuffers(room);
        room.removeAttached(ROOM_SLOTS);
        room.removeAttached(ROOM_SIZES);
        room.removeAttached(LAST_LEGACY_SLOT);
        room.removeAttached(ROOM_GATEWAYS);
        room.removeAttached(AUTOMATION_ENTRANCES);
        room.removeAttached(GATEWAY_TOKENS);
        room.removeAttached(RESET_CURSOR);
    }

    private static void clearRoom(ServerLevel room, BlockPos corner, RoomSize size) {
        BlockPos min = corner.offset(0, FLOOR_Y, 0);
        BlockPos max = corner.offset(size.width - 1, FLOOR_Y + size.height - 1, size.depth - 1);
        setRoomBiome(room, corner, size, room.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID));
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (!room.isEmptyBlock(pos)) {
                room.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
            }
        }
        var bounds = new BoundingBox(min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ());
        room.getBlockTicks().clearArea(bounds);
        room.getFluidTicks().clearArea(bounds);
        room.getEntitiesOfClass(Entity.class, new AABB(Vec3.atLowerCornerOf(min), Vec3.atLowerCornerOf(max.offset(1, 1, 1))),
            entity -> !(entity instanceof Player)).forEach(Entity::discard);
    }

    private static void dropDoorway(Level level, BlockPos pos, BlockEntity entity) {
        ItemStack stack = new ItemStack(DOORWAY);
        if (isRoomExit(level, pos, entity)) {
            int slot = roomSlotAt(level, pos);
            UUID roomId = roomIdAt(level, slot);
            saveGatewayPosition(level, roomId, pos);
            stack.set(ROOM_ID, roomId);
            stack.set(ROOM_SIZE_COMPONENT, roomSize(level, slot));
            stack.set(ROOM_GATEWAY, true);
            stack.set(GATEWAY_TOKEN, renewGatewayToken(level, roomId));
        } else if (entity instanceof DoorwayEntity entry) {
            if (level instanceof ServerLevel exterior && !isPocketDimension(level.dimension())) {
                releaseAutomationEntrance(exterior, entry);
            }
            stack.set(ROOM_ID, entry.roomId);
            stack.set(ROOM_SIZE_COMPONENT, entry.size);
            stack.set(DataComponents.CUSTOM_NAME, entry.customName);
        } else {
            stack.set(ROOM_ID, LEGACY_ROOM_ID);
            stack.set(ROOM_SIZE_COMPONENT, RoomSize.LEGACY);
        }
        Block.popResource(level, pos, stack);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("pocket_rooms", path);
    }

    public static boolean isPocketDimension(ResourceKey<Level> dimension) {
        return POCKET_DIMENSIONS.contains(dimension);
    }

    private static ResourceKey<Level> pocketDimensionFor(ResourceKey<Level> origin) {
        if (origin.equals(Level.NETHER) || origin.equals(NETHER_ROOMS)) {
            return NETHER_ROOMS;
        }
        if (origin.equals(Level.END) || origin.equals(END_ROOMS)) {
            return END_ROOMS;
        }
        return ROOMS;
    }

    private static ServerLevel findAssignedPocket(MinecraftServer server, UUID roomId) {
        if (roomId.equals(LEGACY_ROOM_ID)) {
            return server.getLevel(ROOMS);
        }
        // The saved slot is the binding. Moving the doorway leaves that slot and its contents intact.
        for (ResourceKey<Level> dimension : POCKET_DIMENSIONS) {
            ServerLevel room = server.getLevel(dimension);
            if (room != null && room.getAttachedOrElse(ROOM_SLOTS, Map.of()).containsKey(roomId)) {
                return room;
            }
        }
        return null;
    }

    private static Storage<ItemVariant> findItemStorage(DoorwayEntity doorway, Direction side) {
        if (!(doorway.getLevel() instanceof ServerLevel level) || side == null) {
            return null;
        }
        if (isPocketDimension(level.dimension())) {
            return !level.hasAttached(RESET_CURSOR) && doorway.gateway && doorway.getBlockPos().equals(
                level.getAttachedOrElse(ROOM_GATEWAYS, Map.of()).get(doorway.roomId))
                ? RoomItemTransfer.storage(level, doorway.roomId, true, side) : null;
        }
        ServerLevel room = findAssignedPocket(level.getServer(), doorway.roomId);
        return room != null && claimAutomationEntrance(room, level, doorway)
            ? RoomItemTransfer.storage(room, doorway.roomId, false, side) : null;
    }

    private static boolean claimAutomationEntrance(ServerLevel room, ServerLevel exterior, DoorwayEntity doorway) {
        if (room.hasAttached(RESET_CURSOR) || !room.getAttachedOrElse(ROOM_GATEWAYS, Map.of()).containsKey(doorway.roomId)) {
            return false;
        }
        var entrances = room.getAttachedOrElse(AUTOMATION_ENTRANCES, Map.of());
        GlobalPos position = GlobalPos.of(exterior.dimension(), doorway.getBlockPos());
        GlobalPos current = entrances.get(doorway.roomId);
        if (current != null && !current.equals(position)) {
            ServerLevel previousLevel = exterior.getServer().getLevel(current.dimension());
            if (previousLevel != null && (!previousLevel.isLoaded(current.pos())
                || previousLevel.getBlockEntity(current.pos()) instanceof DoorwayEntity previous
                    && previous.roomId.equals(doorway.roomId))) {
                return false;
            }
        }
        if (!position.equals(current)) {
            var updated = new HashMap<>(entrances);
            updated.put(doorway.roomId, position);
            room.setAttached(AUTOMATION_ENTRANCES, Map.copyOf(updated));
        }
        return true;
    }

    private static void releaseAutomationEntrance(ServerLevel exterior, DoorwayEntity doorway) {
        ServerLevel room = findAssignedPocket(exterior.getServer(), doorway.roomId);
        if (room != null) {
            var entrances = room.getAttachedOrElse(AUTOMATION_ENTRANCES, Map.of());
            if (GlobalPos.of(exterior.dimension(), doorway.getBlockPos()).equals(entrances.get(doorway.roomId))) {
                var updated = new HashMap<>(entrances);
                updated.remove(doorway.roomId);
                room.setAttached(AUTOMATION_ENTRANCES, Map.copyOf(updated));
            }
        }
    }

    private static void tickExteriorGateway(ServerLevel exterior, DoorwayEntity doorway) {
        if (exterior.getGameTime() % 20 != 0) {
            return;
        }
        ServerLevel room = findAssignedPocket(exterior.getServer(), doorway.roomId);
        if (room != null && claimAutomationEntrance(room, exterior, doorway)) {
            int slot = doorway.roomId.equals(LEGACY_ROOM_ID) ? 0
                : room.getAttachedOrElse(ROOM_SLOTS, Map.of()).getOrDefault(doorway.roomId, -1);
            if (slot >= 0) {
                RoomItemTransfer.keepTicking(room, roomCorner(room, slot), roomSize(room, slot).width);
            }
        }
    }

    private static boolean isRoomInfrastructure(Level level, BlockPos pos) {
        int slot = roomSlotAt(level, pos);
        if (slot < 0) {
            return false;
        }
        RoomSize size = roomSize(level, slot);
        BlockPos local = pos.subtract(roomCorner(level, slot));
        return local.getX() < size.width && local.getZ() < size.depth
            && local.getY() >= FLOOR_Y && local.getY() < FLOOR_Y + size.height
            && isBoundary(local, size);
    }

    private static boolean isRoomExit(Level level, BlockPos pos, BlockEntity entity) {
        int slot = roomSlotAt(level, pos);
        if (slot < 0) {
            return false;
        }
        Map<UUID, BlockPos> gateways = level.getAttachedOrElse(ROOM_GATEWAYS, Map.of());
        if (entity instanceof DoorwayEntity doorway && doorway.gateway) {
            return pos.equals(gateways.get(doorway.roomId));
        }
        return slot <= lastLegacySlot(level) && pos.equals(roomCorner(level, slot).offset(EXIT))
            && !gateways.containsKey(roomIdAt(level, slot));
    }

    private static int lastLegacySlot(Level level) {
        if (!level.dimension().equals(ROOMS)) {
            return -1;
        }
        return level.getAttachedOrElse(LAST_LEGACY_SLOT, level.getAttachedOrElse(ROOM_SLOTS, Map.of()).size());
    }

    private static RoomSize roomSize(Level level, int slot) {
        return slot <= lastLegacySlot(level) ? RoomSize.LEGACY
            : level.getAttachedOrElse(ROOM_SIZES, Map.of()).getOrDefault(Integer.toString(slot), RoomSize.STANDARD);
    }

    private static int lastRoomSlot(Level level) {
        var slots = level.getAttachedOrElse(ROOM_SLOTS, Map.of());
        return slots.isEmpty() ? 0 : Collections.max(slots.values());
    }

    private static int nextRoomSlot(Level level, int slot) {
        int firstModernSlot = lastLegacySlot(level) + 1;
        // A wide room at the end of a row can extend one chunk beyond the grid's usual edge.
        if (slot >= firstModernSlot && (slot - firstModernSlot) % GRID_WIDTH < GRID_WIDTH - 1
            && roomSize(level, slot).width > ROOM_SIZE) {
            return slot + 2;
        }
        return slot + 1;
    }

    private static UUID roomIdAt(Level level, int slot) {
        if (slot == 0) {
            return LEGACY_ROOM_ID;
        }
        return level.getAttachedOrElse(ROOM_SLOTS, Map.of()).entrySet().stream()
            .filter(entry -> entry.getValue() == slot).findFirst().orElseThrow().getKey();
    }

    private static int roomSlotAt(Level level, BlockPos pos) {
        if (!isPocketDimension(level.dimension())) {
            return -1;
        }
        int lastLegacy = lastLegacySlot(level);
        boolean legacy = lastLegacy >= 0 && pos.getZ() >= 0;
        int spacing = legacy ? LEGACY_SPACING : ROOM_SIZE;
        int column = Math.floorDiv(pos.getX(), spacing);
        int row = lastLegacy >= 0 && !legacy ? -Math.floorDiv(pos.getZ(), spacing) - 1
            : Math.floorDiv(pos.getZ(), spacing);
        if (column < 0 || column > GRID_WIDTH || row < 0 || row >= GRID_WIDTH) {
            return -1;
        }
        int slot = row * GRID_WIDTH + column;
        if (legacy) {
            return column < GRID_WIDTH && slot <= lastLegacy ? slot : -1;
        }
        slot += lastLegacy + 1;
        if (column > 0 && roomSize(level, slot - 1).width > ROOM_SIZE) {
            return slot - 1;
        }
        if (column == GRID_WIDTH) {
            return -1;
        }
        return (slot == 0 && level.dimension().equals(ROOMS))
            || level.getAttachedOrElse(ROOM_SLOTS, Map.of()).containsValue(slot) ? slot : -1;
    }

    private static BlockPos roomCorner(Level level, int slot) {
        int lastLegacy = lastLegacySlot(level);
        if (slot <= lastLegacy) {
            return new BlockPos(slot % GRID_WIDTH * LEGACY_SPACING, 0, slot / GRID_WIDTH * LEGACY_SPACING);
        }
        int index = slot - lastLegacy - 1;
        int row = index / GRID_WIDTH;
        return new BlockPos(index % GRID_WIDTH * ROOM_SIZE, 0, (lastLegacy >= 0 ? -row - 1 : row) * ROOM_SIZE);
    }

    private static boolean isBoundary(BlockPos pos, RoomSize size) {
        return pos.getY() == FLOOR_Y || pos.getY() == FLOOR_Y + size.height - 1
            || pos.getX() == 0 || pos.getX() == size.width - 1
            || pos.getZ() == 0 || pos.getZ() == size.depth - 1;
    }

    private static void setRoomBiome(ServerLevel room, BlockPos corner, RoomSize size, Holder<Biome> biome) {
        int minX = QuartPos.fromBlock(corner.getX());
        int minY = QuartPos.fromBlock(FLOOR_Y);
        int minZ = QuartPos.fromBlock(corner.getZ());
        int maxX = QuartPos.fromBlock(corner.getX() + size.width - 1);
        int maxY = QuartPos.fromBlock(FLOOR_Y + size.height - 1);
        int maxZ = QuartPos.fromBlock(corner.getZ() + size.depth - 1);
        List<ChunkAccess> chunks = new ArrayList<>();
        for (int offset = 0; offset < size.width; offset += ROOM_SIZE) {
            var chunk = room.getChunkAt(corner.offset(offset, 0, 0));
            chunk.fillBiomesFromNoise((x, y, z) -> x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ
                ? biome : chunk.getNoiseBiome(x, y, z));
            chunk.markUnsaved();
            chunks.add(chunk);
        }
        room.getChunkSource().chunkMap.resendBiomesForChunks(chunks);
    }

    private static void prepareRoom(ServerLevel room, int slot, UUID roomId, BlockPos corner, Holder<Biome> biome) {
        if (room.getAttachedOrElse(ROOM_GATEWAYS, Map.of()).containsKey(roomId)) {
            return;
        }
        BlockPos exit = corner.offset(EXIT);
        boolean legacy = slot <= lastLegacySlot(room);
        if (legacy && room.getBlockState(exit).is(DOORWAY)) {
            setGateway(room, roomId, exit);
            return;
        }

        RoomSize size = roomSize(room, slot);
        setRoomBiome(room, corner, size, biome);
        for (BlockPos pos : BlockPos.betweenClosed(0, FLOOR_Y, 0, size.width - 1, FLOOR_Y + size.height - 1, size.depth - 1)) {
            if (isBoundary(pos, size)) {
                // A visible walking surface helps players judge distance in the void.
                Block block = Blocks.BARRIER;
                if (pos.getY() == FLOOR_Y && pos.getX() > 0 && pos.getX() < size.width - 1
                    && pos.getZ() > 0 && pos.getZ() < size.depth - 1) {
                    block = Blocks.BEDROCK;
                }
                room.setBlock(corner.offset(pos), block.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        room.setBlock(exit, DOORWAY.defaultBlockState(), Block.UPDATE_CLIENTS);
        setGateway(room, roomId, exit);
    }

    private static void setGateway(Level level, UUID roomId, BlockPos pos) {
        var doorway = level.getBlockEntity(pos) instanceof DoorwayEntity existing ? existing : null;
        if (doorway == null) {
            doorway = new DoorwayEntity(pos, level.getBlockState(pos));
            level.setBlockEntity(doorway);
        }
        doorway.roomId = roomId;
        doorway.gateway = true;
        doorway.setChanged();
        saveGatewayPosition(level, roomId, pos);
    }

    private static void saveGatewayPosition(Level level, UUID roomId, BlockPos pos) {
        var gateways = new HashMap<>(level.getAttachedOrElse(ROOM_GATEWAYS, Map.of()));
        gateways.put(roomId, pos.immutable());
        level.setAttached(ROOM_GATEWAYS, Map.copyOf(gateways));
    }

    private static UUID renewGatewayToken(Level level, UUID roomId) {
        UUID token = UUID.randomUUID();
        var tokens = new HashMap<>(level.getAttachedOrElse(GATEWAY_TOKENS, Map.of()));
        tokens.put(roomId, token);
        level.setAttached(GATEWAY_TOKENS, Map.copyOf(tokens));
        return token;
    }

    private static int recoverGateway(CommandSourceStack source, ServerPlayer player) {
        ServerLevel room = player.level();
        if (room.hasAttached(RESET_CURSOR)) {
            source.sendFailure(Component.translatable("message.pocket_rooms.reset_running"));
            return 0;
        }
        BlockPos playerPos = player.blockPosition();
        int slot = roomSlotAt(room, playerPos);
        if (slot < 0 || !isRoomInterior(room, slot, playerPos)) {
            source.sendFailure(Component.translatable("message.pocket_rooms.inside_only"));
            return 0;
        }

        UUID roomId = roomIdAt(room, slot);
        BlockPos corner = roomCorner(room, slot);
        BlockPos oldPos = room.getAttachedOrElse(ROOM_GATEWAYS, Map.of()).getOrDefault(roomId, corner.offset(EXIT));
        if (room.getBlockState(oldPos).is(DOORWAY) && isRoomExit(room, oldPos, room.getBlockEntity(oldPos))) {
            source.sendFailure(Component.translatable("message.pocket_rooms.gateway_exists", oldPos.toShortString()));
            return 0;
        }

        BlockPos replacement = findGatewaySpace(room, slot, corner);
        if (replacement == null || !room.setBlock(replacement, DOORWAY.defaultBlockState(), Block.UPDATE_ALL)) {
            source.sendFailure(Component.translatable("message.pocket_rooms.gateway_no_space"));
            return 0;
        }
        setGateway(room, roomId, replacement);
        renewGatewayToken(room, roomId);
        source.sendSuccess(() -> Component.translatable("message.pocket_rooms.gateway_restored", replacement.toShortString()), false);
        return 1;
    }

    private static BlockPos findGatewaySpace(ServerLevel room, int slot, BlockPos corner) {
        BlockPos original = corner.offset(EXIT);
        if (canRestoreGatewayAt(room, original)) {
            return original;
        }
        RoomSize size = roomSize(room, slot);
        for (BlockPos pos : BlockPos.betweenClosed(corner.offset(1, FLOOR_Y + 1, 1),
            corner.offset(size.width - 2, FLOOR_Y + size.height - 2, size.depth - 2))) {
            if (canRestoreGatewayAt(room, pos)) {
                return pos.immutable();
            }
        }
        return null;
    }

    private static boolean canRestoreGatewayAt(ServerLevel room, BlockPos pos) {
        return room.isEmptyBlock(pos) && room.getBlockState(pos.below()).isFaceSturdy(room, pos.below(), Direction.UP)
            && room.getEntitiesOfClass(Player.class, new AABB(pos)).isEmpty();
    }

    private static void enter(ServerPlayer player, BlockPos doorway) {
        ServerLevel origin = player.level();
        MinecraftServer server = origin.getServer();
        if (isResetting(server)) {
            player.sendOverlayMessage(Component.translatable("message.pocket_rooms.reset_running"));
            return;
        }
        var entry = origin.getBlockEntity(doorway) instanceof DoorwayEntity existing ? existing : null;
        if (entry == null) {
            entry = new DoorwayEntity(doorway, origin.getBlockState(doorway));
            origin.setBlockEntity(entry);
            entry.setChanged();
        }
        UUID roomId = entry.roomId;
        ServerLevel room = findAssignedPocket(server, roomId);
        if (room == null && !roomId.equals(LEGACY_ROOM_ID)) {
            room = server.getLevel(pocketDimensionFor(origin.dimension()));
        }
        if (room == null) {
            player.sendOverlayMessage(Component.translatable("message.pocket_rooms.missing_room"));
            return;
        }
        if (room.dimension().equals(ROOMS) && room.getAttached(LAST_LEGACY_SLOT) == null) {
            int existingRooms = room.getAttachedOrElse(ROOM_SLOTS, Map.of()).size();
            boolean hasLegacyRooms = existingRooms > 0 || room.getBlockState(ARRIVAL.below()).is(Blocks.BEDROCK);
            room.setAttached(LAST_LEGACY_SLOT, hasLegacyRooms ? existingRooms : -1);
        }

        int slot = 0;
        if (!LEGACY_ROOM_ID.equals(roomId)) {
            Map<UUID, Integer> slots = room.getAttachedOrElse(ROOM_SLOTS, Map.of());
            slot = slots.getOrDefault(roomId, 0);
            if (slot == 0) {
                slot = slots.isEmpty() ? 1 : nextRoomSlot(room, lastRoomSlot(room));
                if (slot >= GRID_WIDTH * GRID_WIDTH) {
                    player.sendOverlayMessage(Component.translatable("message.pocket_rooms.no_slots"));
                    return;
                }
                var updatedSlots = new HashMap<>(slots);
                updatedSlots.put(roomId, slot);
                room.setAttached(ROOM_SLOTS, Map.copyOf(updatedSlots));
                if (entry.size != RoomSize.STANDARD && entry.size != RoomSize.LEGACY) {
                    var sizes = new HashMap<>(room.getAttachedOrElse(ROOM_SIZES, Map.of()));
                    sizes.put(Integer.toString(slot), entry.size);
                    room.setAttached(ROOM_SIZES, Map.copyOf(sizes));
                }
            }
        }

        BlockPos corner = roomCorner(room, slot);
        prepareRoom(room, slot, roomId, corner, origin.getBiome(doorway));
        if (!isPocketDimension(origin.dimension())) {
            claimAutomationEntrance(room, origin, entry);
        }
        RoomLanding landing = findRoomLanding(room, slot, player);
        if (landing == null) {
            player.sendOverlayMessage(Component.translatable("message.pocket_rooms.blocked_arrival"));
            return;
        }
        GlobalPos returnPoint = GlobalPos.of(origin.dimension(), player.blockPosition());
        if (player.teleport(transition(room, landing.position(), 180.0F, 0.0F)) != null) {
            player.setPose(landing.pose());
            UUID generation = room.getAttached(RESET_GENERATION);
            if (generation != null) {
                player.setAttached(RESET_GENERATION, generation);
            }
            var path = new ArrayList<>(isPocketDimension(origin.dimension()) ? returnPath(player) : List.<GlobalPos>of());
            path.add(returnPoint);
            saveReturnPath(player, path);
            player.sendOverlayMessage(Component.translatable("message.pocket_rooms.entered"));
        }
    }

    private record RoomLanding(Vec3 position, Pose pose) {}

    private static RoomLanding findRoomLanding(ServerLevel room, int slot, ServerPlayer player) {
        BlockPos corner = roomCorner(room, slot);
        BlockPos arrival = corner.offset(ARRIVAL);
        if (room.isEmptyBlock(arrival)) {
            Vec3 position = supportedAirPosition(room, arrival);
            if (position != null && canLandInPose(room, player, position, Pose.STANDING)) {
                return new RoomLanding(position, Pose.STANDING);
            }
        }
        RoomSize size = roomSize(room, slot);
        BlockPos min = corner.offset(1, FLOOR_Y + 1, 1);
        BlockPos max = corner.offset(size.width - 2, FLOOR_Y + size.height - 2, size.depth - 2);
        RoomLanding[] best = new RoomLanding[1];
        room.findBlocksIn(min, max).filterState(BlockState::isAir).forEachUntil((pos, state) -> {
            Vec3 position = supportedAirPosition(room, pos);
            if (position != null) {
                for (Pose pose : LANDING_POSES) {
                    if (best[0] != null && pose == best[0].pose()) {
                        break;
                    }
                    if (canLandInPose(room, player, position, pose)) {
                        best[0] = new RoomLanding(position, pose);
                        return Continuation.abortIf(pose == Pose.STANDING);
                    }
                }
            }
            return Continuation.CONTINUE;
        });
        return best[0];
    }

    private static Vec3 supportedAirPosition(ServerLevel room, BlockPos pos) {
        if (EntityTypes.PLAYER.isBlockDangerous(room.getBlockState(pos.below()))) {
            return null;
        }
        double floor = room.getBlockFloorHeight(pos);
        return DismountHelper.isBlockFloorValid(floor) ? Vec3.upFromBottomCenterOf(pos, floor) : null;
    }

    private static boolean canLandInPose(ServerLevel room, ServerPlayer player, Vec3 position, Pose pose) {
        // Minecraft uses the swimming pose for crawling on land.
        AABB bounds = player.getLocalBoundsForPose(pose).move(position);
        BlockState head = room.getBlockState(BlockPos.containing(position.x, Math.nextDown(bounds.maxY), position.z));
        return !head.is(BlockTags.INVALID_SPAWN_INSIDE) && !EntityTypes.PLAYER.isBlockDangerous(head)
            && DismountHelper.canDismountTo(room, player, bounds);
    }

    private static List<GlobalPos> returnPath(ServerPlayer player) {
        List<GlobalPos> path = player.getAttached(RETURN_PATH);
        if (path != null) {
            return path;
        }
        GlobalPos legacyPoint = player.getAttached(RETURN_POINT);
        return legacyPoint == null ? List.of() : List.of(legacyPoint);
    }

    private static void saveReturnPath(ServerPlayer player, List<GlobalPos> path) {
        player.removeAttached(RETURN_POINT);
        if (path.isEmpty()) {
            player.removeAttached(RETURN_PATH);
        } else {
            player.setAttached(RETURN_PATH, List.copyOf(path));
        }
    }

    private static void exit(ServerPlayer player) {
        List<GlobalPos> path = returnPath(player);
        for (int index = path.size() - 1; index >= 0; index--) {
            GlobalPos returnPoint = path.get(index);
            ServerLevel origin = player.level().getServer().getLevel(returnPoint.dimension());
            if (origin != null) {
                Vec3 landing = DismountHelper.findSafeDismountLocation(EntityTypes.PLAYER, origin, returnPoint.pos(), true);
                if (landing != null) {
                    if (player.teleport(transition(origin, landing, player.getYRot(), player.getXRot())) != null) {
                        saveReturnPath(player, path.subList(0, index));
                    }
                    return;
                }
            }
        }
        TeleportTransition destination = TeleportTransition.createDefault(player, TeleportTransition.PLACE_PORTAL_TICKET);
        if (player.teleport(destination) != null) {
            saveReturnPath(player, List.of());
        }
    }

    private static TeleportTransition transition(ServerLevel level, Vec3 position, float yaw, float pitch) {
        return new TeleportTransition(level, position, Vec3.ZERO, yaw, pitch, TeleportTransition.PLACE_PORTAL_TICKET);
    }

    private enum RoomSize implements StringRepresentable {
        STANDARD("standard", ROOM_SIZE, ROOM_SIZE, ROOM_SIZE),
        WIDE("wide", 32, ROOM_SIZE, ROOM_SIZE),
        TALL("tall", ROOM_SIZE, 32, ROOM_SIZE),
        WIDE_TALL("wide_tall", 32, 32, ROOM_SIZE),
        LEGACY("legacy", LEGACY_WIDTH, LEGACY_HEIGHT, LEGACY_WIDTH);

        private static final Codec<RoomSize> CODEC = StringRepresentable.fromEnum(RoomSize::values);
        private final String name;
        private final int width;
        private final int height;
        private final int depth;

        RoomSize(String name, int width, int height, int depth) {
            this.name = name;
            this.width = width;
            this.height = height;
            this.depth = depth;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    private static final class ExpandDoorwayRecipe extends CustomRecipe {
        private static final ExpandDoorwayRecipe INSTANCE = new ExpandDoorwayRecipe();
        private static final RecipeSerializer<ExpandDoorwayRecipe> SERIALIZER =
            new RecipeSerializer<>(MapCodec.unit(INSTANCE), StreamCodec.unit(INSTANCE));

        @Override
        public boolean matches(CraftingInput input, Level level) {
            return resultSize(input) != null;
        }

        @Override
        public ItemStack assemble(CraftingInput input) {
            RoomSize size = resultSize(input);
            if (size == null) {
                return ItemStack.EMPTY;
            }
            ItemStack result = new ItemStack(DOORWAY);
            result.set(ROOM_SIZE_COMPONENT, size);
            return result;
        }

        @Override
        public RecipeSerializer<ExpandDoorwayRecipe> getSerializer() {
            return SERIALIZER;
        }

        private static RoomSize resultSize(CraftingInput input) {
            if (input.width() > 2 || input.height() > 2 || input.width() * input.height() < 2) {
                return null;
            }
            RoomSize size = input.getItem(0).getOrDefault(ROOM_SIZE_COMPONENT, RoomSize.STANDARD);
            for (int i = 0; i < input.width() * input.height(); i++) {
                ItemStack stack = input.getItem(i);
                if (!stack.is(DOORWAY.asItem()) || stack.has(ROOM_ID) || stack.has(ROOM_GATEWAY)
                    || stack.getOrDefault(ROOM_SIZE_COMPONENT, RoomSize.STANDARD) != size) {
                    return null;
                }
            }
            if (size == RoomSize.LEGACY || size.width * input.width() > 32 || size.height * input.height() > 32) {
                return null;
            }
            if (size.width * input.width() == ROOM_SIZE) {
                return RoomSize.TALL;
            }
            return size.height * input.height() == ROOM_SIZE ? RoomSize.WIDE : RoomSize.WIDE_TALL;
        }
    }

    private static final class DoorwayItem extends BlockItem {
        private DoorwayItem(Properties properties) {
            super(DOORWAY, properties);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                    Consumer<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, context, display, tooltip, flag);
            RoomSize size = stack.getOrDefault(ROOM_SIZE_COMPONENT, RoomSize.STANDARD);
            tooltip.accept(Component.translatable("tooltip.pocket_rooms.room_size", size.width, size.height, size.depth));
            int width = size.width - 2;
            int height = size.height - 2;
            int depth = size.depth - 2;
            tooltip.accept(Component.translatable("tooltip.pocket_rooms.usable_size", width, height, depth, width * height * depth));
        }

        @Override
        protected BlockState getPlacementState(BlockPlaceContext context) {
            ItemStack stack = context.getItemInHand();
            if (context.getLevel() instanceof ServerLevel level && stack.getOrDefault(ROOM_GATEWAY, false)) {
                UUID roomId = stack.get(ROOM_ID);
                BlockPos pos = context.getClickedPos();
                int slot = roomSlotAt(level, pos);
                BlockPos oldPos = roomId == null ? null : level.getAttachedOrElse(ROOM_GATEWAYS, Map.of()).get(roomId);
                if (slot < 0 || !roomIdAt(level, slot).equals(roomId) || oldPos == null
                    || !Objects.equals(stack.get(GATEWAY_TOKEN), level.getAttachedOrElse(GATEWAY_TOKENS, Map.of()).get(roomId))
                    || !isRoomInterior(level, slot, pos)
                    || level.getBlockEntity(oldPos) instanceof DoorwayEntity existing && existing.gateway) {
                    return null;
                }
            }
            return super.getPlacementState(context);
        }
    }

    private static boolean isRoomInterior(Level level, int slot, BlockPos pos) {
        RoomSize size = roomSize(level, slot);
        BlockPos local = pos.subtract(roomCorner(level, slot));
        return local.getX() > 0 && local.getX() < size.width - 1 && local.getZ() > 0 && local.getZ() < size.depth - 1
            && local.getY() > FLOOR_Y && local.getY() < FLOOR_Y + size.height - 1;
    }

    private static final class DoorwayBlock extends Block implements EntityBlock {
        private DoorwayBlock(Properties properties) {
            super(properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new DoorwayEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            if (!(level instanceof ServerLevel exterior) || isPocketDimension(level.dimension()) || type != DOORWAY_ENTITY) {
                return null;
            }
            return (world, pos, block, entity) -> {
                if (entity instanceof DoorwayEntity doorway) {
                    tickExteriorGateway(exterior, doorway);
                }
            };
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState previousState, boolean movedByPiston) {
            super.onPlace(state, level, pos, previousState, movedByPiston);
            if (level instanceof ServerLevel && !previousState.is(this)) {
                // Loading an old chunk does not call onPlace, so only newly placed entrances get an ID.
                var entry = new DoorwayEntity(pos, state);
                entry.roomId = UUID.randomUUID();
                level.setBlockEntity(entry);
            }
        }

        @Override
        public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
            super.setPlacedBy(level, pos, state, placer, stack);
            if (level instanceof ServerLevel && level.getBlockEntity(pos) instanceof DoorwayEntity entry) {
                if (stack.getOrDefault(ROOM_GATEWAY, false)) {
                    setGateway(level, stack.get(ROOM_ID), pos);
                } else {
                    entry.roomId = stack.getOrDefault(ROOM_ID, entry.roomId);
                    entry.size = stack.getOrDefault(ROOM_SIZE_COMPONENT, RoomSize.STANDARD);
                    entry.customName = stack.get(DataComponents.CUSTOM_NAME);
                    entry.setChanged();
                }
            }
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (player instanceof ServerPlayer serverPlayer) {
                if (isRoomExit(level, pos, level.getBlockEntity(pos))) {
                    exit(serverPlayer);
                } else {
                    enter(serverPlayer, pos);
                }
            }
            return InteractionResult.SUCCESS;
        }
    }

    private static final class DoorwayEntity extends BlockEntity {
        // Pre-0.2 doorways have no saved room ID and open the original room.
        private UUID roomId = LEGACY_ROOM_ID;
        private RoomSize size = RoomSize.STANDARD;
        private boolean gateway;
        private Component customName;

        private DoorwayEntity(BlockPos pos, BlockState state) {
            super(DOORWAY_ENTITY, pos, state);
        }

        @Override
        protected void loadAdditional(ValueInput input) {
            super.loadAdditional(input);
            roomId = input.read("room_id", UUIDUtil.STRING_CODEC).orElse(LEGACY_ROOM_ID);
            size = input.read("room_size", RoomSize.CODEC).orElse(RoomSize.STANDARD);
            gateway = input.read("gateway", Codec.BOOL).orElse(false);
            customName = input.read("custom_name", ComponentSerialization.CODEC).orElse(null);
        }

        @Override
        protected void saveAdditional(ValueOutput output) {
            super.saveAdditional(output);
            output.store("room_id", UUIDUtil.STRING_CODEC, roomId);
            if (size != RoomSize.STANDARD) {
                output.store("room_size", RoomSize.CODEC, size);
            }
            if (gateway) {
                output.store("gateway", Codec.BOOL, true);
            }
            if (customName != null) {
                output.store("custom_name", ComponentSerialization.CODEC, customName);
            }
        }
    }
}
