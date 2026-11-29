package org.yuan.axionOptimize.agent;

import java.util.function.BiPredicate;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.world.effect.RegenerationMobEffect;
import net.minecraft.world.effect.PoisonMobEffect;
import net.minecraft.world.effect.WitherMobEffect;

final class EntityChecks {
    static void run() {
        checkEffect(RegenerationMobEffect.class, new RegenerationMobEffect()::shouldApplyEffectTickThisTick, 50);
        checkEffect(PoisonMobEffect.class, new PoisonMobEffect()::shouldApplyEffectTickThisTick, 25);
        checkEffect(WitherMobEffect.class, new WitherMobEffect()::shouldApplyEffectTickThisTick, 40);
        var packet = new ClientboundAddEntityPacket();
        encode(packet);
        int baseline = ByteBufCodecs.calls[0];
        if (!OptimizationAgent.install("1.21.1", packet.getClass())) throw new AssertionError("spawn patch");
        encode(packet);
        if (ByteBufCodecs.calls[0] != baseline + 1) throw new AssertionError("codec reuse");
        if (!OptimizationAgent.rollback(packet.getClass())) throw new AssertionError("spawn rollback");
        encode(packet);
        if (ByteBufCodecs.calls[0] != baseline + 101) throw new AssertionError("codec rollback");
    }

    private static void encode(ClientboundAddEntityPacket packet) {
        for (int index = 0; index < 100; index++) {
            var buffer = new RegistryFriendlyByteBuf(index);
            packet.write(buffer);
            if (buffer.encoded != index + 13) throw new AssertionError("wrong registry");
        }
    }

    private static void checkEffect(Class<?> type, BiPredicate<Integer, Integer> tick, int base) {
        if (!OptimizationAgent.install("1.21.1", type)) throw new AssertionError(type);
        for (int amplifier = -32; amplifier <= 255; amplifier++) {
            int step = base >> amplifier;
            for (int duration = -1024; duration <= 1024; duration++) {
                if (tick.test(duration, amplifier) != (step == 0 || duration % step == 0)) throw new AssertionError(type);
            }
            for (int duration : new int[]{Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                if (tick.test(duration, amplifier) != (step == 0 || duration % step == 0)) throw new AssertionError(type);
            }
        }
        if (!OptimizationAgent.rollback(type)) throw new AssertionError(type);
    }
}
