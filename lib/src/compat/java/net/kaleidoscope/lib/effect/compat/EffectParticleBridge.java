package net.kaleidoscope.lib.effect.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Lives in the server ClassLoader; only JDK values and opaque native objects cross classloaders.
 * Must stay a single class (0 inner/anonymous classes).
 */
public final class EffectParticleBridge {
    private static final ConcurrentMap<UUID, EffectParticleProjection> STATES = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> OWNERS = new ConcurrentHashMap<>();
    private static AutoCloseable control;
    private static MethodHandle dataHandle;
    private static MethodHandle getHandle;
    private static MethodHandle setHandle;
    private static Object particlesKey;
    private static Object ambienceKey;

    private EffectParticleBridge() { }

    public static synchronized void configure(
            Method dataGetter, Method reader, Method writer, Object particleKey, Object ambientKey) {
        if (dataHandle == null) {
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                dataHandle = lookup.unreflect(dataGetter);
                getHandle = lookup.unreflect(reader);
                setHandle = lookup.unreflect(writer);
                particlesKey = particleKey;
                ambienceKey = ambientKey;
            } catch (IllegalAccessException error) {
                throw new IllegalStateException("Cannot unreflect native status particle accessors", error);
            }
        }
    }

    public static synchronized void register(UUID owner, Supplier<AutoCloseable> install) {
        if (OWNERS.containsKey(owner)) {
            throw new IllegalStateException("Duplicate particle owner");
        }
        if (control == null) {
            control = Objects.requireNonNull(install.get());
        }
        OWNERS.put(owner, Boolean.TRUE);
    }

    public static void disable(UUID owner) {
        if (OWNERS.containsKey(owner)) {
            OWNERS.replace(owner, Boolean.FALSE);
        }
        for (Map.Entry<UUID, EffectParticleProjection> entry : STATES.entrySet()) {
            EffectParticleProjection state = entry.getValue();
            if (state.contributions.remove(owner) != null && state.contributions.isEmpty() && state.actor.get() == null) {
                STATES.remove(entry.getKey(), state);
            }
        }
    }

    public static synchronized void unregister(UUID owner) {
        Boolean previous = OWNERS.remove(owner);
        if (previous == null) {
            return;
        }
        for (Map.Entry<UUID, EffectParticleProjection> entry : STATES.entrySet()) {
            EffectParticleProjection state = entry.getValue();
            state.contributions.remove(owner);
            if (state.contributions.isEmpty()) {
                STATES.remove(entry.getKey(), state);
            }
        }
        if (OWNERS.isEmpty() && control != null) {
            try {
                control.close();
                control = null;
                STATES.clear();
            } catch (Exception error) {
                OWNERS.put(owner, previous);
                throw new IllegalStateException("Cannot restore native effect particle updates", error);
            }
        }
    }

    public static void update(UUID owner, Object actor, UUID id, List<?> values) {
        if (!Boolean.TRUE.equals(OWNERS.get(owner))) {
            return;
        }
        EffectParticleProjection state = STATES.get(id);
        if (state == null || state.actor.get() != actor) {
            EffectParticleProjection created = new EffectParticleProjection(actor);
            EffectParticleProjection existing = STATES.putIfAbsent(id, created);
            if (existing != null && existing.actor.get() == actor) {
                state = existing;
            } else {
                STATES.put(id, created);
                state = created;
            }
        }
        state.contributions.put(owner, List.copyOf(values));
        refresh(actor, id, false);
    }

    public static void remove(UUID owner, Object actor, UUID id) {
        EffectParticleProjection state = STATES.get(id);
        if (state == null || state.actor.get() != actor) {
            return;
        }
        state.contributions.remove(owner);
        refresh(actor, id, false);
        if (state.contributions.isEmpty()) {
            STATES.remove(id, state);
        }
    }

    public static void discard(UUID owner, Object actor, UUID id) {
        EffectParticleProjection state = STATES.get(id);
        if (state == null || state.actor.get() != actor) {
            return;
        }
        state.contributions.remove(owner);
        if (state.contributions.isEmpty()) {
            STATES.remove(id, state);
        }
    }

    public static void refresh(Object actor, UUID id, boolean nativeRefresh) {
        EffectParticleProjection state = STATES.get(id);
        if (state == null || state.actor.get() != actor || !state.begin()) {
            return;
        }
        try {
            Object metadata = dataHandle.invoke(actor);
            List<?> current = (List<?>) getHandle.invoke(metadata, particlesKey);
            boolean ambient = (boolean) getHandle.invoke(metadata, ambienceKey);
            List<Object> merged = state.merge(current, ambient, OWNERS, nativeRefresh);
            setHandle.invoke(metadata, particlesKey, merged);
            setHandle.invoke(metadata, ambienceKey, state.ambient);
        } catch (Throwable error) {
            if (error instanceof Error err && !(error instanceof LinkageError)) {
                throw err;
            }
            if (!state.failed) {
                state.failed = true;
                Logger.getLogger("KaleidoscopeLib").log(
                        Level.SEVERE, "Cannot merge native status particles; effect ticks continue", error);
            }
        } finally {
            state.end();
        }
    }
}
