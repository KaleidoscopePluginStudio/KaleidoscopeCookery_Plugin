package net.kaleidoscope.lib.hud;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.kaleidoscope.lib.compat.DataComponentCompat;
import net.kaleidoscope.lib.effect.EffectHud;
import net.kaleidoscope.lib.item.ClientItemModels;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.lang.LanguageBundle;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.locale.ClientLangData;
import net.momirealms.craftengine.core.plugin.locale.TranslationManager;
import net.momirealms.craftengine.core.util.AdventureHelper;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.libraries.adventure.text.Component;
import net.momirealms.craftengine.libraries.adventure.text.TextComponent;
import net.momirealms.craftengine.libraries.adventure.text.TranslatableComponent;
import org.bukkit.Color;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;

/**
 * Structured, immutable look-at block HUD snapshot serialized on {@code ict_kaleidoscope:block_hud/v1}.
 */
public record BlockHudSnapshot(
        String title,
        int accentColor,
        String subtitle,
        List<ItemEntry> items,
        List<BarEntry> bars,
        List<LineEntry> lines,
        String bottomCounter
) {
    public static final int VERSION = 1;
    public static final int DEFAULT_ACCENT = 0xFFD4A75A;
    public static final int DEFAULT_LINE_COLOR = 0xFFE0E0E0;
    public static final int MAX_PAYLOAD_BYTES = 131_072;
    public static final int MAX_ITEMS = 64;
    public static final int MAX_BARS = 16;
    public static final int MAX_LINES = 32;

    private static final int FLAG_GLINT = 0x01;
    private static final int FLAG_COMPACT_GRID = 0x02;

    public BlockHudSnapshot {
        title = title == null ? "" : title;
        subtitle = subtitle == null ? "" : subtitle;
        items = items == null ? List.of() : List.copyOf(items);
        bars = bars == null ? List.of() : List.copyOf(bars);
        lines = lines == null ? List.of() : List.copyOf(lines);
        bottomCounter = bottomCounter == null ? "" : bottomCounter;
    }

    public record ItemEntry(
            String baseItemId,
            String itemModelId,
            int customModelData,
            int tintColor,
            boolean glint,
            int count,
            String label,
            boolean compactGrid
    ) {
        public ItemEntry {
            baseItemId = baseItemId == null ? "" : baseItemId;
            itemModelId = itemModelId == null ? "" : itemModelId;
            label = label == null ? "" : label;
        }

        public static ItemEntry sprite(String spriteId, int tintColor, int count, boolean compactGrid) {
            return new ItemEntry("", spriteId == null ? "" : spriteId, 0, tintColor, false, count, "", compactGrid);
        }

        public static ItemEntry fromItemStack(Player viewer, ItemStack stack) {
            return fromItemStack(viewer, stack, stack == null ? 0 : stack.getAmount(), null, false);
        }

        public static ItemEntry fromItemStack(Player viewer, ItemStack stack, int overrideCount,
                                              String overrideLabel, boolean compactGrid) {
            if (stack == null || stack.isEmpty()) {
                return null;
            }
            String baseItemId = stack.getType().getKey().asString();
            String itemModelId = "";
            Item wrapped = null;
            try {
                wrapped = DataComponentCompat.wrap(stack);
                if (wrapped != null) {
                    Optional<String> model = wrapped.hasNonDefaultComponent(DataComponentKeys.ITEM_MODEL)
                            ? wrapped.itemModel()
                            : Optional.empty();
                    if (model.isEmpty()) {
                        model = ClientItemModels.resolve(wrapped);
                    }
                    if (model.isPresent()) {
                        itemModelId = model.get();
                    }
                }
            } catch (RuntimeException | LinkageError ignored) {
            }

            int customModelData = 0;
            boolean hasCustomModelData = false;
            boolean glint = false;
            int tintColor = -1;
            ItemMeta meta = stack.hasItemMeta() ? stack.getItemMeta() : null;
            if (meta != null) {
                if (meta.hasCustomModelData()) {
                    customModelData = meta.getCustomModelData();
                    hasCustomModelData = true;
                }
                glint = meta.hasEnchants()
                        || (meta.hasEnchantmentGlintOverride() && meta.getEnchantmentGlintOverride());
                if (meta instanceof LeatherArmorMeta leather) {
                    Color color = leather.getColor();
                    tintColor = 0xFF000000 | (color.asRGB() & 0xFFFFFF);
                } else if (meta instanceof PotionMeta potion && potion.hasColor()) {
                    Color color = potion.getColor();
                    if (color != null) {
                        tintColor = 0xFF000000 | (color.asRGB() & 0xFFFFFF);
                    }
                }
            }
            if (!hasCustomModelData && wrapped != null) {
                try {
                    Optional<Integer> resolved = ClientItemModels.resolveCustomModelData(wrapped);
                    if (resolved.isPresent()) {
                        customModelData = resolved.get();
                    }
                } catch (RuntimeException | LinkageError ignored) {
                }
            }
            if (tintColor == -1) {
                tintColor = extractComponentTint(stack);
            }

            String label;
            if (overrideLabel != null) {
                label = overrideLabel;
            } else if (compactGrid) {
                label = "";
            } else {
                label = resolveItemLabel(viewer, stack, wrapped);
            }

            return new ItemEntry(
                    baseItemId,
                    itemModelId,
                    customModelData,
                    tintColor,
                    glint,
                    overrideCount,
                    label,
                    compactGrid
            );
        }
    }

    public record BarEntry(
            String label,
            float progress,
            int fillColor,
            String valueText
    ) {
        public BarEntry {
            label = label == null ? "" : label;
            progress = Float.isFinite(progress) ? Math.max(0.0f, Math.min(1.0f, progress)) : 0.0f;
            valueText = valueText == null ? "" : valueText;
        }
    }

    public record LineEntry(
            String text,
            int color
    ) {
        public LineEntry {
            text = text == null ? "" : text;
        }
    }

    public static String tr(String key) {
        return key == null || key.isEmpty() ? "" : "@tr:" + key;
    }

    public static String tr(String key, String fallback) {
        if (key == null || key.isEmpty()) {
            return fallback == null ? "" : fallback;
        }
        if (fallback == null || fallback.isEmpty()) {
            return "@tr:" + key;
        }
        return "@tr:" + key + "|" + fallback;
    }

    public static Builder builder(String title) {
        return new Builder(title);
    }

    // Reject oversized cards while writing, not after growing and copying a multi-megabyte buffer.
    private static final class PayloadBuffer extends ByteArrayOutputStream {
        PayloadBuffer(int capacity) {
            super(capacity);
        }

        private void checkSize(int extra) {
            if (extra > MAX_PAYLOAD_BYTES - count) throw new IllegalArgumentException("Oversized block HUD payload");
        }

        @Override public void write(int value) {
            checkSize(1);
            super.write(value);
        }

        @Override public void write(byte[] bytes, int offset, int length) {
            checkSize(length);
            super.write(bytes, offset, length);
        }
    }

    public byte[] encode() {
        int itemCount = Math.min(this.items.size(), MAX_ITEMS);
        int barCount = Math.min(this.bars.size(), MAX_BARS);
        int lineCount = Math.min(this.lines.size(), MAX_LINES);
        ByteArrayOutputStream out = new PayloadBuffer(64 + itemCount * 48 + barCount * 32 + lineCount * 24);
        WireCodec.writeU8(out, VERSION);
        WireCodec.writeUtf8(out, this.title);
        WireCodec.writeI32(out, this.accentColor);
        WireCodec.writeUtf8(out, this.subtitle);
        WireCodec.writeUtf8(out, this.bottomCounter);

        WireCodec.writeU16(out, itemCount);
        for (int i = 0; i < itemCount; i++) {
            ItemEntry item = this.items.get(i);
            WireCodec.writeUtf8(out, item.baseItemId());
            WireCodec.writeUtf8(out, item.itemModelId());
            WireCodec.writeI32(out, item.customModelData());
            WireCodec.writeI32(out, item.tintColor());
            int flags = (item.glint() ? FLAG_GLINT : 0) | (item.compactGrid() ? FLAG_COMPACT_GRID : 0);
            WireCodec.writeU8(out, flags);
            WireCodec.writeI32(out, item.count());
            WireCodec.writeUtf8(out, item.label());
        }

        WireCodec.writeU16(out, barCount);
        for (int i = 0; i < barCount; i++) {
            BarEntry bar = this.bars.get(i);
            WireCodec.writeUtf8(out, bar.label());
            WireCodec.writeF32(out, bar.progress());
            WireCodec.writeI32(out, bar.fillColor());
            WireCodec.writeUtf8(out, bar.valueText());
        }

        WireCodec.writeU16(out, lineCount);
        for (int i = 0; i < lineCount; i++) {
            LineEntry line = this.lines.get(i);
            WireCodec.writeUtf8(out, line.text());
            WireCodec.writeI32(out, line.color());
        }
        return out.toByteArray();
    }

    public static BlockHudSnapshot decode(byte[] payload) {
        if (payload == null || payload.length == 0) {
            return null;
        }
        if (payload.length > MAX_PAYLOAD_BYTES) throw new IllegalArgumentException("Oversized block HUD payload");
        ByteBuffer buf = ByteBuffer.wrap(payload);
        int version = WireCodec.readU8(buf);
        if (version != VERSION) {
            throw new IllegalArgumentException("Unsupported block_hud version: " + version);
        }
        String title = WireCodec.readUtf8(buf);
        int accentColor = WireCodec.readI32(buf);
        String subtitle = WireCodec.readUtf8(buf);
        String bottomCounter = WireCodec.readUtf8(buf);

        int itemCount = WireCodec.readU16(buf);
        if (itemCount > MAX_ITEMS) {
            throw new IllegalArgumentException("Too many block_hud items: " + itemCount);
        }
        List<ItemEntry> items = new ArrayList<>(itemCount);
        for (int i = 0; i < itemCount; i++) {
            String baseItemId = WireCodec.readUtf8(buf);
            String itemModelId = WireCodec.readUtf8(buf);
            int customModelData = WireCodec.readI32(buf);
            int tintColor = WireCodec.readI32(buf);
            int flags = WireCodec.readU8(buf);
            int count = WireCodec.readI32(buf);
            String label = WireCodec.readUtf8(buf);
            items.add(new ItemEntry(
                    baseItemId,
                    itemModelId,
                    customModelData,
                    tintColor,
                    (flags & FLAG_GLINT) != 0,
                    count,
                    label,
                    (flags & FLAG_COMPACT_GRID) != 0
            ));
        }

        int barCount = WireCodec.readU16(buf);
        if (barCount > MAX_BARS) {
            throw new IllegalArgumentException("Too many block_hud bars: " + barCount);
        }
        List<BarEntry> bars = new ArrayList<>(barCount);
        for (int i = 0; i < barCount; i++) {
            String label = WireCodec.readUtf8(buf);
            float progress = WireCodec.readF32(buf);
            int fillColor = WireCodec.readI32(buf);
            String valueText = WireCodec.readUtf8(buf);
            bars.add(new BarEntry(label, progress, fillColor, valueText));
        }

        int lineCount = WireCodec.readU16(buf);
        if (lineCount > MAX_LINES) {
            throw new IllegalArgumentException("Too many block_hud lines: " + lineCount);
        }
        List<LineEntry> lines = new ArrayList<>(lineCount);
        for (int i = 0; i < lineCount; i++) {
            String text = WireCodec.readUtf8(buf);
            int color = WireCodec.readI32(buf);
            lines.add(new LineEntry(text, color));
        }

        if (buf.hasRemaining()) throw new IllegalArgumentException("Trailing block HUD bytes");
        return new BlockHudSnapshot(title, accentColor, subtitle, items, bars, lines, bottomCounter);
    }

    private static int extractComponentTint(ItemStack stack) {
        try {
            Object dyed = DataComponentCompat.getJavaComponent(stack, DataComponentKeys.DYED_COLOR);
            int rgb = parseRgb(dyed);
            if (rgb >= 0) {
                return 0xFF000000 | (rgb & 0xFFFFFF);
            }
            Object potion = DataComponentCompat.getJavaComponent(stack, DataComponentKeys.POTION_CONTENTS);
            if (potion instanceof Map<?, ?> map) {
                rgb = parseRgb(map.get("custom_color"));
                if (rgb >= 0) {
                    return 0xFF000000 | (rgb & 0xFFFFFF);
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return -1;
    }

    private static int parseRgb(Object raw) {
        if (raw instanceof Number number) {
            return number.intValue() & 0xFFFFFF;
        }
        if (raw instanceof Map<?, ?> map && map.get("rgb") instanceof Number number) {
            return number.intValue() & 0xFFFFFF;
        }
        return -1;
    }

    private static String resolveItemLabel(Player viewer, ItemStack stack, Item wrapped) {
        try {
            // Custom CE items often use paper as their physical carrier. If the carrier's
            // hover name wins, the block HUD says "Paper/Minecraft" even though the model
            // and custom id belong to a Kaleidoscope item. Prefer that logical id first.
            var logical = Items.key(stack);
            if (logical != null && !"minecraft".equals(logical.namespace())
                    && (wrapped == null || logical.equals(wrapped.id()))) {
                String custom = tr("item." + logical.namespace() + "." + logical.value());
                if (!custom.equals("@tr:item." + logical.namespace() + "." + logical.value())) return custom;
                custom = tr("block." + logical.namespace() + "." + logical.value());
                if (!custom.equals("@tr:block." + logical.namespace() + "." + logical.value())) return custom;
            }
            Component hover = null;
            if (wrapped != null) {
                hover = wrapped.hoverNameComponent().orElse(null);
                if (hover == null && wrapped.getDefinitionOrNull() != null) {
                    Item built = GuiIcons.createOrEmpty(
                            wrapped.id(),
                            viewer == null ? null : BukkitAdaptor.adapt(viewer));
                    if (!ItemUtils.isEmpty(built)) {
                        hover = built.hoverNameComponent().orElse(null);
                    }
                }
            }
            if (hover != null) {
                String encoded = encodeComponentText(hover, viewer);
                if (!encoded.isEmpty()) {
                    return encoded;
                }
            }
            String descId = ItemStackUtils.getDescriptionId(stack);
            if (descId != null && !descId.isEmpty()) {
                return tr(descId);
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return EffectHud.humanize(stack.getType().getKey().getKey());
    }

    private static String encodeComponentText(Component component, Player viewer) {
        if (component instanceof TranslatableComponent tc
                && tc.arguments().isEmpty()
                && tc.children().isEmpty()) {
            return tr(tc.key(), tc.fallback());
        }
        String code = LanguageBundle.localeFor(viewer);
        StringBuilder out = new StringBuilder();
        appendLocalizedPlainText(component, code, out);
        return out.toString().trim();
    }

    private static void appendLocalizedPlainText(Component component, String code, StringBuilder out) {
        if (component instanceof TextComponent text) {
            out.append(text.content());
        } else if (component instanceof TranslatableComponent translatable) {
            out.append(resolveSingleLocaleTranslation(translatable.key(), translatable.fallback(), code));
        }
        for (Component child : component.children()) {
            appendLocalizedPlainText(child, code, out);
        }
    }

    public static String resolveSingleLocaleTranslation(String key, String fallback, String code) {
        if (key != null && !key.isEmpty()) {
            try {
                CraftEngine engine = CraftEngine.instance();
                if (engine != null) {
                    TranslationManager tm = engine.translationManager();
                    if (tm != null) {
                        Map<String, ClientLangData> clientLangs = tm.clientLangData();
                        if (clientLangs != null) {
                            boolean triedEnglish = false;
                            for (String candidate = code; candidate != null; candidate = LanguageBundle.fallbackOf(candidate)) {
                                triedEnglish |= "en_us".equals(candidate);
                                String hit = lookupClientLang(clientLangs.get(candidate), key);
                                if (hit != null) return hit;
                            }
                            if (!triedEnglish) {
                                String hit = lookupClientLang(clientLangs.get("en_us"), key);
                                if (hit != null) return hit;
                            }
                        }
                        for (String candidate = code; candidate != null; candidate = LanguageBundle.fallbackOf(candidate)) {
                            String mm = tm.miniMessageTranslation(key, Locale.forLanguageTag(candidate.replace('_', '-')));
                            if (mm == null || mm.isEmpty()) continue;
                            String plain = AdventureHelper.plainTextContent(
                                    AdventureHelper.customMiniMessage().deserialize(mm));
                            if (plain != null && !plain.isEmpty()) {
                                return plain;
                            }
                            return mm;
                        }
                    }
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        if (fallback != null && !fallback.isEmpty()) {
            return fallback;
        }
        return key != null ? key : "";
    }

    private static String lookupClientLang(ClientLangData data, String key) {
        if (data == null) {
            return null;
        }
        String value = data.translate(key);
        return value == null || value.isEmpty() ? null : value;
    }

    public static final class Builder {
        private final String title;
        private int accentColor = DEFAULT_ACCENT;
        private String subtitle = "";
        private String bottomCounter = "";
        private List<ItemEntry> items;
        private List<BarEntry> bars;
        private List<LineEntry> lines;

        private Builder(String title) {
            this.title = Objects.requireNonNullElse(title, "");
        }

        public Builder accentColor(int argb) {
            this.accentColor = argb;
            return this;
        }

        public Builder subtitle(String subtitle) {
            this.subtitle = subtitle == null ? "" : subtitle;
            return this;
        }

        public Builder bottomCounter(String bottomCounter) {
            this.bottomCounter = bottomCounter == null ? "" : bottomCounter;
            return this;
        }

        private boolean itemsFull() {
            return this.items != null && this.items.size() >= MAX_ITEMS;
        }

        public Builder item(ItemEntry entry) {
            if (entry == null) return this;
            if (this.items == null) this.items = new ArrayList<>();
            if (this.items.size() < MAX_ITEMS) this.items.add(entry);
            return this;
        }

        public Builder item(Player viewer, ItemStack stack) {
            if (itemsFull()) return this;
            return item(ItemEntry.fromItemStack(viewer, stack));
        }

        public Builder item(Player viewer, ItemStack stack, int count) {
            if (itemsFull()) return this;
            return item(ItemEntry.fromItemStack(viewer, stack, count, null, false));
        }

        public Builder item(Player viewer, ItemStack stack, int count, String label) {
            if (itemsFull()) return this;
            return item(ItemEntry.fromItemStack(viewer, stack, count, label, false));
        }

        public Builder gridItem(Player viewer, ItemStack stack) {
            if (itemsFull()) return this;
            return item(ItemEntry.fromItemStack(viewer, stack, stack == null ? 0 : stack.getAmount(), "", true));
        }

        public Builder gridItem(Player viewer, ItemStack stack, int count) {
            if (itemsFull()) return this;
            return item(ItemEntry.fromItemStack(viewer, stack, count, "", true));
        }

        public Builder spriteItem(String spriteId, int tintColor, int count) {
            if (itemsFull()) return this;
            return item(ItemEntry.sprite(spriteId, tintColor, count, true));
        }

        public Builder bar(String label, float progress, int fillColor, String valueText) {
            if (this.bars == null) this.bars = new ArrayList<>();
            if (this.bars.size() < MAX_BARS) {
                this.bars.add(new BarEntry(label, progress, fillColor, valueText));
            }
            return this;
        }

        public Builder line(String text) {
            return line(text, DEFAULT_LINE_COLOR);
        }

        public Builder line(String text, int color) {
            if (text == null || text.isEmpty()) return this;
            if (this.lines == null) this.lines = new ArrayList<>();
            if (this.lines.size() < MAX_LINES) {
                this.lines.add(new LineEntry(text, color));
            }
            return this;
        }

        public BlockHudSnapshot build() {
            return new BlockHudSnapshot(
                    this.title,
                    this.accentColor,
                    this.subtitle,
                    this.items,
                    this.bars,
                    this.lines,
                    this.bottomCounter
            );
        }
    }
}
