package net.kaleidoscope.cookery.ui.input;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.entity.Player;

// 带预设选项的 dialog（委托 kaleidoscope-lib DialogChoicePrompt）
@Deprecated(forRemoval = true)
public final class DialogChoicePrompt {
    private DialogChoicePrompt() { }

    public record Choice(String label, String translationKey, String value) {
        public Choice(String label, String value) {
            this(label, null, value);
        }

        public static Choice translated(String key, String value) {
            return new Choice(key, key, value);
        }
    }

    public static void open(Player player, String title, String description, List<Choice> choices,
                            Consumer<String> onPick, Runnable onCustom, Runnable onCancel) {
        List<net.kaleidoscope.lib.ui.input.DialogChoicePrompt.Choice> mapped = new ArrayList<>(choices.size());
        for (Choice choice : choices) {
            mapped.add(new net.kaleidoscope.lib.ui.input.DialogChoicePrompt.Choice(
                    choice.label(), choice.translationKey(), choice.value()));
        }
        net.kaleidoscope.lib.ui.input.DialogChoicePrompt.open(
                player, title, description, mapped, onPick, onCustom, onCancel);
    }
}
