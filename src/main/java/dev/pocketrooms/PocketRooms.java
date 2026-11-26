package dev.pocketrooms;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class PocketRooms implements ModInitializer {
    private static final Identifier DOORWAY_ID = id("doorway");
    private static final ResourceKey<Level> ROOMS = ResourceKey.create(Registries.DIMENSION, id("rooms"));
    private static final ResourceKey<Block> DOORWAY_KEY = ResourceKey.create(Registries.BLOCK, DOORWAY_ID);

    private static final int WIDTH = 8;
    private static final int HEIGHT = 5;
    private static final int FLOOR_Y = 64;
    private static final BlockPos ARRIVAL = new BlockPos(4, FLOOR_Y + 1, 5);
    private static final BlockPos EXIT = new BlockPos(4, FLOOR_Y + 1, 2);

    private static final AttachmentType<GlobalPos> RETURN_POINT =
        AttachmentRegistry.createPersistent(id("return_point"), GlobalPos.CODEC);
    private static final Block DOORWAY = new DoorwayBlock(
        BlockBehaviour.Properties.of().setId(DOORWAY_KEY).strength(-1.0F, 3_600_000.0F).noLootTable()
    );

    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.BLOCK, DOORWAY_KEY, DOORWAY);
        var itemKey = ResourceKey.create(Registries.ITEM, DOORWAY_ID);
        Registry.register(BuiltInRegistries.ITEM, itemKey, new BlockItem(DOORWAY, new Item.Properties().setId(itemKey)));
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) ->
            !level.dimension().equals(ROOMS) || !isRoomInfrastructure(pos));
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("pocket_rooms", path);
    }

    private static boolean isRoomInfrastructure(BlockPos pos) {
        return pos.equals(EXIT) || (
            pos.getX() >= 0 && pos.getX() <= WIDTH + 1
            && pos.getZ() >= 0 && pos.getZ() <= WIDTH + 1
            && pos.getY() >= FLOOR_Y && pos.getY() <= FLOOR_Y + HEIGHT + 1
            && isBoundary(pos)
        );
    }

    private static boolean isBoundary(BlockPos pos) {
        return pos.getY() == FLOOR_Y || pos.getY() == FLOOR_Y + HEIGHT + 1
            || pos.getX() == 0 || pos.getX() == WIDTH + 1
            || pos.getZ() == 0 || pos.getZ() == WIDTH + 1;
    }

    private static void prepareRoom(ServerLevel room) {
        if (room.getBlockState(EXIT).is(DOORWAY)) {
            return;
        }

        for (BlockPos pos : BlockPos.betweenClosed(0, FLOOR_Y, 0, WIDTH + 1, FLOOR_Y + HEIGHT + 1, WIDTH + 1)) {
            if (isBoundary(pos)) {
                // A visible walking surface helps players judge distance in the void.
                Block block = Blocks.BARRIER;
                if (pos.getY() == FLOOR_Y && pos.getX() > 0 && pos.getX() <= WIDTH
                    && pos.getZ() > 0 && pos.getZ() <= WIDTH) {
                    block = Blocks.POLISHED_DEEPSLATE;
                }
                room.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        room.setBlock(EXIT, DOORWAY.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static void enter(ServerPlayer player) {
        ServerLevel origin = player.level();
        ServerLevel room = origin.getServer().getLevel(ROOMS);
        if (room == null) {
            player.sendOverlayMessage(Component.translatable("message.pocket_rooms.missing_room"));
            return;
        }

        prepareRoom(room);
        Vec3 landing = DismountHelper.findSafeDismountLocation(EntityTypes.PLAYER, room, ARRIVAL, true);
        if (landing == null) {
            player.sendOverlayMessage(Component.translatable("message.pocket_rooms.blocked_arrival"));
            return;
        }
        GlobalPos returnPoint = GlobalPos.of(origin.dimension(), player.blockPosition());
        if (player.teleport(transition(room, landing, 180.0F, 0.0F)) != null) {
            player.setAttached(RETURN_POINT, returnPoint);
            player.sendOverlayMessage(Component.translatable("message.pocket_rooms.entered"));
        }
    }

    private static void exit(ServerPlayer player) {
        GlobalPos returnPoint = player.getAttached(RETURN_POINT);
        TeleportTransition destination = TeleportTransition.createDefault(
            player, TeleportTransition.PLACE_PORTAL_TICKET
        );
        if (returnPoint != null) {
            ServerLevel origin = player.level().getServer().getLevel(returnPoint.dimension());
            if (origin != null) {
                Vec3 landing = DismountHelper.findSafeDismountLocation(EntityTypes.PLAYER, origin, returnPoint.pos(), true);
                if (landing != null) {
                    destination = transition(origin, landing, player.getYRot(), player.getXRot());
                }
            }
        }
        if (player.teleport(destination) != null) {
            player.removeAttached(RETURN_POINT);
        }
    }

    private static TeleportTransition transition(ServerLevel level, Vec3 position, float yaw, float pitch) {
        return new TeleportTransition(level, position, Vec3.ZERO, yaw, pitch, TeleportTransition.PLACE_PORTAL_TICKET);
    }

    private static final class DoorwayBlock extends Block {
        private DoorwayBlock(Properties properties) {
            super(properties);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (player instanceof ServerPlayer serverPlayer) {
                if (level.dimension().equals(ROOMS)) {
                    exit(serverPlayer);
                } else {
                    enter(serverPlayer);
                }
            }
            return InteractionResult.SUCCESS;
        }
    }
}
