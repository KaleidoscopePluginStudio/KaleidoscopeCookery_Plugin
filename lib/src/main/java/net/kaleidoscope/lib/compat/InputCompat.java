package net.kaleidoscope.lib.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import net.momirealms.craftengine.core.util.VersionHelper;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.plugin.Plugin;

/**
 * Multi-version (1.21.1-26.3) player input bridge abstracting Paper 1.21.3+ PlayerInputEvent
 * and Player.getCurrentInput() without linking 1.21.3+ classes in main bytecode.
 */
public final class InputCompat {
    public static final int FLAG_JUMP = 1;
    public static final int FLAG_FORWARD = 2;
    public static final int FLAG_BACKWARD = 4;
    public static final int FLAG_LEFT = 8;
    public static final int FLAG_RIGHT = 16;
    public static final int FLAG_SNEAK = 32;
    public static final int FLAG_SPRINT = 64;

    public record PlayerInputState(
            boolean forward,
            boolean backward,
            boolean left,
            boolean right,
            boolean jump,
            boolean sneak,
            boolean sprint) {
        public static final PlayerInputState EMPTY = new PlayerInputState(false, false, false, false, false, false, false);

        public int flags() {
            int mask = 0;
            if (this.jump) mask |= FLAG_JUMP;
            if (this.forward) mask |= FLAG_FORWARD;
            if (this.backward) mask |= FLAG_BACKWARD;
            if (this.left) mask |= FLAG_LEFT;
            if (this.right) mask |= FLAG_RIGHT;
            if (this.sneak) mask |= FLAG_SNEAK;
            if (this.sprint) mask |= FLAG_SPRINT;
            return mask;
        }
    }

    private static final class Handles {
        static final MethodHandle GET_CURRENT_INPUT;
        static final MethodHandle IS_FORWARD;
        static final MethodHandle IS_BACKWARD;
        static final MethodHandle IS_LEFT;
        static final MethodHandle IS_RIGHT;
        static final MethodHandle IS_JUMP;
        static final MethodHandle IS_SNEAK;
        static final MethodHandle IS_SPRINT;

