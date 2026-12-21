package com.konthaikoi.bodyguard.data;

/** Deterministic square spiral that visits each chunk once using cardinal steps. */
public final class ChunkSpiral {
    private ChunkSpiral() {}

    public record Cursor(int x, int z, int direction, int legLength,
                         int stepsInLeg, int turnsAtLength) {
        public Cursor {
            if (direction < 0 || direction > 3 || legLength < 1
                    || stepsInLeg < 0 || stepsInLeg >= legLength
                    || turnsAtLength < 0 || turnsAtLength > 1
                    || Math.abs(x) > 10_000 || Math.abs(z) > 10_000) {
                throw new IllegalArgumentException("Invalid chunk spiral cursor");
            }
        }
    }

    public static Cursor origin() {
        return new Cursor(0, 0, 0, 1, 0, 0);
    }

    /** Direction order: east, south, west, north. */
    public static Cursor next(Cursor cursor) {
        if (cursor == null) throw new IllegalArgumentException("cursor");
        int x = cursor.x();
        int z = cursor.z();
        switch (cursor.direction()) {
            case 0 -> x++;
            case 1 -> z++;
            case 2 -> x--;
            case 3 -> z--;
            default -> throw new IllegalArgumentException("Invalid spiral direction");
        }
        int steps = cursor.stepsInLeg() + 1;
        int direction = cursor.direction();
        int length = cursor.legLength();
        int turns = cursor.turnsAtLength();
        if (steps >= length) {
            steps = 0;
            direction = (direction + 1) & 3;
            turns++;
            if (turns == 2) {
                turns = 0;
                length++;
            }
        }
        return new Cursor(x, z, direction, length, steps, turns);
    }
}
