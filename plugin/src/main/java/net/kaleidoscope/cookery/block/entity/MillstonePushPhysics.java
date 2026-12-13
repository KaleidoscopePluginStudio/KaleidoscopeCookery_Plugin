package net.kaleidoscope.cookery.block.entity;

import java.util.Collection;
import java.util.UUID;
import java.util.function.Consumer;
import net.kaleidoscope.cookery.api.MillstoneAnimals;
import net.kaleidoscope.cookery.block.behavior.MillstoneBehavior;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.world.WorldPosition;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

/**
 * Player push contact geometry, orbit coordinate mapping, and bystander bar-shove physics
 * extracted from {@link MillstoneController}.
 */
final class MillstonePushPhysics {
    static final float ORBIT_LATERAL_OFFSET = -0.5f;
    static final int SHOVE_INTERVAL = 4;

    private static final double PLAYER_HALF_WIDTH = 0.3;
    private static final double PUSH_MIN_RADIUS = 0.8;
    private static final float PUSH_RADIUS_MARGIN = 0.6f;
    private static final double PUSH_MAX_HEIGHT_DIFF = 1.0;

    private final MillstoneBehavior behavior;
    private final float orbitBaseDeg;
    private final Location scratchLoc = new Location(null, 0, 0, 0);

    MillstonePushPhysics(WorldPosition position, MillstoneBehavior behavior) {
        this.behavior = behavior;
        double furnitureRad = Math.toRadians(-position.yRot());
        double base = Math.atan2(-behavior.pushBarLength, ORBIT_LATERAL_OFFSET);
        this.orbitBaseDeg = (float) Math.toDegrees(furnitureRad + base) - behavior.pushAngleOffset;
    }

    Vector3f orbitOffset(WorldPosition pos, float radius, float angleDeg) {
        float furnitureRad = (float) Math.toRadians(-pos.yRot());
        Vector3f offset = new Vector3f(-radius, 0f, ORBIT_LATERAL_OFFSET);
        return offset.rotateY(furnitureRad + (float) Math.toRadians(angleDeg));
    }

    Vector3f animalOffset(WorldPosition pos, float radius, float angleDeg, boolean source) {
        if (!source) {
            return orbitOffset(pos, radius, angleDeg);
        }
        return new Vector3f(0, 0, radius).rotateY((float) Math.toRadians(angleDeg));
    }

    void moveToOrbit(WorldPosition pos, Location loc, float radius, float angleDeg, boolean source) {
        Vector3f offset = animalOffset(pos, radius, angleDeg, source);
        loc.setX(pos.x + offset.x);
        loc.setY(pos.y);
        loc.setZ(pos.z + offset.z);
    }

    private float orbitAngleOf(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(dx, dz)) - this.orbitBaseDeg;
    }

    private static float bodyHalfAngle(double distance) {
        return (float) Math.toDegrees(Math.asin(Math.min(1.0, PLAYER_HALF_WIDTH / distance)));
    }

    private static float wrapDegrees(float deg) {
        float d = deg % 360f;
        if (d >= 180f) {
            d -= 360f;
        }
        if (d < -180f) {
            d += 360f;
        }
        return d;
    }

    private float contactDelta(double dx, double dz, double dy, float orbitAngle) {
        double distSq = dx * dx + dz * dz;
        float maxRadius = this.behavior.pushBarLength + PUSH_RADIUS_MARGIN;
        if (distSq < PUSH_MIN_RADIUS * PUSH_MIN_RADIUS || distSq > maxRadius * maxRadius) {
            return Float.NaN;
        }
        if (Math.abs(dy) > PUSH_MAX_HEIGHT_DIFF) {
            return Float.NaN;
        }
        float bodyHalf = bodyHalfAngle(Math.sqrt(distSq));
        float delta = wrapDegrees(orbitAngleOf(dx, dz) - orbitAngle);
        if (delta > bodyHalf + this.behavior.pushLeadTolerance
                || delta < -bodyHalf - this.behavior.pushContactTolerance) {
            return Float.NaN;
        }
        return delta;
    }

    private static org.bukkit.entity.Player pushCandidate(Player p) {
        if (!(p.platformPlayer() instanceof org.bukkit.entity.Player bukkit)) {
            return null;
        }
        if (!Bukkit.isOwnedByCurrentRegion(bukkit) || bukkit.getGameMode() == GameMode.SPECTATOR) {
            return null;
        }
        return bukkit;
    }

    float pushAdvance(WorldPosition pos,
                      Collection<Player> trackedBy,
                      float orbitAngle,
                      int rawTick,
                      Consumer<UUID> onPusher) {
        float maxStep = MillstoneAnimals.anglePerTick(this.behavior.pushMaxSeconds);
        boolean resistTick = rawTick % SHOVE_INTERVAL == 0;
        float best = 0f;
        for (Player p : trackedBy) {
            org.bukkit.entity.Player bukkit = pushCandidate(p);
            if (bukkit == null) {
                continue;
            }
            Location loc = bukkit.getLocation(this.scratchLoc);
            double dx = loc.getX() - pos.x;
            double dz = loc.getZ() - pos.z;
            float delta = contactDelta(dx, dz, loc.getY() - pos.y, orbitAngle);
            if (Float.isNaN(delta) || delta <= 0f) {
                continue;
            }
            if (resistTick) {
                resistOverrun(bukkit, dx, dz, delta);
            }
            float step = Math.min(delta, maxStep);
            if (step > best) {
                best = step;
                onPusher.accept(bukkit.getUniqueId());
            }
        }
        return best;
    }

    private void resistOverrun(org.bukkit.entity.Player player, double dx, double dz, float delta) {
        double ratio = Math.min(1.0, delta / this.behavior.pushLeadTolerance);
        if (ratio <= 0) {
            return;
        }
        shoveAlongTangent(player, dx, dz, -this.behavior.pushResistStrength * ratio, 0);
    }

    private static void shoveAlongTangent(org.bukkit.entity.Player player,
                                          double dx, double dz, double strength, double lift) {
        double theta = Math.atan2(dx, dz);
        double y = Math.max(player.getVelocity().getY(), 0) + lift;
        player.setVelocity(new Vector(Math.cos(theta) * strength, y, -Math.sin(theta) * strength));
    }

    void shoveBystanders(WorldPosition pos, Collection<Player> trackedBy, float orbitAngle) {
        for (Player p : trackedBy) {
            org.bukkit.entity.Player bukkit = pushCandidate(p);
            if (bukkit == null) {
                continue;
            }
            Location loc = bukkit.getLocation(this.scratchLoc);
            double dx = loc.getX() - pos.x;
            double dz = loc.getZ() - pos.z;
            float delta = contactDelta(dx, dz, loc.getY() - pos.y, orbitAngle);
            if (Float.isNaN(delta) || delta < 0f) {
                continue;
            }
            if (delta > bodyHalfAngle(Math.sqrt(dx * dx + dz * dz)) + this.behavior.pushContactTolerance) {
                continue;
            }
            shoveAlongTangent(bukkit, dx, dz, this.behavior.pushShoveStrength, 0.1);
        }
    }
}