        static {
            MethodHandle current = null;
            MethodHandle forward = null;
            MethodHandle backward = null;
            MethodHandle left = null;
            MethodHandle right = null;
            MethodHandle jump = null;
            MethodHandle sneak = null;
            MethodHandle sprint = null;
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Method getInput = Player.class.getMethod("getCurrentInput");
                Class<?> inputClass = getInput.getReturnType();
                MethodType boolGetter = MethodType.methodType(boolean.class, Object.class);
                current = lookup.unreflect(getInput).asType(MethodType.methodType(Object.class, Player.class));
                forward = lookup.unreflect(inputClass.getMethod("isForward")).asType(boolGetter);
                backward = lookup.unreflect(inputClass.getMethod("isBackward")).asType(boolGetter);
                left = lookup.unreflect(inputClass.getMethod("isLeft")).asType(boolGetter);
                right = lookup.unreflect(inputClass.getMethod("isRight")).asType(boolGetter);
                jump = lookup.unreflect(inputClass.getMethod("isJump")).asType(boolGetter);
                sneak = lookup.unreflect(inputClass.getMethod("isSneak")).asType(boolGetter);
                sprint = lookup.unreflect(inputClass.getMethod("isSprint")).asType(boolGetter);
            } catch (ReflectiveOperationException legacy1211) {
                current = null;
            }
            GET_CURRENT_INPUT = current;
            IS_FORWARD = forward;
            IS_BACKWARD = backward;
            IS_LEFT = left;
            IS_RIGHT = right;
            IS_JUMP = jump;
            IS_SNEAK = sneak;
            IS_SPRINT = sprint;
        }
    }

    private InputCompat() { }

    public static boolean supportsCurrentInput() {
        return Handles.GET_CURRENT_INPUT != null;
    }

    public static PlayerInputState currentInput(Player player) {
        if (player == null || Handles.GET_CURRENT_INPUT == null) {
            return PlayerInputState.EMPTY;
        }
        try {
            Object input = Handles.GET_CURRENT_INPUT.invokeExact(player);
            if (input == null) {
                return PlayerInputState.EMPTY;
            }
            return new PlayerInputState(
                    (boolean) Handles.IS_FORWARD.invokeExact(input),
                    (boolean) Handles.IS_BACKWARD.invokeExact(input),
                    (boolean) Handles.IS_LEFT.invokeExact(input),
                    (boolean) Handles.IS_RIGHT.invokeExact(input),
                    (boolean) Handles.IS_JUMP.invokeExact(input),
                    (boolean) Handles.IS_SNEAK.invokeExact(input),
                    (boolean) Handles.IS_SPRINT.invokeExact(input)
            );
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot read player input", error);
        }
    }

    /** Fast bitmask of {@link #FLAG_JUMP} | {@link #FLAG_FORWARD} (compatible with motion controllers). */
    public static int jumpForwardFlags(Player player) {
        if (player == null || Handles.GET_CURRENT_INPUT == null) {
            return 0;
        }
        try {
            Object input = Handles.GET_CURRENT_INPUT.invokeExact(player);
            if (input == null) {
                return 0;
            }
            boolean jump = (boolean) Handles.IS_JUMP.invokeExact(input);
            boolean forward = (boolean) Handles.IS_FORWARD.invokeExact(input);
            return (jump ? FLAG_JUMP : 0) | (forward ? FLAG_FORWARD : 0);
        } catch (Throwable error) {
            if (error instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException("Cannot read player input", error);
        }
    }

    @SuppressWarnings("unchecked")
    public static AutoCloseable onSneakPress(Plugin plugin, Consumer<Player> callback) {
        if (VersionHelper.isOrAbove1_21_3 && Handles.GET_CURRENT_INPUT != null) {
            try {
                Class<? extends Event> eventClass = (Class<? extends Event>) Class.forName("org.bukkit.event.player.PlayerInputEvent");
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                MethodHandle getPlayer = lookup.unreflect(eventClass.getMethod("getPlayer"))
                        .asType(MethodType.methodType(Player.class, Event.class));
                MethodHandle getInput = lookup.unreflect(eventClass.getMethod("getInput"))
                        .asType(MethodType.methodType(Object.class, Event.class));
                Listener holder = new Listener() { };
                Bukkit.getPluginManager().registerEvent(eventClass, holder, EventPriority.MONITOR, (listener, event) -> {
                    if (!eventClass.isInstance(event)) {
                        return;
                    }
                    try {
                        Player player = (Player) getPlayer.invokeExact(event);
                        Object next = getInput.invokeExact(event);
                        Object current = Handles.GET_CURRENT_INPUT.invokeExact(player);
                        boolean nextSneak = next != null && (boolean) Handles.IS_SNEAK.invokeExact(next);
                        boolean currentSneak = current != null && (boolean) Handles.IS_SNEAK.invokeExact(current);
                        if (nextSneak && !currentSneak) {
                            callback.accept(player);
                        }
                    } catch (Throwable error) {
                        if (error instanceof Error err) {
                            throw err;
                        }
                        throw new IllegalStateException("Cannot inspect PlayerInputEvent", error);
                    }
                }, plugin);
                return () -> HandlerList.unregisterAll(holder);
            } catch (ReflectiveOperationException fallbackToLegacy) {
                // Fall through to PlayerToggleSneakEvent
            }
        }
        Listener legacy = new Listener() { };
        Bukkit.getPluginManager().registerEvent(PlayerToggleSneakEvent.class, legacy, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof PlayerToggleSneakEvent sneak && sneak.isSneaking()) {
                callback.accept(sneak.getPlayer());
            }
        }, plugin);
        return () -> HandlerList.unregisterAll(legacy);
    }
}
