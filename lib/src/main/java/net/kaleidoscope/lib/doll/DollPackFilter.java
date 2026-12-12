package net.kaleidoscope.lib.doll;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import net.kaleidoscope.lib.plugin.ContentInstaller;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/** Removes this addon's doll defaults before variant selection and managed-file hashing. */
public final class DollPackFilter implements ContentInstaller.EntryFilter {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
    private static final Pattern ASSET = Pattern.compile(
            "models/(?:block|custom|item)/doll_\\d+(?:_helmet)?\\.json|textures/block/doll_\\d+\\.png|sounds/block/doll_squeak\\.ogg");
    private final String assets;
    private final List<String> extraAssets;
    private final Pattern id;
    private final Pattern translation;

    public DollPackFilter(String namespace, List<String> extraAssets) {
        this.extraAssets = List.copyOf(extraAssets);
        this.assets = "resourcepack/assets/" + namespace + "/";
        String ns = Pattern.quote(namespace);
        this.id = Pattern.compile("#?" + ns + ":(?:dolls|(?:entity_)?doll_\\d+(?:_conversion)?)|show:" + ns + "/doll/doll_\\d+");
        this.translation = Pattern.compile("(?:block|item|category|tooltip)\\." + ns + "\\.(?:entity_)?dolls?(?:\\..*)?");
    }

    @Override
    public byte[] apply(String name, byte[] bytes) throws IOException {
        try {
            if (name.startsWith(this.assets)) {
                String path = name.substring(this.assets.length());
                if (ASSET.matcher(path).matches() || this.extraAssets.contains(path)) return null;
                if (path.equals("sounds.json") || (path.startsWith("lang/") && path.endsWith(".json"))) {
                    JsonObject entries = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
                    if (entries.keySet().removeIf(key -> key.equals("block.doll_squeak") || this.translation.matcher(key).matches())) {
                        return (JSON.toJson(entries) + "\n").getBytes(StandardCharsets.UTF_8);
                    }
                }
            } else if ((name.startsWith("configuration/") || name.startsWith("compat/"))
                    && (name.endsWith(".yml") || name.endsWith(".yaml"))) {
                return filterYaml(bytes);
            }
            return bytes;
        } catch (RuntimeException error) {
            throw new IOException("Cannot filter bundled doll content in " + name, error);
        }
    }

    private byte[] filterYaml(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (!text.contains("doll")) return bytes;
        // Work on YAML nodes, not Bukkit paths or YAML 1.1 Java values: CE keys include dots and `on`.
        DumperOptions options = new DumperOptions();
        options.setSplitLines(false);
        options.setIndicatorIndent(2);
        options.setIndentWithIndicator(true);
        if (text.contains("\r\n")) options.setLineBreak(DumperOptions.LineBreak.WIN);
        Yaml yaml = new Yaml(options);
        if (!(yaml.compose(new StringReader(text)) instanceof MappingNode root)) return bytes;
        boolean changed = false;
        var sections = root.getValue().iterator();
        while (sections.hasNext()) {
            NodeTuple section = sections.next();
            if (!(section.getKeyNode() instanceof ScalarNode key) || !(section.getValueNode() instanceof MappingNode entries)) continue;
            String type = key.getValue();
            boolean source = type.equals("recipes") || type.equals("loot-sources");
            if (entries.getValue().removeIf(entry -> doll(entry.getKeyNode())
                    || (source && referencesDoll(entry.getValueNode())))) {
                changed = true;
                if (entries.getValue().isEmpty()) sections.remove();
            }
            if (type.equals("categories")) {
                for (NodeTuple category : entries.getValue()) {
                    changed |= removeCategoryLinks(category.getValueNode());
                }
            }
        }
        if (!changed) return bytes;
        if (root.getValue().isEmpty()) return null;
        StringWriter out = new StringWriter();
        yaml.serialize(root, out);
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private boolean removeCategoryLinks(Node category) {
        if (category instanceof MappingNode fields) {
            for (NodeTuple field : fields.getValue()) {
                if (field.getKeyNode() instanceof ScalarNode key && key.getValue().equals("list")
                        && field.getValueNode() instanceof SequenceNode list) {
                    return list.getValue().removeIf(this::doll);
                }
            }
        }
        return false;
    }

    private boolean doll(Node node) {
        return node instanceof ScalarNode scalar && this.id.matcher(scalar.getValue()).matches();
    }

    private boolean referencesDoll(Node node) {
        return switch (node) {
            case MappingNode map -> map.getValue().stream().anyMatch(entry -> referencesDoll(entry.getValueNode()));
            case SequenceNode list -> list.getValue().stream().anyMatch(this::referencesDoll);
            default -> doll(node);
        };
    }
}
