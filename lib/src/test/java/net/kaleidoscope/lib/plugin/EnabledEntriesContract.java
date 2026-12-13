package net.kaleidoscope.lib.plugin;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.momirealms.craftengine.core.pack.CachedConfigSection;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;

public final class EnabledEntriesContract {
    public static void main(String[] args) {
        Map<String, Object> rows = new LinkedHashMap<>();
        rows.put("first", Map.of("enable", true));
        rows.put("disabled", Map.of("enable", false));
        rows.put("from_template", Map.of("enable", "${enabled}"));
        rows.put("last", Map.of("result", "example:item"));
        var input = new CachedConfigSection(null, Path.of("recipes.yml"), ConfigSection.of("recipes", rows), Map.of());
        var filtered = RetainingSectionParser.enabledEntries(input);
        check(rows.size() == 4 && rows.containsKey("disabled"), "CE source mutated");
        check(List.copyOf(filtered.config().keySet()).equals(List.of("first", "from_template", "last")), "order");
        check(filtered.path().equals(input.path()) && filtered.arguments() == input.arguments()
                && filtered.config().path().equals("recipes"), "CE provenance lost");
        check(RetainingSectionParser.enabledEntries(filtered) == filtered, "unnecessary copy");
        var off = new CachedConfigSection(null, input.path(), ConfigSection.ofRoot(Map.of("only", Map.of("enable", false))), null);
        check(RetainingSectionParser.enabledEntries(off).config().size() == 0, "disabled-only file");
        System.out.println("EnabledEntriesContract: ALL PASSED");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
