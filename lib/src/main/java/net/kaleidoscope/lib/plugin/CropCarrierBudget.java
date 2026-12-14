package net.kaleidoscope.lib.plugin;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import net.kaleidoscope.lib.compat.DatapackVersioner;
import org.bukkit.configuration.ConfigurationSection;

/** One startup ledger for all packs. CE keeps unused cached assignments occupied across restarts. */
final class CropCarrierBudget {
    private static final String LEAVES = "non_tintable_leaves";
    private static final Set<String> LEAF_TYPES = Set.of("azalea_leaves", "flowering_azalea_leaves", "cherry_leaves", "pale_oak_leaves");
    private static final Pattern CANDIDATE = Pattern.compile("^ +(?:minecraft:)?([a-z_]+)\\[([^]]+)]\\s*:");
    private final Map<String, Integer> free = new HashMap<>();
    private final Map<String, Set<String>> occupied = new HashMap<>();

    CropCarrierBudget(Path ce, ConfigurationSection config, int version, boolean balanced) throws IOException {
        // Count the CE 26.11 stock mappings. A locally reduced pool must never be treated as stock.
        Path mappings = ce.resolve("resources/internal/configuration/mappings.yml");
        if (Files.isRegularFile(mappings)) {
            try (var lines = Files.lines(mappings)) {
                boolean enabled = true;
                for (var it = lines.iterator(); it.hasNext();) {
                    String line = it.next();
                    if (line.isBlank() || line.stripLeading().startsWith("#")) continue;
                    if (line.startsWith("  $$>=")) {
                        enabled = version >= DatapackVersioner.parseMcVersion(line.substring(6).split("[#:]")[0]);
                        continue;
                    }
                    if (line.startsWith("  ") && !line.startsWith("    ")) enabled = true;
                    if (!enabled) continue;
                    var match = CANDIDATE.matcher(line);
                    if (!match.find()) continue;
                    String pool = pool(match.group(1), match.group(2));
                    if (pool != null) free.merge(pool, 1, Integer::sum);
                }
            }
        } else {
            // On first boot CE may not have unpacked the internal pack yet.
            free.putAll(Map.of("tripwire", 126, "sapling", version >= 12104 ? 8 : 7, "sugar_cane", 15,
                    "kelp", 25, "twisting_vines", 25, "weeping_vines", 25, LEAVES, version >= 12104 ? 52 : 39));
        }
        for (var entry : free.entrySet()) {
            String group = entry.getKey();
            int margin = balanced ? (group.equals("tripwire") ? 4 : 1) : 0;
            entry.setValue(entry.getValue() - margin - Math.clamp(config.getInt("rendering.reserve." + group), 0, entry.getValue()));
        }
        Path file = ce.resolve("cache/visual_block_states.json");
        if (Files.exists(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                for (var entry : JsonParser.parseReader(reader).getAsJsonObject().entrySet()) {
                    String state = entry.getValue().getAsString();
                    int bracket = state.indexOf('[');
                    if (bracket < 0) continue;
                    String group = pool(state.substring(0, bracket).replaceFirst("^minecraft:", ""), state);
                    if (group != null) reserve(group, entry.getKey());
                }
            }
        }
    }

    private static String pool(String block, String raw) {
        if (LEAF_TYPES.contains(block) && raw.contains("waterlogged=false")) return LEAVES;
        if (block.endsWith("_sapling")) return "sapling";
        return switch (block) {
            case "tripwire", "kelp", "sugar_cane", "twisting_vines", "weeping_vines" -> block;
            default -> null;
        };
    }

    void reserve(String group, String key) {
        if (occupied.computeIfAbsent(group, ignored -> new HashSet<>()).add(key)) free.merge(group, -1, Integer::sum);
    }

    record Shortage(int needed, int available) { }

    /** A batch must fit in every pool. A rejected batch does not consume any slots. */
    Map<String, Shortage> claim(Map<String, Set<String>> requested) {
        var shortages = new TreeMap<String, Shortage>();
        for (var entry : requested.entrySet()) {
            String group = entry.getKey();
            var existing = occupied.getOrDefault(group, Set.of());
            int needed = 0;
            for (String key : entry.getValue()) if (!existing.contains(key)) needed++;
            int available = Math.max(0, free.getOrDefault(group, 0));
            if (needed > available) shortages.put(group, new Shortage(needed, available));
        }
        if (!shortages.isEmpty()) return shortages;
        requested.forEach((group, keys) -> keys.forEach(key -> reserve(group, key)));
        return Map.of();
    }
}
