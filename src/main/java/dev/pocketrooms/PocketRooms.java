package dev.pocketrooms;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Registry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class PocketRooms implements ModInitializer {
    private static final Identifier DOORWAY_ID = id("doorway");
    private static final UUID LEGACY_ROOM_ID = new UUID(0, 0);
    private static final ResourceKey<Level> ROOMS = ResourceKey.create(Registries.DIMENSION, id("rooms"));
    private static final ResourceKey<Block> DOORWAY_KEY = ResourceKey.create(Registries.BLOCK, DOORWAY_ID);

    private static final int WIDTH = 8;
    private static final int HEIGHT = 5;
    private static final int FLOOR_Y = 64;
    private static final int SLOT_SPACING = 32;
    private static final int GRID_WIDTH = 1024;
    private static final BlockPos ARRIVAL = new BlockPos(4, FLOOR_Y + 1, 5);
    private static final BlockPos EXIT = new BlockPos(4, FLOOR_Y + 1, 2);

    private static final AttachmentType<GlobalPos> RETURN_POINT =
        AttachmentRegistry.createPersistent(id("return_point"), GlobalPos.CODEC);
    private static final AttachmentType<List<GlobalPos>> RETURN_PATH =
        AttachmentRegistry.createPersistent(id("return_path"), GlobalPos.CODEC.listOf());
    private static final AttachmentType<Map<UUID, Integer>> ROOM_SLOTS =
        AttachmentRegistry.createPersistent(id("room_slots"), Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.INT));
    private static final DataComponentType<UUID> ROOM_ID = DataComponentType.<UUID>builder()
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
        var itemKey = ResourceKey.create(Registries.ITEM, DOORWAY_ID);
        Registry.register(BuiltInRegistries.ITEM, itemKey, new BlockItem(DOORWAY, new Item.Properties().setId(itemKey)));
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) ->
            !isRoomInfrastructure(level, pos) && (!state.is(DOORWAY) || player.getMainHandItem().is(ItemTags.PICKAXES)));
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> {
            if (state.is(DOORWAY)) {
                dropDoorway(level, pos, entity);
            }
        });
    }

    private static void dropDoorway(Level level, BlockPos pos, BlockEntity entity) {
        ItemStack stack = new ItemStack(DOORWAY);
        if (entity instanceof DoorwayEntity entry) {
            stack.set(ROOM_ID, entry.roomId);
            stack.set(DataComponents.CUSTOM_NAME, entry.customName);
        } else {
            stack.set(ROOM_ID, LEGACY_ROOM_ID);
        }
        Block.popResource(level, pos, stack);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("pocket_rooms", path);
    }

    private static boolean isRoomInfrastructure(Level level, BlockPos pos) {
        int slot = roomSlotAt(level, pos);
        if (slot < 0) {
            return false;
        }
        BlockPos local = pos.subtract(roomCorner(slot));
        return local.equals(EXIT) || (
            local.getX() <= WIDTH + 1 && local.getZ() <= WIDTH + 1
            && local.getY() >= FLOOR_Y && local.getY() <= FLOOR_Y + HEIGHT + 1
            && isBoundary(local)
        );
    }

    private static boolean isRoomExit(Level level, BlockPos pos) {
        int slot = roomSlotAt(level, pos);
        return slot >= 0 && pos.equals(roomCorner(slot).offset(EXIT));
    }

    private static int roomSlotAt(Level level, BlockPos pos) {
        if (!level.dimension().equals(ROOMS)) {
            return -1;
        }
        int column = Math.floorDiv(pos.getX(), SLOT_SPACING);
        int row = Math.floorDiv(pos.getZ(), SLOT_SPACING);
        if (column < 0 || column >= GRID_WIDTH || row < 0 || row >= GRID_WIDTH) {
            return -1;
        }
        int slot = row * GRID_WIDTH + column;
        return slot <= level.getAttachedOrElse(ROOM_SLOTS, Map.of()).size() ? slot : -1;
    }

    private static BlockPos roomCorner(int slot) {
        return new BlockPos(slot % GRID_WIDTH * SLOT_SPACING, 0, slot / GRID_WIDTH * SLOT_SPACING);
    }

    private static boolean isBoundary(BlockPos pos) {
        return pos.getY() == FLOOR_Y || pos.getY() == FLOOR_Y + HEIGHT + 1
            || pos.getX() == 0 || pos.getX() == WIDTH + 1
            || pos.getZ() == 0 || pos.getZ() == WIDTH + 1;
    }

    private static void prepareRoom(ServerLevel room, BlockPos corner) {
        BlockPos exit = corner.offset(EXIT);
        if (room.getBlockState(exit).is(DOORWAY)) {
            return;
        }

        for (BlockPos pos : BlockPos.betweenClosed(0, FLOOR_Y, 0, WIDTH + 1, FLOOR_Y + HEIGHT + 1, WIDTH + 1)) {
            if (isBoundary(pos)) {
                // A visible walking surface helps players judge distance in the void.
                Block block = Blocks.BARRIER;
                if (pos.getY() == FLOOR_Y && pos.getX() > 0 && pos.getX() <= WIDTH
                    && pos.getZ() > 0 && pos.getZ() <= WIDTH) {
                    block = Blocks.BEDROCK;
                }
                room.setBlock(corner.offset(pos), block.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        room.setBlock(exit, DOORWAY.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static void enter(ServerPlayer player, BlockPos doorway) {
        ServerLevel origin = player.level();
        ServerLevel room = origin.getServer().getLevel(ROOMS);
        if (room == null) {
            player.sendOverlayMessage(Component.translatable("message.pocket_rooms.missing_room"));
            return;
        }

        int slot = 0;
        UUID roomId = origin.getBlockEntity(doorway) instanceof DoorwayEntity entry ? entry.roomId : LEGACY_ROOM_ID;
        if (!LEGACY_ROOM_ID.equals(roomId)) {
            Map<UUID, Integer> slots = room.getAttachedOrElse(ROOM_SLOTS, Map.of());
            slot = slots.getOrDefault(roomId, 0);
            if (slot == 0) {
                slot = slots.size() + 1;
                if (slot >= GRID_WIDTH * GRID_WIDTH) {
                    player.sendOverlayMessage(Component.translatable("message.pocket_rooms.no_slots"));
                    return;
                }
                var updatedSlots = new HashMap<>(slots);
                updatedSlots.put(roomId, slot);
                room.setAttached(ROOM_SLOTS, Map.copyOf(updatedSlots));
            }
        }

        BlockPos corner = roomCorner(slot);
        prepareRoom(room, corner);
        Vec3 landing = DismountHelper.findSafeDismountLocation(EntityTypes.PLAYER, room, corner.offset(ARRIVAL), true);
        if (landing == null) {
            player.sendOverlayMessage(Component.translatable("message.pocket_rooms.blocked_arrival"));
            return;
        }
        GlobalPos returnPoint = GlobalPos.of(origin.dimension(), player.blockPosition());
        if (player.teleport(transition(room, landing, 180.0F, 0.0F)) != null) {
            var path = new ArrayList<>(origin == room ? returnPath(player) : List.<GlobalPos>of());
            path.add(returnPoint);
            saveReturnPath(player, path);
            player.sendOverlayMessage(Component.translatable("message.pocket_rooms.entered"));
        }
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

    private static final class DoorwayBlock extends Block implements EntityBlock {
        private DoorwayBlock(Properties properties) {
            super(properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new DoorwayEntity(pos, state);
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState previousState, boolean movedByPiston) {
            super.onPlace(state, level, pos, previousState, movedByPiston);
            if (level instanceof ServerLevel && !isRoomExit(level, pos) && !previousState.is(this)) {
                // Loading an old chunk does not call onPlace, so only newly placed entrances get an ID.
                var entry = new DoorwayEntity(pos, state);
                entry.roomId = UUID.randomUUID();
                level.setBlockEntity(entry);
            }
        }

        @Override
        public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
            super.setPlacedBy(level, pos, state, placer, stack);
            if (level instanceof ServerLevel && !isRoomExit(level, pos)
                && level.getBlockEntity(pos) instanceof DoorwayEntity entry) {
                entry.roomId = stack.getOrDefault(ROOM_ID, entry.roomId);
                entry.customName = stack.get(DataComponents.CUSTOM_NAME);
                entry.setChanged();
            }
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (player instanceof ServerPlayer serverPlayer) {
                if (isRoomExit(level, pos)) {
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
        private Component customName;

        private DoorwayEntity(BlockPos pos, BlockState state) {
            super(DOORWAY_ENTITY, pos, state);
        }

        @Override
        protected void loadAdditional(ValueInput input) {
            super.loadAdditional(input);
            roomId = input.read("room_id", UUIDUtil.STRING_CODEC).orElse(LEGACY_ROOM_ID);
            customName = input.read("custom_name", ComponentSerialization.CODEC).orElse(null);
        }

        @Override
        protected void saveAdditional(ValueOutput output) {
            super.saveAdditional(output);
            output.store("room_id", UUIDUtil.STRING_CODEC, roomId);
            if (customName != null) {
                output.store("custom_name", ComponentSerialization.CODEC, customName);
            }
        }
    }
}
