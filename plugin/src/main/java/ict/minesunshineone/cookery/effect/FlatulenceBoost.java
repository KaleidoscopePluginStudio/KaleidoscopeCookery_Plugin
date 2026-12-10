package ict.minesunshineone.cookery.effect;

import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Vanilla sneak-press boost; no timer, cooldown, or fall immunity. */
final class FlatulenceBoost {
    static final String SOUND = "kaleidoscopecookery:entity.fart";

    private FlatulenceBoost() { }

    static void boost(Player player) {
        Vector velocity = player.getVelocity();
        velocity.setY(velocity.getY() + 0.75);
        player.setVelocity(velocity);
        Location location = player.getLocation();
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        world.spawnParticle(Particle.CLOUD, location.clone().add(0, 0.25, 0), 10, 0.25, 0.25, 0.25, 0.1);
        world.playSound(new Location(world, location.getBlockX() + 0.5, location.getBlockY() + 0.5, location.getBlockZ() + 0.5),
                SOUND, SoundCategory.PLAYERS, 1, 0.8f + ThreadLocalRandom.current().nextFloat() * 0.4f);
    }
}
