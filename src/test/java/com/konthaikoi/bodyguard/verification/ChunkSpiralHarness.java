package com.konthaikoi.bodyguard.verification;

import com.konthaikoi.bodyguard.data.ChunkSpiral;
import java.util.HashSet;
import java.util.Set;

/** Pure-Java regression gate for the 10,000 chunk square spiral. */
public final class ChunkSpiralHarness {
    private ChunkSpiralHarness() {}

    public static void main(String[] args) {
        ChunkSpiral.Cursor cursor = ChunkSpiral.origin();
        Set<Long> visited = new HashSet<>();
        visited.add(pack(cursor.x(), cursor.z()));
        int priorX = cursor.x();
        int priorZ = cursor.z();
        for (int i = 1; i < 10_000; i++) {
            cursor = ChunkSpiral.next(cursor);
            int dx = Math.abs(cursor.x() - priorX);
            int dz = Math.abs(cursor.z() - priorZ);
            check(dx + dz == 1, "each visited chunk must be cardinally adjacent");
            check(visited.add(pack(cursor.x(), cursor.z())), "the spiral must not revisit a chunk");
            check(Math.abs(cursor.x()) <= 51 && Math.abs(cursor.z()) <= 51,
                    "10,000 visited chunks must stay in a bounded square");
            priorX = cursor.x();
            priorZ = cursor.z();
        }
        check(visited.size() == 10_000, "the complete route must contain 10,000 unique chunks");
        System.out.println("ChunkSpiralHarness: 10,000 unique, adjacent chunks passed.");
    }

    private static long pack(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
