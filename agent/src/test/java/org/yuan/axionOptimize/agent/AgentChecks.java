package org.yuan.axionOptimize.agent;

import java.util.SplittableRandom;
import net.minecraft.network.VarLong;

public final class AgentChecks {
    private static volatile long sink;
    private static long exercise(long[] inputs) {
        long start = System.nanoTime();
        long sum = 0;
        for (int round = 0; round < 120; round++) {
            for (long value : inputs) sum += VarLong.getByteSize(value);
        }
        sink = sum;
        return System.nanoTime() - start;
    }

    public static void main(String[] args) throws Exception {
        EntityChecks.run();
        byte[] original;
        try (var input = VarLong.class.getResourceAsStream("VarLong.class")) {
            original = java.util.Objects.requireNonNull(input).readAllBytes();
        }
        var rewrite = VarLongPatch.INSTANCE.rewrite(original);
        if (rewrite == null || VarLongPatch.INSTANCE.rewrite(rewrite) != null) throw new AssertionError("signature");
        long[] values = new long[65536];
        int[] expected = new int[values.length];
        var random = new SplittableRandom(71021);
        for (int i = 0; i < values.length; i++) {
            values[i] = random.nextLong() >>> (i % 64);
            if (i < 192) values[i] = (1L << (i / 3)) + (i % 3) - 1;
            expected[i] = VarLong.getByteSize(values[i]);
        }
        for (int i = 0; i < 3; i++) exercise(values);
        long baseline = exercise(values);
        if (OptimizationAgent.install("1.21.4", VarLong.class)) throw new AssertionError();
        if (!OptimizationAgent.install("1.21.1", VarLong.class)) throw new AssertionError("install");
        for (int i = 0; i < values.length; i++)
            if (expected[i] != VarLong.getByteSize(values[i])) throw new AssertionError(i);
        for (int i = 0; i < 3; i++) exercise(values);
        long patched = exercise(values);
        if (!OptimizationAgent.rollback(VarLong.class)) throw new AssertionError("rollback");
        if (OptimizationAgent.rollback(VarLong.class)) throw new AssertionError("double rollback");
        for (int i = 0; i < values.length; i++)
            if (expected[i] != VarLong.getByteSize(values[i])) throw new AssertionError(i);
        System.out.printf("OK 65536 inputs; baseline %.2f ns/call; patched %.2f ns/call%n",
            (double) baseline / (values.length * 120), (double) patched / (values.length * 120));
    }
}

