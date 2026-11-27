package dev.pocketrooms;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.NavigableMap;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.border.WorldBorder;

final class PocketRoomLayout {
    private static final int CHUNK_SIZE = 16;

    record Border(int west, int north, int east, int south) {
        private static final Codec<Border> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("west").forGetter(Border::west), Codec.INT.fieldOf("north").forGetter(Border::north),
            Codec.INT.fieldOf("east").forGetter(Border::east), Codec.INT.fieldOf("south").forGetter(Border::south)
        ).apply(instance, Border::new));

        static Border inside(WorldBorder border) {
            return new Border(alignUp(border.getMinX()), alignUp(border.getMinZ()),
                alignDown(border.getMaxX()), alignDown(border.getMaxZ()));
        }
    }

    record Cursor(Border border, int x, int z, int rowEnd) {
        static final Codec<Cursor> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Border.CODEC.fieldOf("border").forGetter(Cursor::border), Codec.INT.fieldOf("x").forGetter(Cursor::x),
            Codec.INT.fieldOf("z").forGetter(Cursor::z), Codec.INT.fieldOf("row_end").forGetter(Cursor::rowEnd)
        ).apply(instance, Cursor::new));
    }

    record Placement(BlockPos corner, Cursor next) {}

    private record Footprint(int slot, int east, int south) {}

    private final HashMap<Integer, NavigableMap<Integer, Footprint>> rows = new HashMap<>();

    void add(int slot, BlockPos corner, int width, int depth) {
        int east = corner.getX() + width;
        int south = corner.getZ() + depth;
        var footprint = new Footprint(slot, east, south);
        for (int z = corner.getZ(); z < south; z += CHUNK_SIZE) {
            rows.computeIfAbsent(Math.floorDiv(z, CHUNK_SIZE), key -> new TreeMap<>()).put(corner.getX(), footprint);
        }
    }

    int roomAt(BlockPos pos) {
        var row = rows.get(Math.floorDiv(pos.getZ(), CHUNK_SIZE));
        if (row == null) {
            return -1;
        }
        var entry = row.floorEntry(pos.getX());
        if (entry == null || entry.getValue().east <= pos.getX() || entry.getValue().south <= pos.getZ()) {
            return -1;
        }
        return entry.getValue().slot;
    }

    Placement find(Border border, Cursor saved, int width, int depth, int y) {
        if (width > border.east - border.west || depth > border.south - border.north) {
            return null;
        }
        Cursor start = new Cursor(border, border.west, border.north, border.north);
        if (saved != null && saved.border.equals(border) && !saved.equals(start)) {
            Placement placement = findInRows(saved, width, depth, y);
            if (placement != null) {
                return placement;
            }
        }
        return findInRows(start, width, depth, y);
    }

    private Placement findInRows(Cursor start, int width, int depth, int y) {
        Border border = start.border;
        int x = start.x;
        int z = start.z;
        int rowEnd = start.rowEnd;
        while (z + depth <= border.south) {
            if (x + width > border.east) {
                z = Math.max(rowEnd, z + CHUNK_SIZE);
                x = border.west;
                rowEnd = z;
                continue;
            }
            int afterConflict = x;
            for (int rowZ = z; rowZ < z + depth; rowZ += CHUNK_SIZE) {
                var row = rows.get(Math.floorDiv(rowZ, CHUNK_SIZE));
                if (row != null) {
                    var entry = row.lowerEntry(x + width);
                    if (entry != null) {
                        afterConflict = Math.max(afterConflict, alignUp(entry.getValue().east));
                    }
                }
            }
            if (afterConflict == x) {
                return new Placement(new BlockPos(x, y, z), new Cursor(border, x + width, z, Math.max(rowEnd, z + depth)));
            }
            x = afterConflict;
        }
        return null;
    }

    private static int alignUp(double coordinate) {
        return (int) Math.ceil(coordinate / CHUNK_SIZE) * CHUNK_SIZE;
    }

    private static int alignDown(double coordinate) {
        return (int) Math.floor(coordinate / CHUNK_SIZE) * CHUNK_SIZE;
    }
}
