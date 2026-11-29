package net.minecraft.network.protocol.game;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
public final class ClientboundAddEntityPacket {
    public void write(RegistryFriendlyByteBuf buf) {
        ByteBufCodecs.registry(Registries.ENTITY_TYPE).encode(buf, 13);
    }
}
