package net.minecraft.world.effect;

public class RegenerationMobEffect {
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        int interval = 50 >> amplifier;
        return interval > 0 ? duration % interval == 0 : true;
    }
}
