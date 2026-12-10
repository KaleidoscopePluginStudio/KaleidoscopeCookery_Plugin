package ict.minesunshineone.kaleido.tundra;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

/** Resolves status effect translation keys for the inventory overlay. */
public final class EffectStatusNames {
    private EffectStatusNames() { }

    public static MutableComponent name(Identifier id, String language) {
        String key = "effect." + id.getNamespace() + "." + id.getPath().replace('/', '.');
        return Component.translatable(key);
    }
}
