package net.kaleidoscope.cookery.item;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.recipe.ItemPolicy;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;

/** Server-side edition of the guide. The item never replaces or opens the CE item browser. */
public final class CookeryManual implements Listener {
    private final Book book;
    public CookeryManual(JavaPlugin plugin) {
        var pages = new ArrayList<Component>();
        var contents = new ArrayList<Component>();
        try (var input = plugin.getResource("kitchen-source/guide.tsv");
             var reader = new BufferedReader(new InputStreamReader(java.util.Objects.requireNonNull(input), StandardCharsets.UTF_8))) {
            var rows = reader.lines().toList();
            int indexPages = (rows.size() + 7) / 8;
            for (var row : rows) {
                String[] fields = row.split("\\t");
                var title = Component.translatable(fields[0], NamedTextColor.DARK_RED);
                contents.add(title.clickEvent(ClickEvent.changePage(indexPages + pages.size() + 1)));
                for (int j = 1; j < fields.length; j++) {
                    pages.add(title.clickEvent(ClickEvent.changePage(1)).append(Component.newline()).append(Component.newline())
                            .append(Component.translatable(fields[j], NamedTextColor.BLACK)));
                }
            }
            for (int page = indexPages - 1; page >= 0; page--) {
                Component index = Component.text("◆  " + (page + 1) + " / " + indexPages + "\n\n", NamedTextColor.DARK_GREEN);
                for (int i = page*8; i < Math.min(page*8+8, contents.size()); i++) index = index.append(contents.get(i)).append(Component.newline());
                pages.addFirst(index);
            }
        } catch (IOException ex) { throw new IllegalStateException("Cannot read kitchen guide", ex); }
        book = Book.book(Component.translatable("patchouli.kaleidoscope_cookery.book.name"), Component.text("Kaleidoscope"), pages);
    }
    @EventHandler(priority = EventPriority.HIGH)
    public void read(PlayerInteractEvent event) {
        if (!event.getAction().isRightClick() || event.getHand() != EquipmentSlot.HAND || event.getItem() == null
                || !"kaleidoscopecookery:cookery_manual".equals(Items.id(event.getItem())) || !ItemPolicy.usable(event.getItem())) return;
        if (event.getClickedBlock() != null && event.useInteractedBlock() == Event.Result.DENY) return;
        event.setCancelled(true);
        event.getPlayer().openBook(book);
    }
}
