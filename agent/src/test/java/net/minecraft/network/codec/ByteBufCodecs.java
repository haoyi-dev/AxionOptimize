package net.minecraft.network.codec;

import net.minecraft.resources.ResourceKey;
public interface ByteBufCodecs {
    int[] calls = {0};
    static StreamCodec registry(ResourceKey key) {
        calls[0]++;
        return (buf, value) -> buf.encoded = buf.offset + value;
    }
}
