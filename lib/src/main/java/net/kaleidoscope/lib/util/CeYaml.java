package net.kaleidoscope.lib.util;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.IdentityHashMap;
import java.util.List;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Representer;

/**
 * Loads CraftEngine YAML while keeping string mapping keys intact (preventing YAML 1.1 `on` -> boolean coercion).
 */
public final class CeYaml {
    private CeYaml() { }

    public static YamlConfiguration load(String text) throws IOException {
        YamlConfiguration result = new YamlConfiguration();
        result.options().parseComments(true);
        try {
            LoaderOptions loader = new LoaderOptions();
            loader.setProcessComments(true);
            loader.setCodePointLimit(8_388_608);
            DumperOptions dumper = new DumperOptions();
            dumper.setProcessComments(true);
            Yaml yaml = new Yaml(new SafeConstructor(loader), new Representer(dumper), dumper, loader);
            Node root = yaml.compose(new StringReader(text));
            StringWriter output = new StringWriter();
            if (root != null) {
                quoteKeys(root, new IdentityHashMap<>());
                yaml.serialize(root, output);
            }
            // Bukkit interprets dots as path separators even while parsing a mapping key.
            // Load literal CE keys (notably $$>=1.21.2) before restoring dotted-path access.
            char separator = result.options().pathSeparator();
            result.options().pathSeparator('\0');
            result.loadFromString(output.toString());
            result.options().pathSeparator(separator);
            return result;
        } catch (YAMLException | InvalidConfigurationException | IllegalArgumentException error) {
            throw new IOException("Invalid CE configuration; original retained", error);
        }
    }

    private static void quoteKeys(Node node, IdentityHashMap<Node, Boolean> visited) throws IOException {
        if (visited.containsKey(node)) {
            if (Boolean.TRUE.equals(visited.get(node))) {
                throw new IOException("Recursive CE configuration; original retained");
            }
            return;
        }
        visited.put(node, Boolean.TRUE);
        if (node instanceof MappingNode map) {
            List<NodeTuple> entries = map.getValue();
            for (int i = 0; i < entries.size(); i++) {
                NodeTuple entry = entries.get(i);
                if (!(entry.getKeyNode() instanceof ScalarNode old)) {
                    throw new IOException("CE mapping key must be a scalar");
                }
                if (!old.getTag().equals(Tag.STR) && !old.getTag().equals(Tag.MERGE)) {
                    ScalarNode key = new ScalarNode(
                            Tag.STR, old.getValue(), null, null, DumperOptions.ScalarStyle.DOUBLE_QUOTED);
                    key.setBlockComments(old.getBlockComments());
                    key.setInLineComments(old.getInLineComments());
                    key.setEndComments(old.getEndComments());
                    entries.set(i, new NodeTuple(key, entry.getValueNode()));
                }
                quoteKeys(entry.getValueNode(), visited);
            }
        } else if (node instanceof SequenceNode list) {
            for (Node item : list.getValue()) {
                quoteKeys(item, visited);
            }
        }
        visited.put(node, Boolean.FALSE);
    }
}
