package net.kaleidoscope.lib.ui.input.compat;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kaleidoscope.lib.ui.MenuTasks;
import net.kaleidoscope.lib.ui.input.DialogChoicePrompt;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.entity.Player;

/**
 * Paper 1.21.6+ Dialog API implementation isolated in compat so main compiles strictly against Paper 1.21.1.
 */
public final class DialogPromptCompat {
    private static final int MAX_BUTTONS = 10;
    private static final String INPUT_KEY = "value";
    private static final int MAX_LENGTH = 128;
    private static final Duration CALLBACK_LIFETIME = Duration.ofMinutes(5);

    private DialogPromptCompat() { }

    public static void openChoice(Player player, String title, String description, List<DialogChoicePrompt.Choice> choices,
                                  Consumer<String> onPick, Runnable onCustom, Runnable onCancel) {
        ClickCallback.Options options = ClickCallback.Options.builder()
                .uses(1)
                .lifetime(CALLBACK_LIFETIME)
                .build();
        List<ActionButton> buttons = new ArrayList<>();
        for (DialogChoicePrompt.Choice choice : choices) {
            if (buttons.size() >= MAX_BUTTONS) {
                break;
            }
            DialogActionCallback callback = (response, audience) ->
                    MenuTasks.runFor(player, () -> onPick.accept(choice.value()));
            Component label = choice.translationKey() == null
                    ? Component.text(choice.label())
                    : Component.translatable(choice.translationKey());
            buttons.add(ActionButton.create(label, null, 90, DialogAction.customClick(callback, options)));
        }
        buttons.add(ActionButton.create(Component.text("自定义"), null, 90,
                DialogAction.customClick((response, audience) -> MenuTasks.runFor(player, onCustom), options)));
        buttons.add(ActionButton.create(Component.text("取消"), null, 90,
                DialogAction.customClick((response, audience) -> MenuTasks.runFor(player, onCancel), options)));

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text(title))
                        .canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(Component.text(description))))
                        .build())
                .type(DialogType.multiAction(buttons, null, 2)));

        player.closeInventory();
        player.showDialog(dialog);
    }

    public static void openText(Player player, String title, String label, String initial,
                                Consumer<String> onConfirm, Runnable onCancel) {
        openText(player, title, label, initial, MAX_LENGTH, onConfirm, onCancel);
    }

    public static void openText(Player player, String title, String label, String initial, int maxLength,
                                Consumer<String> onConfirm, Runnable onCancel) {
        int resolvedMaxLength = maxLength > 0 ? maxLength : MAX_LENGTH;
        ClickCallback.Options options = ClickCallback.Options.builder()
                .uses(1)
                .lifetime(CALLBACK_LIFETIME)
                .build();
        DialogAction confirm = DialogAction.customClick((response, audience) -> {
            String raw = response.getText(INPUT_KEY);
            MenuTasks.runFor(player, () -> {
                if (raw == null) {
                    onCancel.run();
                    return;
                }
                onConfirm.accept(raw);
            });
        }, options);
        DialogAction cancel = DialogAction.customClick(
                (response, audience) -> MenuTasks.runFor(player, onCancel), options);

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text(title))
                        .canCloseWithEscape(true)
                        .inputs(List.of(DialogInput.text(INPUT_KEY, Component.text(label))
                                .initial(initial)
                                .maxLength(resolvedMaxLength)
                                .build()))
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.create(Component.text("确认"), null, 100, confirm),
                        ActionButton.create(Component.text("取消"), null, 100, cancel))));

        player.closeInventory();
        player.showDialog(dialog);
    }
}
