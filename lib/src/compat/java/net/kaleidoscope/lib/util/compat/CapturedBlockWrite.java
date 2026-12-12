package net.kaleidoscope.lib.util.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Objects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.craftbukkit.block.CraftBlockState;

/**
 * Preserves native captured block records during tree generation rollback and inspects Paper/Folia
 * block-capture state across MC 1.21.1-26.3 without statically linking Folia-only RegionizedWorldData.
 */
public final class CapturedBlockWrite {
    private static final MethodHandle GET_FLAGS = resolveGetFlags();
    private static final MethodHandle SET_FLAGS = resolveSetFlags();
    private static final MethodHandle SET_BLOCK = resolveSetBlock();
    private static final CaptureAccess CAPTURE = resolveCaptureAccess();

    private record CaptureAccess(
            MethodHandle currentWorldData,
            MethodHandle captureBlockStates,
            MethodHandle captureTreeGeneration,
            MethodHandle capturedBlockStates,
            MethodHandle capturedTileEntities
    ) { }

    private final Map<Object, Object> states;
    private final Object pos;
    private final Object target;
    private final Object before;
    private final BlockState beforeState;
    private final int beforeFlags;
    private Object written;
    private int writtenFlags;

    public CapturedBlockWrite(Map<Object, Object> states, Object pos, Object target) {
        this.states = Objects.requireNonNull(states);
        this.pos = Objects.requireNonNull(pos);
        this.target = Objects.requireNonNull(target);
        this.before = states.get(pos);
        this.beforeState = this.before == null ? null : ((CraftBlockState) this.before).getHandle();
        this.beforeFlags = this.before == null ? 0 : readFlags((CraftBlockState) this.before);
    }

