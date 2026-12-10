package ict.minesunshineone.cookery.effect;

import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.*;
import org.bukkit.entity.Player;

/** Vanilla input replaces the source client key handler; no timer, cooldown or fall immunity. */
final class FlatulenceBoost {
    static final String SOUND = "kaleidoscopecookery:entity.fart";
    private FlatulenceBoost() { }
    static void input(Player player, Input input) {
        // 26.3 fires PlayerInputEvent before it stores the new input, so holding shift cannot retrigger.
        if (!input.isSneak() || player.getCurrentInput().isSneak()) return;
        var velocity = player.getVelocity(); velocity.setY(velocity.getY() + .75); player.setVelocity(velocity);
        var location = player.getLocation(); var world = location.getWorld();
        world.spawnParticle(Particle.CLOUD, location.clone().add(0, .25, 0), 10, .25, .25, .25, .1);
        world.playSound(new Location(world, location.getBlockX() + .5, location.getBlockY() + .5, location.getBlockZ() + .5),
                SOUND, SoundCategory.PLAYERS, 1, .8f + ThreadLocalRandom.current().nextFloat() * .4f);
    }
}
