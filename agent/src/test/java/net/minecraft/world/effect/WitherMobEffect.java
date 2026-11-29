package net.minecraft.world.effect;

public class WitherMobEffect {
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        int interval = 40 >> amplifier;
        return interval > 0 ? duration % interval == 0 : true;
    }
}
