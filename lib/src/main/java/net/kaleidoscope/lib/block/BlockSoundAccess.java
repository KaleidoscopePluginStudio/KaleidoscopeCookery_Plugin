package net.kaleidoscope.lib.block;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;
import net.momirealms.craftengine.core.block.BlockSounds;
import net.momirealms.craftengine.core.sound.SoundData;
import net.momirealms.craftengine.core.util.Key;

/** CE 26.11 returns SoundData, 26.12 returns Optional<SoundData>. Link each accessor once. */
public final class BlockSoundAccess {
    private static final Key SILENT = Key.of("minecraft:intentionally_empty");
    private static final MethodHandle BREAK = accessor("breakSound");
    private static final MethodHandle PLACE = accessor("placeSound");

    private BlockSoundAccess() { }

    private static MethodHandle accessor(String name) {
        try {
            return MethodHandles.publicLookup().unreflect(BlockSounds.class.getMethod(name))
                    .asType(MethodType.methodType(Object.class, BlockSounds.class));
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    public static SoundData breakSound(BlockSounds sounds) { return read(BREAK, sounds); }
    public static SoundData placeSound(BlockSounds sounds) { return read(PLACE, sounds); }

    private static SoundData read(MethodHandle getter, BlockSounds sounds) {
        try {
            Object value = getter.invokeExact(sounds);
            if (value instanceof Optional<?> option) value = option.orElse(null);
            SoundData sound = (SoundData) value;
            return sound == null || SILENT.equals(sound.id()) ? null : sound;
        } catch (RuntimeException | Error error) {
            throw error;
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot read CraftEngine block sound", error);
        }
    }
}
