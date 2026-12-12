package net.kaleidoscope.lib.util.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Objects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.craftbukkit.block.CraftBlockState;

/**
 * Preserves native captured block records during tree generation rollback across Paper and Folia
 * and MC 1.21.1-26.3 (getFlag/getFlags, setFlag/setFlags, setData/setBlock) without statically
 * linking Folia-only RegionizedWorldData.
 */
public final class CapturedBlockWrite {
    private static final MethodHandle GET_FLAGS = resolveGetFlags();
    private static final MethodHandle SET_FLAGS = resolveSetFlags();
    private static final MethodHandle SET_BLOCK = resolveSetBlock();

    private static volatile Method foliaWorldDataMethod;
    private static volatile Field foliaCaptureTreeField;
    private static volatile Field foliaCapturedStatesField;
    private static volatile Field paperCaptureTreeField;
    private static volatile Field paperCapturedStatesField;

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
        if (!(level instanceof Level nativeLevel)) {
            return null;
        }
        try {
            if (VersionHelper.hasFoliaPatch) {
                Method getter = foliaWorldDataMethod;
                if (getter == null) {
                    getter = Level.class.getMethod("getCurrentWorldData");
                    foliaWorldDataMethod = getter;
                }
                Object data = getter.invoke(nativeLevel);
                if (data == null) {
                    return null;
                }
                Field capture = foliaCaptureTreeField;
                Field statesField = foliaCapturedStatesField;
                if (capture == null || statesField == null) {
                    capture = data.getClass().getField("captureTreeGeneration");
                    statesField = data.getClass().getField("capturedBlockStates");
                    foliaCaptureTreeField = capture;
                    foliaCapturedStatesField = statesField;
                }
                return capture.getBoolean(data) ? (Map) statesField.get(data) : null;
            }
            Field capture = paperCaptureTreeField;
            Field statesField = paperCapturedStatesField;
            if (capture == null || statesField == null) {
                capture = Level.class.getField("captureTreeGeneration");
                statesField = Level.class.getField("capturedBlockStates");
                paperCaptureTreeField = capture;
                paperCapturedStatesField = statesField;
            }
            return capture.getBoolean(nativeLevel) ? (Map) statesField.get(nativeLevel) : null;
        } catch (ReflectiveOperationException ignored) {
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
