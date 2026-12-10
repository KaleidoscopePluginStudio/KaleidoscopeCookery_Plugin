package ict.minesunshineone.cookery.teabanner;

import net.kaleidoscope.cookery.util.BlockEntityNbt;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.DyeColor;

import java.util.Locale;

/** Same semantic data is written to CE block storage and the picked or dropped item. */
record TeaBannerState(DyeColor color, Item pattern) {
    private static final String KEY = "kaleidoscopecookery:tea_banner";
    static final TeaBannerState DEFAULT = new TeaBannerState(DyeColor.RED, Item.empty());

    static TeaBannerState decode(CompoundTag data) {
        if (data == null || !data.containsKey("color")) return DEFAULT;
        DyeColor color;
        try { color = DyeColor.valueOf(data.getString("color", "RED")); }
        catch (IllegalArgumentException invalid) { color = DyeColor.RED; }
        var pattern = BlockEntityNbt.getItem(data, "pattern", BlockEntityNbt.dataVersion(data));
        return new TeaBannerState(color, pattern == null || pattern.isEmpty() || art(pattern) == null ? Item.empty() : pattern.copyWithCount(1));
    }

    static TeaBannerState fromBlock(CompoundTag tag) { return decode(tag.getCompound(KEY)); }
    static TeaBannerState fromItem(Item item) {
        return item.getSparrowTag(KEY) instanceof CompoundTag tag ? decode(tag) : DEFAULT;
    }
    private CompoundTag encode() {
        var tag = BlockEntityNbt.newData();
        tag.putString("color", color.name());
        if (!pattern.isEmpty()) BlockEntityNbt.putItem(tag, "pattern", pattern);
        return tag;
    }
    void intoBlock(CompoundTag dest) { dest.put(KEY, encode()); }
    Item intoItem(Item item) { item.setSparrowTag(encode(), KEY); return item; }
    String colorName() { return color.name().toLowerCase(Locale.ROOT); }
    String patternName() { return pattern.isEmpty() ? TeaBannerRules.DEFAULT_ART : art(pattern); }
    static String art(Item item) { return TeaBannerRules.PATTERNS.get(item.id().asString()); }
}
