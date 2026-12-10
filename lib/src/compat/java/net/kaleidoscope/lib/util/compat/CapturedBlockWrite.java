package net.kaleidoscope.lib.util.compat;

import io.papermc.paper.threadedregions.RegionizedWorldData;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Objects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.craftbukkit.block.CraftBlockState;

/**
 * Preserves native captured block records during tree generation rollback across Paper and Folia.
 */
public final class CapturedBlockWrite {
    private static volatile Field legacyCaptureTreeField;
    private static volatile Field legacyCapturedStatesField;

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
            RegionizedWorldData data = nativeLevel.getCurrentWorldData();
            return data.captureTreeGeneration ? (Map) data.capturedBlockStates : null;
        } catch (LinkageError nonFolia) {
            try {
                if (legacyCaptureTreeField == null) {
                    Field capture = Level.class.getField("captureTreeGeneration");
                    Field statesField = Level.class.getField("capturedBlockStates");
                    legacyCaptureTreeField = capture;
                    legacyCapturedStatesField = statesField;
                }
                if (legacyCaptureTreeField.getBoolean(nativeLevel)) {
                    return (Map) legacyCapturedStatesField.get(nativeLevel);
                }
                return null;
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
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
