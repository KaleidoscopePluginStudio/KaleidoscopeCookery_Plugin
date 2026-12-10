package net.kaleidoscope.cookery.block.entity;

import net.momirealms.craftengine.core.item.Item;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/** No server required; stand-in stacks run the exact production buffer. */
public final class MillstoneOutputContract {
    private record Stack(String key, String data, int count, int limit) implements InvocationHandler {
        Item item() {
            return (Item) Proxy.newProxyInstance(Item.class.getClassLoader(), new Class<?>[]{Item.class}, this);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "count" -> count;
                case "maxStackSize" -> limit;
                case "isEmpty" -> count == 0;
                case "copyWithCount" -> new Stack(key, data, (int) args[0], limit).item();
                case "isSimilar" -> {
                    Stack other = (Stack) Proxy.getInvocationHandler(args[0]);
                    yield key.equals(other.key) && data.equals(other.data);
                }
                default -> throw new AssertionError("Unexpected Item method: " + method);
            };
        }
    }

    public static void main(String[] args) {
        int phases = 0;
        for (long time = 0; time < 100; time++) {
            if (MillstoneOutputBuffer.isReleasePhase(time)) {
                require(time == 9 + phases * 20, "wrong world-time phase");
                phases++;
            }
        }
        require(phases == 5, "one phase per 20 ticks");
        require(MillstoneOutputBuffer.isReleasePhase(3_000_000_009L), "use long game time");

        MillstoneOutputBuffer output = new MillstoneOutputBuffer();
        require(output.isEmpty(), "fresh buffer");
        output.insert(new Stack("powder", "default", 5, 8).item());
        output.insert(new Stack("powder", "custom", 1, 8).item());
        output.insert(new Stack("powder", "default", 6, 8).item());
        require(output.slot(0).count() == 8 && output.slot(1).count() == 1 && output.slot(2).count() == 3,
                "merge by components before using an empty slot");
        output.insert(new Stack("salt", "", 3, 1).item());
        require(output.slot(3).count() == 1, "fourth slot uses item stack limit");
        output.insert(new Stack("overflow", "", 1, 64).item());
        output.insert(new Stack("powder", "default", 9, 8).item());

        Item[] saved = output.snapshot();
        require(saved.length == 4 && saved[2].count() == 8 && saved[3].count() == 1,
                "full buffer still merges; excess never creates a fifth stack");
        output.clear();
        require(output.isEmpty(), "snapshot is detached from cleared storage");
        output.restore(saved);
        List<Item> dropped = new ArrayList<>();
        try {
            output.drain(item -> {
                if (item == saved[1]) throw new IllegalStateException("destination unavailable");
                dropped.add(item);
            });
            throw new AssertionError("expected interrupted drain");
        } catch (IllegalStateException expected) {
            require(dropped.size() == 1 && output.slot(0) == null && output.slot(1) == saved[1],
                    "only committed drops are cleared on failure");
        }
        output.drain(dropped::add);
        output.drain(item -> { throw new AssertionError("repeated drop"); });
        require(output.isEmpty() && dropped.size() == 4 && dropped.getFirst() == saved[0]
                        && dropped.getLast() == saved[3], "release each of four slots once in slot order");
        System.out.println("PASS millstone output: cadence, component merge, stack/slot limits, snapshot, release and retry");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
