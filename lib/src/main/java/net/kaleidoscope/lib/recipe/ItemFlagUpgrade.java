package net.kaleidoscope.lib.recipe;

import java.io.StringReader;
import java.util.HashSet;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.ScalarNode;

/** Fill missing neutral switches without serializing existing YAML, including inline comments. */
final class ItemFlagUpgrade {
    private ItemFlagUpgrade() { }

    static String fill(String original, String newline) {
        // ModuleGameplayFiles has already validated names, booleans, nesting and duplicate keys.
        String bom = original.startsWith("\uFEFF") ? "\uFEFF" : "";
        String body = original.substring(bom.length());
        if (!(new Yaml().compose(new StringReader(body)) instanceof MappingNode root)) return original;
        StringBuilder out = new StringBuilder(original.length()).append(bom);
        int offset = 0, codePoints = 0;
        for (var entry : root.getValue()) {
            if (!(entry.getValueNode() instanceof MappingNode flags) || flags.getValue().isEmpty()) continue;
            var keys = new HashSet<String>();
            for (var pair : flags.getValue()) {
                if (pair.getKeyNode() instanceof ScalarNode key) keys.add(key.getValue());
            }
            if (keys.containsAll(ItemPolicy.FIELDS)) continue;
            boolean inline = flags.getFlowStyle() == DumperOptions.FlowStyle.FLOW;
            var mark = flags.getValue().getFirst().getKeyNode().getStartMark();
            // SnakeYAML offsets are Unicode code points, whereas Java indices are UTF-16.
            int point = mark.getIndex();
            if (point < codePoints) continue;
            int pos = body.offsetByCodePoints(offset, point - codePoints);
            out.append(body, offset, pos);
            String separator = inline ? ", " : newline + " ".repeat(mark.getColumn());
            for (String key : ItemPolicy.FIELDS) if (!keys.contains(key)) out.append(key).append(": true").append(separator);
            offset = pos;
            codePoints = point;
        }
        return out.append(body, offset, body.length()).toString();
    }
}
