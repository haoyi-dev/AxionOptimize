package net.minecraft.network.codec;

import net.minecraft.network.RegistryFriendlyByteBuf;
public interface StreamCodec {
    void encode(RegistryFriendlyByteBuf buf, int value);
}
