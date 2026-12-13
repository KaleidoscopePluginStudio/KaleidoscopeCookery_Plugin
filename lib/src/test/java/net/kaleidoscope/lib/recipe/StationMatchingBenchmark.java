package net.kaleidoscope.lib.recipe;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;

/** Fixed-seed comparative smoke benchmark. CI gates equivalence and work, not wall-clock time. */
public final class StationMatchingBenchmark {
    private static final int OPS = 16_384;
    private static volatile int sink;

    public static void main(String[] args) {
        var recipes = new ArrayList<StationRecipe>();
        var queries = new ArrayList<List<String>>();
        var rng = new Random(2611);
        for (int i = 0; i < 128; i++) {
            recipes.add(new StationRecipe("r" + i, "test", List.of(Set.of("base", "alt"),
                    Set.of("id" + i, "id" + (i + 1)), Set.of("base")), "result", 1, 20, "", ""));
        }
        for (int i = 0; i < 1024; i++) {
            String key = "id" + rng.nextInt(160);
            queries.add(switch (i % 4) {
                case 0 -> List.of("base", key, "alt");
                case 1 -> List.of("alt", key, "alt");
                case 2 -> List.of(key, "base", "base");
                default -> List.of("base", "alt", key);
            });
        }
        var index = new StationCandidates(recipes);
        Function<List<String>, StationRecipe> linear = query -> {
            for (int i = 0; i < recipes.size(); i++) if (recipes.get(i).matches(query)) return recipes.get(i);
            return null;
        };
        for (var query : queries) {
            if (index.match(query) != linear.apply(query) || index.candidates(query).size() > 2)
                throw new AssertionError("order, duplicate ingredients or candidate count: " + query);
        }
        if (new StationCandidates(recipes.subList(0, 3)).match(List.of("base", "id1", "base")) != recipes.getFirst())
            throw new AssertionError("small station priority");
        measure("linear", queries, linear);
        measure("indexed", queries, index::match);
    }

    private static void measure(String name, List<List<String>> queries, Function<List<String>, StationRecipe> lookup) {
        var bean = ManagementFactory.getThreadMXBean();
        ThreadMXBean mem = bean instanceof ThreadMXBean m && m.isThreadAllocatedMemoryEnabled() ? m : null;
        long[] times = new long[5], bytes = new long[5];
        for (int round = -3; round < times.length; round++) {
            long before = mem == null ? 0 : mem.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            int hits = 0;
            for (int i = 0; i < OPS; i++) if (lookup.apply(queries.get(i % queries.size())) != null) hits++;
            long elapsed = System.nanoTime() - start;
            sink = hits;
            if (round >= 0) {
                times[round] = elapsed;
                bytes[round] = mem == null ? -OPS : mem.getCurrentThreadAllocatedBytes() - before;
            }
        }
        Arrays.sort(times);
        Arrays.sort(bytes);
        System.out.printf("StationMatching %s: %.1f ns/op, %.2f bytes/op (-1=unsupported), %d hits/%d%n",
                name, (double) times[2] / OPS, (double) bytes[2] / OPS, sink, OPS);
    }
}
