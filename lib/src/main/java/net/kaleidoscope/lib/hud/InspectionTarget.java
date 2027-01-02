package net.kaleidoscope.lib.hud;

import java.io.ByteArrayOutputStream;
import java.util.Locale;
import java.util.Objects;
import net.kaleidoscope.lib.block.CropRegistry;
import net.kaleidoscope.lib.recipe.RecipeHub;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Optional, independently leased identity for the authorized HUD target. No client coordinate queries. */
final class InspectionTarget {
    private static final int CROP = 1 << 6;
    private static final int REQUIRED = 1 << 7;
    private static final String[] TOOLS = {"pickaxe", "axe", "shovel", "hoe", "shears", "sword"};
    private static final byte[] EMPTY = new byte[0];
    private ImmutableBlockState state;
    private int x, y, z, entity;
    private long sent, revision;
    private String title;
    private Locale locale;
    private byte[] payload = EMPTY;

    boolean visible() { return payload.length != 0; }

    void clear(Player player) {
        if (!visible()) return;
        ClientEnhancedHandshake.instance().sendPayload(player, ClientEnhancedHandshake.INSPECT, EMPTY);
        payload = EMPTY;
        state = null;
        title = null;
    }

    void update(Player player, Block block, int entity, BlockHudAccess access, BlockHudSnapshot card,
                long tick, long revision) {
        ImmutableBlockState next = entity == 0 ? access.state() : null;
        if (next != null && next.isEmpty()) next = null;
        if (next == null && card == null) {
            clear(player);
            return;
        }
        String name = card == null ? "" : card.title();
        boolean same = visible() && state == next && this.entity == entity && this.revision == revision
                && x == block.getX() && y == block.getY() && z == block.getZ()
                && Objects.equals(title, name) && player.locale().equals(locale);
        if (same && tick - sent < BlockHudDelivery.RENEW_TICKS) return;
        byte[] bytes = same ? payload : describe(block.getX(), block.getY(), block.getZ(), entity, next, name, player);
        if (!access.eligible()) {
            clear(player);
            return;
        }
        if (!same && java.util.Arrays.equals(bytes, payload) && tick - sent < BlockHudDelivery.RENEW_TICKS) {
            // Age-only changes often share an identical name, model and tool policy.
            state = next;
            this.revision = revision;
            locale = player.locale();
            title = name;
            return;
        }
        ClientEnhancedHandshake.instance().sendPayload(player, ClientEnhancedHandshake.INSPECT, bytes);
        payload = bytes;
        state = next;
        x = block.getX(); y = block.getY(); z = block.getZ();
        this.entity = entity;
        this.revision = revision;
        title = name;
        locale = player.locale();
        sent = tick;
    }

    private static byte[] describe(int x, int y, int z, int entity, ImmutableBlockState state, String title, Player viewer) {
        Key key = state == null ? titleKey(title) : state.owner().value().id();
        String id = key == null ? "" : key.asString();
        String source = key == null ? "" : RecipeHub.displayName(key.namespace());
        int flags = 0, tier = 0, power = 0;
        if (state != null) {
            var settings = state.settings();
            if (title.isEmpty()) title = BlockHudSnapshot.tr(state.owner().value().translationKey(), key.value().replace('_', ' '));
            if (CropRegistry.find(state) != null) flags |= CROP;
            if (settings.requireCorrectTool()) flags |= REQUIRED;
            power = Math.max(0, settings.requiredBreakPower());
            for (Key tag : settings.tags()) {
                if (!"minecraft".equals(tag.namespace())) continue;
                String path = tag.value();
                if (path.startsWith("mineable/")) {
                    String tool = path.substring(9);
                    for (int i = 0; i < TOOLS.length; i++) if (TOOLS[i].equals(tool)) flags |= 1 << i;
                } else {
                    tier = Math.max(tier, switch (path) {
                        case "needs_stone_tool" -> 1;
                        case "needs_iron_tool" -> 2;
                        case "needs_diamond_tool" -> 3;
                        default -> 0;
                    });
                }
            }
        }
        BlockHudSnapshot.ItemEntry icon = null;
        if (key != null) {
            try {
                Key item = state == null ? null : state.settings().itemId();
                var definition = item == null ? null : CraftEngineItems.byId(item);
                if (definition == null) definition = CraftEngineItems.byId(key);
                if (definition != null) icon = BlockHudSnapshot.ItemEntry.fromItemStack(viewer, definition.buildBukkitItem(), 1, "", false);
            } catch (RuntimeException | LinkageError ignored) {
                // A pack can use a player-dependent item builder. Keep the name and use the viewer icon instead.
            }
        }
        return encode(x, y, z, entity, flags, tier, power, id, title, source, icon);
    }

    private static Key titleKey(String title) {
        if (!title.startsWith("@tr:block.") && !title.startsWith("@tr:item.")) return null;
        int first = title.indexOf('.') + 1;
        int split = title.indexOf('.', first), end = title.indexOf('|');
        if (end < 0) end = title.length();
        if (split <= first || split + 1 >= end) return null;
        String id = title.substring(first, split) + ":" + title.substring(split + 1, end);
        return id.matches("[a-z0-9._-]+:[a-z0-9._/-]+") ? Key.of(id) : null;
    }

    static byte[] encode(int x, int y, int z, int entity, int flags, int tier, int power,
                         String id, String title, String source, BlockHudSnapshot.ItemEntry icon) {
        var out = new ByteArrayOutputStream(192);
        WireCodec.writeU8(out, 1);
        WireCodec.writeI32(out, x); WireCodec.writeI32(out, y); WireCodec.writeI32(out, z);
        WireCodec.writeI32(out, entity);
        WireCodec.writeU8(out, flags); WireCodec.writeU8(out, tier); WireCodec.writeI32(out, power);
        WireCodec.writeUtf8(out, id); WireCodec.writeUtf8(out, title); WireCodec.writeUtf8(out, source);
        if (icon != null) {
            WireCodec.writeUtf8(out, icon.baseItemId()); WireCodec.writeUtf8(out, icon.itemModelId());
            WireCodec.writeI32(out, icon.customModelData()); WireCodec.writeI32(out, icon.tintColor());
            WireCodec.writeU8(out, icon.glint() ? 1 : 0);
        }
        return out.size() > 8192 ? EMPTY : out.toByteArray();
    }
}
