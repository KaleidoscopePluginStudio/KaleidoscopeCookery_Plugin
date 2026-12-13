package net.kaleidoscope.lib.effect;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.util.BoundingBox;

/** Standalone JVM contract. Any unexpected world, chunk or foreign entity access fails the test. */
public final class OwnedEffectQueryTest {
    private static final BoundingBox AREA = new BoundingBox(-0.5, 4, 4, 14.5, 6, 6);
    private boolean local;
    private boolean westLoaded;
    private int queries;
    private int reads;
    private final World world = proxy(World.class, (self, method, args) -> switch (method.getName()) {
        case "isChunkLoaded" -> {
            int x = (int) args[0];
            check(this.local || x != 1, "checked load state on a foreign chunk");
            yield this.westLoaded || x != -1;
        }
        case "getChunkAt" -> {
            int x = (int) args[0];
            check(!this.local && (x == 0 || (x == -1 && this.westLoaded))
                            && (int) args[1] == 0 && Boolean.FALSE.equals(args[2]),
                    "loaded an unavailable chunk or requested generation");
            yield chunk();
        }
        case "getNearbyEntities" -> {
            check(this.local, "native query crossed region boundary");
            this.queries++;
            yield List.of(candidates());
        }
        default -> throw new AssertionError(method);
    });
    private final Entity foreign = proxy(Entity.class, (self, method, args) -> {
        throw new AssertionError("foreign entity read: " + method);
    });
    private final Entity source = entity(true, AREA);
    private final Entity hit = entity(true, new BoundingBox(14, 5, 5, 15, 6, 6));
    private boolean resident;

    private Chunk chunk() {
        return proxy(Chunk.class, (self, method, args) -> switch (method.getName()) {
            case "isEntitiesLoaded" -> this.resident;
            case "getEntities" -> {
                check(this.resident, "forced an entity load");
                this.reads++;
                Entity[] values = candidates();
                values[0] = this.hit; // Duplicate slice entry must not deliver twice.
                yield values;
            }
            default -> throw new AssertionError(method);
        });
    }

    private Entity[] candidates() {
        return new Entity[] {this.source, this.hit, this.foreign, entity(false, AREA),
                entity(true, new BoundingBox(14.5, 5, 5, 15, 6, 6)),
                entity(true, new BoundingBox(1, 7, 5, 2, 8, 6))};
    }

    private Entity entity(boolean valid, BoundingBox box) {
        UUID id = UUID.randomUUID();
        return proxy(Entity.class, (self, method, args) -> switch (method.getName()) {
            case "getUniqueId" -> id;
            case "isValid" -> valid;
            case "getWorld" -> this.world;
            case "getBoundingBox" -> box;
            default -> throw new AssertionError(method);
        });
    }

    private void verify() throws Exception {
        Server server = proxy(Server.class, (self, method, args) -> {
            check(method.getName().equals("isOwnedByCurrentRegion"), method.getName());
            if (args.length == 1) {
                return args[0] != this.foreign;
            }
            return this.local || (int) args[1] != 1;
        });
        // Bukkit.setServer boots native build-info services; this test runs with API classes only.
        Field field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        check(field.get(null) == null, "standalone test only");
        field.set(null, server);
        try {
            check(EffectEntities.chunks(AREA).equals(List.of(new EffectEntities.Chunk(-1, 0),
                    new EffectEntities.Chunk(0, 0), new EffectEntities.Chunk(1, 0))), "negative / padded bounds");
            check(EffectEntities.nearbyOwned(this.foreign, AREA, Entity.class).isEmpty(), "foreign source");
            check(query().isEmpty() && this.reads == 0, "nonresident entity slice");
            this.resident = true;
            List<Entity> partial = query();
            check(partial.size() == 1 && partial.getFirst() == this.hit && this.reads == 1, "partial results");
            // All chunks loaded, but just the two-block search halo crosses into another owner.
            this.westLoaded = true;
            check(query().size() == 1 && this.reads == 3 && this.queries == 0, "foreign halo or duplicate hit");
            this.local = true;
            List<Entity> local = query();
            check(local.size() == 1 && local.getFirst() == this.hit && this.queries == 1, "local results");
        } finally {
            field.set(null, null);
        }
    }

    private List<Entity> query() {
        return EffectEntities.nearbyOwned(this.source, AREA, Entity.class);
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        new OwnedEffectQueryTest().verify();
        System.out.println("OwnedEffectQueryTest PASSED");
    }
}
