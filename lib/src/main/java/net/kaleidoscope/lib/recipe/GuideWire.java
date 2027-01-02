package net.kaleidoscope.lib.recipe;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.DeflaterOutputStream;
import net.kaleidoscope.lib.hud.BlockHudSnapshot;

/** Player-independent, immutable viewer sections. Encode only snapshots, never Bukkit objects, off-thread. */
final class GuideWire {
    static final int FRAME = 24_000;
    static final int MAX_RAW = 8 << 20;
    static final int MAX_COMPRESSED = 4 << 20;
    static final int MAX_SECTIONS = 512;
    static final int INPUT = 0, TOOL = 1, LIQUID = 2, CONTAINER = 3, OUTPUT = 4, BYPRODUCT = 5;
    static final byte[] BEGIN = {0}, COMMIT = {2};

    record Icon(String id, BlockHudSnapshot.ItemEntry view, byte[] stack) { }
    record Slot(int role, int position, List<String> choices, int count, float chance, String label) { }
    record Recipe(String id, boolean ordered, List<Slot> slots, List<String> notes) { }
    record Group(String id, String name, String icon, List<Recipe> recipes) { }
    record Section(String key, String namespace, String title, List<Icon> icons, List<Group> groups) { }
    record Encoded(String namespace, List<byte[]> frames) {
        boolean same(Encoded other) {
            if (this == other) return true;
            if (other == null || frames.size() != other.frames.size()) return false;
            for (int i = 0; i < frames.size(); i++) {
                if (!java.util.Arrays.equals(frames.get(i), other.frames.get(i))) return false;
            }
            return true;
        }
    }
    private GuideWire() { }

    static Recipe stationRecipe(RecipeEntry entry) {
        var slots = new ArrayList<Slot>();
        int position = 0;
        for (var s : entry.inputs()) slots.add(new Slot(s.notConsumed() ? TOOL : INPUT, position++, s.choices(),
                s.count(), 1, s.displayName()));
        for (var s : entry.liquids()) slots.add(new Slot(LIQUID, position++, List.of(s.iconId()), s.amountMb(), 1, s.label()));
        if (!entry.carriers().isEmpty()) slots.add(new Slot(CONTAINER, position, entry.carriers(), 1, 1, ""));
        var result = entry.result();
        slots.add(new Slot(OUTPUT, 0, result.choices(), result.count(), 1, result.displayName()));
        int output = 1;
        for (var s : entry.byproducts()) slots.add(new Slot(BYPRODUCT, output++, List.of(s.itemId()), s.count(), (float) s.chance(), ""));
        var notes = new ArrayList<>(entry.notes());
        notes.addAll(result.extraLore());
        return new Recipe(entry.id(), entry.ordered(), List.copyOf(slots), notes.stream()
                .map(note -> RecipeText.render("zh_cn", note)).toList());
    }

    static Map<String, Encoded> encodeAll(List<Section> sections, Map<String, Encoded> previous) throws IOException {
        Map<String, Encoded> result = new TreeMap<>();
        if (sections.size() > MAX_SECTIONS) throw new IOException("Too many catalog sections");
        long size = 0;
        for (Section section : sections) {
            Encoded encoded = encode(section);
            for (byte[] frame : encoded.frames) size += frame.length;
            if (size > 24L << 20) throw new IOException("Catalog exceeds transfer budget");
            Encoded old = previous.get(section.key);
            result.put(section.key, encoded.same(old) ? old : encoded);
        }
        return java.util.Collections.unmodifiableMap(result);
    }

    private static Encoded encode(Section section) throws IOException {
        var compressed = new ByteArrayOutputStream();
        int raw;
        try (var out = new DataOutputStream(new DeflaterOutputStream(compressed))) {
            out.writeByte(1);
            out.writeUTF(section.namespace);
            out.writeUTF(section.title);
            count(out, section.icons.size(), 20_000);
            for (Icon icon : section.icons) {
                out.writeUTF(icon.id);
                var v = icon.view;
                out.writeUTF(v.baseItemId()); out.writeUTF(v.itemModelId());
                out.writeInt(v.customModelData()); out.writeInt(v.tintColor()); out.writeBoolean(v.glint());
                out.writeUTF(v.label());
                count(out, icon.stack.length, 65535);
                out.write(icon.stack);
                if (out.size() > MAX_RAW) throw new IOException("Item catalog too large: " + section.key);
            }
            count(out, section.groups.size(), 256);
            for (Group group : section.groups) {
                out.writeUTF(group.id); out.writeUTF(group.name); out.writeUTF(group.icon);
                count(out, group.recipes.size(), 20_000);
                for (Recipe recipe : group.recipes) {
                    out.writeUTF(recipe.id); out.writeBoolean(recipe.ordered);
                    count(out, recipe.slots.size(), 64);
                    for (Slot slot : recipe.slots) {
                        out.writeByte(slot.role); out.writeByte(slot.position);
                        out.writeInt(slot.count); out.writeFloat(slot.chance);
                        out.writeUTF(slot.label == null ? "" : slot.label);
                        count(out, slot.choices.size(), 4096);
                        for (String choice : slot.choices) out.writeUTF(choice);
                    }
                    count(out, recipe.notes.size(), 128);
                    for (String note : recipe.notes) out.writeUTF(note);
                    if (out.size() > MAX_RAW) throw new IOException("Recipe catalog too large: " + section.key);
                }
            }
            raw = out.size();
        }
        if (raw > MAX_RAW || compressed.size() > MAX_COMPRESSED) throw new IOException("Oversized catalog: " + section.key);
        byte[] payload = compressed.toByteArray();
        List<byte[]> frames = new ArrayList<>();
        for (int offset = 0; offset < payload.length;) {
            var frame = new ByteArrayOutputStream(FRAME);
            var out = new DataOutputStream(frame);
            out.writeByte(1); out.writeUTF(section.key); out.writeInt(raw); out.writeInt(payload.length); out.writeInt(offset);
            int len = Math.min(payload.length - offset, FRAME - out.size());
            if (len < 1) throw new IOException("Invalid section key");
            out.write(payload, offset, len);
            frames.add(frame.toByteArray());
            offset += len;
        }
        return new Encoded(section.namespace, List.copyOf(frames));
    }

    static byte[] remove(String key) {
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buffer)) {
            out.writeByte(3); out.writeUTF(key);
        } catch (IOException e) {
            throw new IllegalArgumentException(e);
        }
        return buffer.toByteArray();
    }

    private static void count(DataOutputStream out, int size, int max) throws IOException {
        if (size > max) throw new IOException("Collection too large: " + size);
        out.writeShort(size);
    }
}
