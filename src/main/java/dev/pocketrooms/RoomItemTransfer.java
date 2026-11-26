package dev.pocketrooms;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.base.CombinedStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.base.FilteringStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleVariantStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;

final class RoomItemTransfer {
    private static final int BUFFER_SLOTS = 5;
    private static final TicketType ROOM_TICKET = new TicketType(100,
        TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION | TicketType.FLAG_KEEP_DIMENSION_ACTIVE);
    private static final AttachmentType<Map<UUID, Buffers>> LIVE_BUFFERS =
        AttachmentRegistry.createDefaulted(id("live_item_buffers"), HashMap::new);
    private static final AttachmentType<Map<UUID, SavedBuffers>> SAVED_BUFFERS =
        AttachmentRegistry.createPersistent(id("item_buffers"), Codec.unboundedMap(UUIDUtil.STRING_CODEC, SavedBuffers.CODEC));

    static void register() {
        Registry.register(BuiltInRegistries.TICKET_TYPE, id("automation"), ROOM_TICKET);
    }

    static void keepTicking(ServerLevel room, BlockPos corner) {
        // A room fits in one chunk. Refresh a short-lived ticket while its outside gateway ticks.
        room.getChunkSource().addTicket(
            new Ticket(ROOM_TICKET, ChunkLevel.byStatus(FullChunkStatus.ENTITY_TICKING)), ChunkPos.containing(corner));
    }

    static void clearBuffers(ServerLevel room) {
        room.removeAttached(LIVE_BUFFERS);
        room.removeAttached(SAVED_BUFFERS);
    }

    static Storage<ItemVariant> storage(ServerLevel room, UUID roomId, boolean interior, Direction side) {
        if (side != Direction.UP && side != Direction.DOWN) {
            return null;
        }
        Buffers buffers = room.getAttachedOrCreate(LIVE_BUFFERS).computeIfAbsent(roomId, id -> new Buffers(room, id));
        if (side == Direction.UP) {
            return interior ? buffers.output.insert : buffers.input.insert;
        }
        return interior ? buffers.input.extract : buffers.output.extract;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("pocket_rooms", path);
    }

    private record SavedBuffers(List<ItemStack> input, List<ItemStack> output) {
        private static final Codec<List<ItemStack>> ITEMS = ItemStack.OPTIONAL_CODEC.listOf(0, BUFFER_SLOTS);
        private static final Codec<SavedBuffers> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ITEMS.fieldOf("input").forGetter(SavedBuffers::input),
            ITEMS.fieldOf("output").forGetter(SavedBuffers::output)
        ).apply(instance, SavedBuffers::new));
        private static final SavedBuffers EMPTY = new SavedBuffers(List.of(), List.of());
    }

    private static final class Buffers {
        private final Buffer input;
        private final Buffer output;

        private Buffers(ServerLevel room, UUID roomId) {
            SavedBuffers saved = room.getAttachedOrElse(SAVED_BUFFERS, Map.of()).getOrDefault(roomId, SavedBuffers.EMPTY);
            Runnable onCommit = () -> save(room, roomId);
            input = new Buffer(saved.input(), onCommit);
            output = new Buffer(saved.output(), onCommit);
        }

        private void save(ServerLevel room, UUID roomId) {
            var saved = new HashMap<>(room.getAttachedOrElse(SAVED_BUFFERS, Map.of()));
            if (input.isEmpty() && output.isEmpty()) {
                saved.remove(roomId);
            } else {
                saved.put(roomId, new SavedBuffers(input.items(), output.items()));
            }
            if (saved.isEmpty()) {
                room.removeAttached(SAVED_BUFFERS);
            } else {
                room.setAttached(SAVED_BUFFERS, Map.copyOf(saved));
            }
        }
    }

    private static final class Buffer {
        private final List<Slot> slots;
        private final Storage<ItemVariant> insert;
        private final Storage<ItemVariant> extract;

        private Buffer(List<ItemStack> saved, Runnable onCommit) {
            var loaded = new ArrayList<Slot>(BUFFER_SLOTS);
            for (int i = 0; i < BUFFER_SLOTS; i++) {
                loaded.add(new Slot(i < saved.size() ? saved.get(i) : ItemStack.EMPTY, onCommit));
            }
            slots = List.copyOf(loaded);
            var storage = new CombinedStorage<>(slots);
            insert = FilteringStorage.insertOnlyOf(storage);
            extract = FilteringStorage.extractOnlyOf(storage);
        }

        private boolean isEmpty() {
            return slots.stream().allMatch(Slot::isResourceBlank);
        }

        private List<ItemStack> items() {
            return slots.stream().map(slot -> slot.variant.toStack((int) slot.amount)).toList();
        }
    }

    private static final class Slot extends SingleVariantStorage<ItemVariant> {
        private final Runnable onCommit;

        private Slot(ItemStack stack, Runnable onCommit) {
            variant = ItemVariant.of(stack);
            amount = stack.getCount();
            this.onCommit = onCommit;
        }

        @Override
        protected ItemVariant getBlankVariant() {
            return ItemVariant.blank();
        }

        @Override
        protected long getCapacity(ItemVariant variant) {
            return variant.toStack().getMaxStackSize();
        }

        @Override
        protected void onFinalCommit() {
            onCommit.run();
        }
    }
}
