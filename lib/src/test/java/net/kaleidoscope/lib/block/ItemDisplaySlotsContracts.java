package net.kaleidoscope.lib.block;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Proxy;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassWriter;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.momirealms.craftengine.core.entity.player.Player;
import org.bukkit.plugin.Plugin;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Offline display contracts; opaque packets stand in for the native transport. */
public final class ItemDisplaySlotsContracts {
    public static void main(String[] args) throws Exception {
        capacity();
        sampling();
        lifecycle();
        System.out.println("ItemDisplaySlotsContracts: ALL PASSED");
    }

    private static void capacity() {
        AtomicInteger ids = new AtomicInteger();
        var single = DisplayCapacity.grow(null, 1, ids::incrementAndGet, packet -> packet);
        check(single.remove()[0] == single.removeAll(), "single removal packet reused");
        single.generations()[0] = 9;
        single.appearances()[0] = 4;
        check(DisplayCapacity.grow(single, 0, ids::incrementAndGet, packet -> packet) == single, "no shrink");
        var expanded = DisplayCapacity.grow(single, 3, ids::incrementAndGet, packet -> packet);
        check(ids.get() == 3 && expanded.uuids()[0] == single.uuids()[0]
                && expanded.remove()[0] == single.remove()[0] && expanded.generations()[0] == 9
                && expanded.appearances()[0] == 4 && ((int[]) expanded.removeAll()).length == 3, "growth");
        List<Object> packets = new ArrayList<>();
        var base = new ItemDisplaySlots.Slot(null, "spawn", "initial", null, 1, 1, 1);
        ItemDisplaySlots.appendFrame(packets, base, true);
        var moved = new ItemDisplaySlots.Slot(null, "spawn", "base", "motion", 2, 1, 1);
        ItemDisplaySlots.appendFrame(packets, moved, true);
        ItemDisplaySlots.appendFrame(packets, moved, false);
        check(packets.equals(List.of("initial", "base", "motion", "motion")), "late viewer and incremental motion");
    }

    private static void sampling() {
        for (int radius : new int[]{7, 16, 32}) {
            for (int x = -radius; x <= radius; x++) {
                double expected = (radius - Math.abs(x)) * (double) (radius - 1) * (radius - 2) / Math.pow(radius, 6);
                check(DisplayTickSampling.chance(x, -1, 2, radius) == expected, "triangular distribution");
            }
        }
        check(DisplayTickSampling.chance(Integer.MIN_VALUE, 0, 0, 32) == 0, "extreme distance");
        Random never = new Random() {
            @Override public double nextDouble() { throw new AssertionError("unnecessary RNG draw"); }
        };
        check(DisplayTickSampling.sample(0, 0, 0, 0, never) == 0, "zero acceptance");
        check(DisplayTickSampling.sample(32, 0, 0, never) == 0, "outside range");
    }

    private static void lifecycle() throws Exception {
        Plugin owner = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
                (self, method, args) -> switch (method.getName()) {
                    case "isEnabled" -> true;
                    case "hashCode" -> System.identityHashCode(self);
                    case "equals" -> self == args[0];
                    default -> throw new AssertionError(method);
                });
        var slots = new ItemDisplaySlots(owner, null, 1, 3, 1, 1, 1,
                size -> DisplayCapacity.grow(null, size, () -> 1, packet -> packet));
        var frame = ItemDisplaySlots.class.getDeclaredField("frame");
        frame.setAccessible(true);
        Object empty = frame.get(slots);
        slots.publish(List.of());
        check(empty == frame.get(slots), "unchanged publish must not replace the frame");
        var draw = new ItemDisplaySlots.Draw(new ItemDisplaySlots.Appearance(
                null, new Vector3f(1), new Quaternionf(), (byte) 0, -1), new Vector3f());
        var populated = new ItemDisplaySlots.Slot[]{new ItemDisplaySlots.Slot(draw, "spawn", "full", null, 1, 1, 1)};
        frame.set(slots, populated);
        slots.publish(List.of(new ItemDisplaySlots.Draw(draw.appearance(), new Vector3f())));
        check(frame.get(slots) == populated, "structurally equal nonempty frame");
        slots.publish(List.of());
        check(frame.get(slots) != populated, "removed slot must publish");
        UUID id = UUID.randomUUID();
        List<String> order = new ArrayList<>();
        Player fresh = viewer(id, () -> order.add("fresh"));
        Player old = viewer(id, () -> {
            check(!Thread.holdsLock(slots), "transport inside renderer lock");
            order.add("start");
            slots.show(fresh);
            slots.hide(fresh);
            order.add("end");
        });
        slots.show(old);
        slots.setCulled(old, true);
        slots.show(fresh);
        slots.setCulled(old, true);
        slots.hide(old);
        var viewers = ItemDisplaySlots.class.getDeclaredField("viewers");
        viewers.setAccessible(true);
        var current = (ItemDisplaySlots.Viewer) ((java.util.Map<?, ?>) viewers.get(slots)).get(id);
        check(current.player() == fresh && !current.culled(), "stale cull or hide crossed sessions");
        slots.show(old);
        slots.hide(old);
        check(order.equals(List.of("start", "end", "fresh")), "reentrant transport reordered packets");
        slots.show(fresh);
        ItemDisplaySlots.close(owner);
        slots.show(fresh);
        check(!slots.hasViewers() && order.size() == 4, "owner shutdown");
        for (String index : List.of("BY_OWNER", "BY_PLAYER")) {
            var field = ItemDisplaySlots.class.getDeclaredField(index);
            field.setAccessible(true);
            check(((java.util.Map<?, ?>) field.get(null)).isEmpty(), "leaked " + index);
        }
    }

    // Proxy would resolve every method of CE Player, including unrelated server-only types.
    // Implement just the two exercised methods. Any additional call fails with AbstractMethodError.
    public static class Transport {
        UUID id;
        Runnable send;
        public UUID uuid() { return id; }
        public void sendPacket(Object packet, boolean immediate) { send.run(); }
    }

    private static Player viewer(UUID id, Runnable send) throws ReflectiveOperationException {
        var writer = new ClassWriter(0);
        String base = Type.getInternalName(Transport.class);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, base + "Stub", null, base,
                new String[]{Type.getInternalName(Player.class)});
        var init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, base, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        writer.visitEnd();
        Class<?> type = MethodHandles.lookup().defineHiddenClass(writer.toByteArray(), true).lookupClass();
        Transport transport = (Transport) type.getDeclaredConstructor().newInstance();
        transport.id = id;
        transport.send = send;
        return (Player) transport;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
