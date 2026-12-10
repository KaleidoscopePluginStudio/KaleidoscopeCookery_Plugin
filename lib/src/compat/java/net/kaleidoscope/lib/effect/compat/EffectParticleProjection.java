package net.kaleidoscope.lib.effect.compat;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * JDK-only server-loader state for merged custom effect particles. Must stay a single class (0 inner classes).
 */
public final class EffectParticleProjection {
    public final WeakReference<Object> actor;
    public final Map<UUID, List<Object>> contributions = new ConcurrentHashMap<>();
    private List<Object> previous = List.of();
    private List<Object> installed;
    private boolean baseAmbient;
    private boolean updating;
    public boolean failed;
    public boolean ambient;

    public EffectParticleProjection(Object actor) {
        this.actor = new WeakReference<>(Objects.requireNonNull(actor));
    }

    public boolean begin() {
        if (this.updating) {
            return false;
        }
        this.updating = true;
        return true;
    }

    public void end() {
        this.updating = false;
    }

    public List<Object> merge(List<?> current, boolean currentAmbient, Map<UUID, Boolean> enabled, boolean nativeRefresh) {
        List<Object> base = new ArrayList<>(current.size());
        int removed = 0;
        if (nativeRefresh) {
            base.addAll(current);
            this.baseAmbient = currentAmbient;
        } else {
            IdentityHashMap<Object, Integer> counts = new IdentityHashMap<>();
            for (Object value : this.previous) {
                Integer existing = counts.get(value);
                counts.put(value, existing == null ? 1 : existing + 1);
            }
            for (Object value : current) {
                Integer count = counts.get(value);
                if (count == null || count == 0) {
                    base.add(value);
                } else {
                    removed++;
                    if (count == 1) {
                        counts.remove(value);
                    } else {
                        counts.put(value, count - 1);
                    }
                }
            }
            if ((this.installed != current && removed == 0) || currentAmbient) {
                this.baseAmbient = currentAmbient;
            }
        }
        List<Object> own = new ArrayList<>();
        for (Map.Entry<UUID, List<Object>> entry : this.contributions.entrySet()) {
            if (Boolean.TRUE.equals(enabled.get(entry.getKey()))) {
                own.addAll(entry.getValue());
            }
        }
        this.previous = List.copyOf(own);
        base.addAll(own);
        this.ambient = own.isEmpty() ? this.baseAmbient : false;
        this.installed = List.copyOf(base);
        return this.installed;
    }
}
