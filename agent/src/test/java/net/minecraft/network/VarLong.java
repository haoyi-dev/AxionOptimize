package net.minecraft.network;

public final class VarLong {
    public static int getByteSize(long value) {
        for (int bytes = 1; bytes < 10; bytes++) {
            if ((value & (-1L << (bytes * 7))) == 0) return bytes;
        }
        return 10;
    }
}

