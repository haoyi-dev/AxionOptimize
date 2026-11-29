package net.minecraft.world.effect;

public class PoisonMobEffect {
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        int interval = 25 >> amplifier;
        return interval > 0 ? duration % interval == 0 : true;
    }
}
