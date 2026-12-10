package net.kaleidoscope.lib.util.compat;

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
 * without statically linking Folia-only RegionizedWorldData.
 */
public final class CapturedBlockWrite {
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
        this.beforeFlags = this.before == null ? 0 : ((CraftBlockState) this.before).getFlags();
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
            this.writtenFlags = ((CraftBlockState) this.written).getFlags();
        }
    }

    public boolean matches() {
        return this.written != null
                && this.states.get(this.pos) == this.written
                && ((CraftBlockState) this.written).getHandle() == this.target
                && ((CraftBlockState) this.written).getFlags() == this.writtenFlags;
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
            record.setBlock(this.beforeState);
            record.setFlags(this.beforeFlags);
        } else {
            this.states.replace(this.pos, this.written, this.before);
        }
    }
}