    private static CaptureAccess resolveCaptureAccess() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        try {
            if (VersionHelper.hasFoliaPatch) {
                Method getter = Level.class.getMethod("getCurrentWorldData");
                Class<?> dataClass = getter.getReturnType();
                MethodHandle worldData = lookup.unreflect(getter)
                        .asType(MethodType.methodType(Object.class, Object.class));
                return buildAccess(lookup, worldData, dataClass);
            }
            return buildAccess(lookup, null, Level.class);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static CaptureAccess buildAccess(MethodHandles.Lookup lookup, MethodHandle worldData, Class<?> holder)
            throws ReflectiveOperationException {
        MethodHandle blockStates = unreflectOptionalBoolean(lookup, holder, "captureBlockStates");
        MethodHandle treeGen = unreflectOptionalBoolean(lookup, holder, "captureTreeGeneration");
        MethodHandle capturedBlocks = unreflectOptionalMap(lookup, holder, "capturedBlockStates");
        MethodHandle capturedTiles = unreflectOptionalMap(lookup, holder, "capturedTileEntities");
        return new CaptureAccess(worldData, blockStates, treeGen, capturedBlocks, capturedTiles);
    }

    private static MethodHandle unreflectOptionalBoolean(MethodHandles.Lookup lookup, Class<?> holder, String name) {
        try {
            return lookup.unreflectGetter(holder.getField(name))
                    .asType(MethodType.methodType(boolean.class, Object.class));
        } catch (ReflectiveOperationException absent) {
            return null;
        }
    }

    private static MethodHandle unreflectOptionalMap(MethodHandles.Lookup lookup, Class<?> holder, String name) {
        try {
            return lookup.unreflectGetter(holder.getField(name))
                    .asType(MethodType.methodType(Map.class, Object.class));
        } catch (ReflectiveOperationException absent) {
            return null;
        }
    }

    private static Object resolveHolder(Object level) throws Throwable {
        if (CAPTURE == null || !(level instanceof Level)) {
            return null;
        }
        return CAPTURE.currentWorldData != null ? CAPTURE.currentWorldData.invokeExact(level) : level;
    }

    /**
     * Returns true if Paper or Folia is actively capturing block states or tree generation writes
     * on the given native Level/ServerLevel.
     */
    public static boolean isCapturingBlockStates(Object level) {
        if (CAPTURE == null || !(level instanceof Level)) {
            return false;
        }
        try {
            Object holder = resolveHolder(level);
            if (holder == null) {
                return false;
            }
            boolean blocks = CAPTURE.captureBlockStates != null && (boolean) CAPTURE.captureBlockStates.invokeExact(holder);
            boolean tree = CAPTURE.captureTreeGeneration != null && (boolean) CAPTURE.captureTreeGeneration.invokeExact(holder);
            return blocks || tree;
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot inspect native block capture state", error);
        }
    }

    /**
     * Returns true if no Paper/Folia block or tree capture transaction is active and both
     * capturedBlockStates and capturedTileEntities are empty (or false if Folia world data is unavailable).
     */
    public static boolean isTransactionIdle(Object level) {
        if (CAPTURE == null) {
            return true;
        }
        if (!(level instanceof Level)) {
            return false;
        }
        try {
            Object holder = resolveHolder(level);
            if (holder == null) {
                return false;
            }
            if (CAPTURE.captureBlockStates != null && (boolean) CAPTURE.captureBlockStates.invokeExact(holder)) {
                return false;
            }
            if (CAPTURE.captureTreeGeneration != null && (boolean) CAPTURE.captureTreeGeneration.invokeExact(holder)) {
                return false;
            }
            if (CAPTURE.capturedBlockStates != null) {
                Map<?, ?> blocks = (Map<?, ?>) CAPTURE.capturedBlockStates.invokeExact(holder);
                if (blocks != null && !blocks.isEmpty()) {
                    return false;
                }
            }
            if (CAPTURE.capturedTileEntities != null) {
                Map<?, ?> tiles = (Map<?, ?>) CAPTURE.capturedTileEntities.invokeExact(holder);
                if (tiles != null && !tiles.isEmpty()) {
                    return false;
                }
            }
            return true;
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot inspect native capture transaction state", error);
        }
    }

    private static MethodHandle resolveGetFlags() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (String name : new String[]{"getFlags", "getFlag"}) {
            try {
                return lookup.unreflect(CraftBlockState.class.getMethod(name));
            } catch (NoSuchMethodException ignored) {
                // Try next candidate
            } catch (IllegalAccessException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
        throw new ExceptionInInitializerError("Cannot locate CraftBlockState.getFlags/getFlag");
    }

    private static MethodHandle resolveSetFlags() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (String name : new String[]{"setFlags", "setFlag"}) {
            try {
                return lookup.unreflect(CraftBlockState.class.getMethod(name, int.class));
            } catch (NoSuchMethodException ignored) {
                // Try next candidate
            } catch (IllegalAccessException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
        throw new ExceptionInInitializerError("Cannot locate CraftBlockState.setFlags/setFlag");
    }

    private static MethodHandle resolveSetBlock() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (String name : new String[]{"setBlock", "setData"}) {
            try {
                return lookup.unreflect(CraftBlockState.class.getMethod(name, BlockState.class));
            } catch (NoSuchMethodException ignored) {
                // Try next candidate
            } catch (IllegalAccessException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
        try {
            Field dataField = CraftBlockState.class.getDeclaredField("data");
            dataField.setAccessible(true);
            return MethodHandles.lookup().unreflectSetter(dataField);
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static int readFlags(CraftBlockState state) {
        try {
            return (int) GET_FLAGS.invoke(state);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot read CraftBlockState flags", error);
        }
    }

    private static void writeFlags(CraftBlockState state, int flags) {
        try {
            SET_FLAGS.invoke(state, flags);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot write CraftBlockState flags", error);
        }
    }

    private static void writeBlock(CraftBlockState state, BlockState blockState) {
        try {
            SET_BLOCK.invoke(state, blockState);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot write CraftBlockState block state", error);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Map<Object, Object> activeStates(Object level) {
        if (CAPTURE == null || CAPTURE.captureTreeGeneration == null || CAPTURE.capturedBlockStates == null
                || !(level instanceof Level)) {
            return null;
        }
        try {
            Object holder = resolveHolder(level);
            if (holder == null) {
                return null;
            }
            return (boolean) CAPTURE.captureTreeGeneration.invokeExact(holder)
                    ? (Map) CAPTURE.capturedBlockStates.invokeExact(holder)
                    : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public void capture() {
        this.written = this.states.get(this.pos);
        if (this.written != null) {
            this.writtenFlags = readFlags((CraftBlockState) this.written);
        }
    }

    public boolean matches() {
        return this.written != null
                && this.states.get(this.pos) == this.written
                && ((CraftBlockState) this.written).getHandle() == this.target
                && readFlags((CraftBlockState) this.written) == this.writtenFlags;
    }

    public void restore() {
        if (!matches()) {
            return;
        }
        if (this.before == null) {
            this.states.remove(this.pos, this.written);
            return;
        }
        if (this.before == this.written) {
            CraftBlockState record = (CraftBlockState) this.before;
            writeBlock(record, this.beforeState);
            writeFlags(record, this.beforeFlags);
        } else {
            this.states.replace(this.pos, this.written, this.before);
        }
    }
}
