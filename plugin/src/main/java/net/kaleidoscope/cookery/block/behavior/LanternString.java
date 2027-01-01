package net.kaleidoscope.cookery.block.behavior;

import net.kaleidoscope.lib.compat.PacketTransport;
import java.util.*;
import java.util.function.Consumer;
import net.kaleidoscope.cookery.block.entity.render.*;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.util.*;
import net.kaleidoscope.lib.block.BlockControllers;
import net.kaleidoscope.lib.recipe.ItemPolicy;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.DirectionUtils;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.block.entity.tick.SleepingBlockEntityTicker;
import net.momirealms.craftengine.core.entity.player.*;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehavior;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.*;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import net.momirealms.craftengine.libraries.nbt.ListTag;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.BlocksProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;

/** Both knots store the link. Only the originating knot renders it and owns its one refund. */
public final class LanternString extends BukkitBlockBehavior implements EntityBlock, BlockShape {
    public static final Key ITEM = Key.of("kaleidoscopecookery:red_lantern_string");
    public static final Key ANCHOR = Key.of("kaleidoscopecookery:red_lantern_string_anchor");
    private static final String DATA = ANCHOR.asString();
    private static final int MAX_LINKS = 16;
    private final EnumMap<Direction, Object> shapes = new EnumMap<>(Direction.class);
    public LanternString(BlockDefinition definition) {
        super(definition);
        for (Direction face : Direction.values()) {
            var p = point(BlockPos.ZERO, face);
            shapes.put(face, ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(p.getX()-.125,p.getY()-.125,p.getZ()-.125,
                    p.getX()+.125,p.getY()+.125,p.getZ()+.125)));
        }
    }
    private static Vector point(BlockPos p, Direction face) {
        return new Vector(p.x()+.5-.375*face.stepX(), p.y()+.5-.375*face.stepY(), p.z()+.5-.375*face.stepZ());
    }
    private static Direction face(ImmutableBlockState state) { return state.get(state.<Direction>getProperty("facing")); }
    @Override public void initControllerId(int id) { }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new Knot(entity); }
    @Override public Object getShape(Object b, Object raw, Object level, Object pos, Object ctx) {
        var state = BlockStateUtils.getNullableCustomBlockState(raw);
        return shapes.get(state == null || state.isEmpty() ? Direction.UP : face(state));
    }
    @Override public Object getCollisionShape(Object b,Object s,Object w,Object p,Object ctx) { return ShapesProxy.INSTANCE.empty(); }
    @Override public Object getSupportShape(Object b,Object s,Object w,Object p) { return ShapesProxy.INSTANCE.empty(); }
    private static boolean supportsKnot(Object state) {
        return !BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isAir(state) && !BlockStateUtils.isReplaceable(state);
    }
    @Override public Object updateShape(Object b, Object[] args) {
        var state = BlockStateUtils.getNullableCustomBlockState(args[0]);
        if (state != null && !state.isEmpty() && DirectionUtils.fromNMSDirection(args[updateShape$direction]) == face(state).opposite()
                && !supportsKnot(args[updateShape$neighborState])) return BlocksProxy.AIR$defaultState;
        return args[0];
    }
    private static Knot knot(World world, BlockPos p) {
        if (!BlockControllers.owned(world,p)) return null;
        var state = CraftEngineBlocks.getCustomBlockState(BlockControllers.location(world,p).getBlock());
        return state == null || state.isEmpty() || !ANCHOR.equals(state.owner().value().id())
                ? null : BlockControllers.interactive(world,p,Knot.class);
    }
    private record End(BlockPos pos, Direction face) {
        boolean valid(World world, org.bukkit.entity.Player player) {
            if (!BlockControllers.owned(world, pos) || !BlockControllers.owned(world, pos.relative(face.opposite()))) return false;
            var support = BlockControllers.location(world, pos.relative(face.opposite())).getBlock();
            if (!supportsKnot(BlockStateUtils.getBlockState(support))) return false;
            var at = BlockControllers.location(world, pos);
            var old = knot(world, pos);
            return old != null ? !old.removing && old.links.size() < MAX_LINKS && InteractGuard.canInteract(player, at)
                    : at.getBlock().getType().isAir() && InteractGuard.canPlace(player, at);
        }
        Knot create(World world) {
            var old = knot(world,pos);
            if (old != null) return old;
            var state = CraftEngineBlocks.byId(ANCHOR).defaultState();
            var at = BlockControllers.location(world,pos);
            if (!at.getBlock().getType().isAir() || !CraftEngineBlocks.place(at, state.with(state.<Direction>getProperty("facing"),face),true)) return null;
            return knot(world,pos);
        }
    }
    public static final class Placement extends ItemBehavior {
        private record Mark(UUID world, End end, int slot) { }
        private final Map<org.bukkit.entity.Player, Mark> marks = Collections.synchronizedMap(new WeakHashMap<>());
        @Override public InteractionResult useOnBlock(UseOnContext ctx) {
            if (ctx.getPlayer() == null || ctx.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            var actor = (org.bukkit.entity.Player) ctx.getPlayer().platformPlayer();
            World world = actor.getWorld();
            if (!Bukkit.isOwnedByCurrentRegion(actor) || actor.getGameMode() == GameMode.SPECTATOR || actor.getGameMode() == GameMode.ADVENTURE
                    || !ItemPolicy.placeable(ITEM.asString()) || !BlockControllers.owned(world, ctx.getClickedPos())) return InteractionResult.FAIL;
            var old = knot(world,ctx.getClickedPos());
            var next = old == null ? new End(ctx.getClickedPos().relative(ctx.getClickedFace()),ctx.getClickedFace())
                    : new End(ctx.getClickedPos(),face(old.blockEntity().blockState));
            if (!next.valid(world,actor)) return message(actor,"cannot_place");
            int slot = actor.getInventory().getHeldItemSlot();
            Mark mark = marks.remove(actor);
            if (mark == null || mark.slot != slot || !mark.world.equals(world.getUID())
                    || actor.getLocation().toVector().distanceSquared(point(mark.end.pos,mark.end.face)) > 576) {
                marks.put(actor,new Mark(world.getUID(),next,slot));
                return message(actor,"click_other");
            }
            var start = mark.end;
            if (start.pos.equals(next.pos) || start.pos.relative(start.face.opposite()).equals(next.pos.relative(next.face.opposite()))) return message(actor,"too_close");
            if (!near(start.pos,next.pos)) return message(actor,"too_far");
            if (!start.valid(world,actor) || !actor.isValid() || !ctx.getItem().id().equals(ITEM)) return message(actor,"cannot_place");
            var a = start.create(world);
            if (a == null) return message(actor,"cannot_place");
            var b = next.create(world);
            if (b == null || a.links.containsKey(next.pos) || b.links.containsKey(start.pos) || !a.blockEntity().isValid()
                    || !actor.isValid() || !ctx.getPlayer().getItemInHand(ctx.getHand()).id().equals(ITEM)) {
                a.retireEmpty();
                if (b != null) b.retireEmpty();
                return message(actor,"cannot_place");
            }
            a.links.put(next.pos, new Link(true,face(b.blockEntity().blockState)));
            b.links.put(start.pos, new Link(false,face(a.blockEntity().blockState)));
            InventoryUtils.shrinkHeld(ctx.getPlayer(),ctx.getPlayer().getItemInHand(ctx.getHand()),1);
            a.changed(); b.changed();
            a.light(next.pos, actor);
            world.playSound(BlockControllers.location(world,next.pos),"minecraft:block.lantern.place",.8f,1.1f);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        private InteractionResult message(org.bukkit.entity.Player p,String key) {
            p.sendActionBar(net.kyori.adventure.text.Component.translatable("message.kaleidoscopecookery.lantern_string."+key));
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
    }
    private static boolean near(BlockPos a, BlockPos b) {
        double x=(double)a.x()-b.x(), y=(double)a.y()-b.y(), z=(double)a.z()-b.z();
        return x*x+y*y+z*z <= 256;
    }
    private record Link(boolean origin, Direction face) { }
    private static final class Knot extends BlockEntityController implements BlockEntityElement {
        private final Map<BlockPos,Link> links = new LinkedHashMap<>();
        private final List<Strand> strands = new ArrayList<>();
        private final Map<BlockPos, Set<BlockPos>> lights = new HashMap<>();

        void light(BlockPos target, org.bukkit.entity.Player actor) {
            var link = links.get(target);
            if (link == null || !link.origin) return;
            var strand = strands.stream().filter(s -> s.target.equals(target)).findFirst().orElse(null);
            if (strand == null) return;
            for (var pos : strand.lamps) {
                if (!BlockControllers.owned(world(),pos)) continue;
                var at = BlockControllers.location(world(),pos);
                var block = at.getBlock();
                if (!block.getType().isAir() || block.getLightFromBlocks() >= 14 || !InteractGuard.canPlace(actor, at)
                        || !block.getType().isAir() || !blockEntity.isValid() || links.get(target) != link) continue;
                var light = (org.bukkit.block.data.type.Light) org.bukkit.Material.LIGHT.createBlockData();
                light.setLevel(14);
                block.setBlockData(light,false);
                lights.computeIfAbsent(target, ignored -> new HashSet<>()).add(pos);
            }
            blockEntity.world.blockEntityChanged(blockEntity.pos);
        }
        private void unlight(BlockPos target) {
            var positions = lights.remove(target);
            if (positions == null) return;
            var world = world();
            for (var pos : positions) {
                if (!BlockControllers.owned(world,pos)) continue;
                var block = BlockControllers.location(world,pos).getBlock();
                if (block.getBlockData() instanceof org.bukkit.block.data.type.Light lamp && lamp.getLevel()==14 && !lamp.isWaterlogged()) {
                    block.setType(org.bukkit.Material.AIR,false);
                }
            }
        }
        private boolean removing;
        private int ticks;
        private final SleepingBlockEntityTicker<Knot> ticker =
                new SleepingBlockEntityTicker<>((level, pos, raw, controller) -> controller.tick());
        Knot(BlockEntity be) { super(be); }
        World world() { return (World) blockEntity.world.world().platformWorld(); }
        void changed() {
            blockEntity.world.blockEntityChanged(blockEntity.pos);
            TrackedPlayers.forEach(blockEntity,this::hide);
            activate();
            TrackedPlayers.forEach(blockEntity,this::show);
            if (!links.isEmpty() && !removing) this.ticker.wakeUp();
        }
        void retireEmpty() {
            if (!removing && links.isEmpty() && blockEntity.isValid() && knot(world(),blockEntity.pos)==this)
                CraftEngineBlocks.remove(BlockControllers.location(world(),blockEntity.pos).getBlock());
        }
        @Override public void onRemove() {
            if (removing) return;
            removing = true;
            var snapshot = Map.copyOf(links); links.clear();
            for (var e : snapshot.entrySet()) {
                var peer = knot(world(),e.getKey());
                boolean connected = peer != null && peer.links.remove(blockEntity.pos) != null;
                unlight(e.getKey());
                if (connected) peer.unlight(blockEntity.pos);
                if (e.getValue().origin || connected) refund();
                if (connected) { peer.changed(); peer.retireEmpty(); }
            }
            super.onRemove();
        }
        private void refund() { DropUtils.dropOnRemove(blockEntity, InventoryUtils.createOrEmpty(ITEM)); }
        @Override public void saveCustomData(CompoundTag tag) {
            var data = new ListTag();
            links.forEach((pos,link) -> {
                var row = new CompoundTag(); row.putLong("end",pos.asLong()); row.putString("face",link.face.name());
                row.putBoolean("origin",link.origin);
                var lit = lights.get(pos);
                if (lit != null) row.putLongArray("lights", lit.stream().mapToLong(p -> p.asLong()).toArray());
                data.add(row);
            });
            tag.put(DATA,data);
        }
        @Override public void onLoad() {
            super.onLoad();
            if (!links.isEmpty() && !removing) this.ticker.wakeUp();
        }
        @Override public void loadCustomData(CompoundTag tag) {
            links.clear(); lights.clear();
            var data = tag.getList(DATA);
            if (data == null) return;
            for (var entry : data) if (entry instanceof CompoundTag row && links.size() < MAX_LINKS) {
                var pos = BlockPos.of(row.getLong("end",blockEntity.pos.asLong()));
                if (!pos.equals(blockEntity.pos) && near(pos,blockEntity.pos)) try {
                    var link = new Link(row.getBoolean("origin",false),Direction.valueOf(row.getString("face","")));
                    links.put(pos,link);
                    if (link.origin && row.containsKey("lights")) {
                        var saved = row.getLongArray("lights");
                        if (saved != null && saved.length <= 16) for (long packed : saved) {
                            var lamp = BlockPos.of(packed);
                            if (near(lamp,blockEntity.pos)) lights.computeIfAbsent(pos, ignored -> new HashSet<>()).add(lamp);
                        }
                    }
                } catch (IllegalArgumentException ignored) { }
            }
            if (!links.isEmpty()) this.ticker.wakeUp();
        }
        @Override public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(CEWorld w, ImmutableBlockState state) {
            return createTickerHelper(this.ticker);
        }
        void tick() {
            if (removing || links.isEmpty()) {
                this.ticker.sleep();
                return;
            }
            if (++ticks % 10 != 0) return;
            if (ticks % 100 == 0) {
                // Repair the other half only when its chunk is already available on this region.
                for (var pos : List.copyOf(links.keySet())) {
                    if (!BlockControllers.owned(world(),pos) || !BlockControllers.activated(blockEntity.world,pos)) continue;
                    var peer = knot(world(),pos);
                    if (peer != null && peer.links.containsKey(blockEntity.pos)) continue;
                    var link = links.remove(pos);
                    unlight(pos);
                    if (link != null && link.origin) refund();
                    changed(); retireEmpty();
                    if (removing) {
                        this.ticker.sleep();
                        return;
                    }
                }
            }
            if (strands.isEmpty()) return;
            var viewers = TrackedPlayers.snapshotInRange(blockEntity,2);
            if (viewers.isEmpty()) return;
            float angle = world().isThundering() ? .21f : world().hasStorm() ? .13f : .05f;
            List<Object> packets = new ArrayList<>();
            for (var strand : strands) strand.collectSwingPackets(packets, angle, ticks);
            if (packets.isEmpty()) return;
            Object packet = packets.size() == 1 ? packets.get(0) : PacketBundles.of(packets);
            for (var viewer : viewers) PacketTransport.send(viewer, packet);
        }
        @Override public boolean hasElement() { return true; }
        @Override public void gatherElements(Consumer<BlockEntityElement> sink) { sink.accept(this); }
        @Override public void activate() {
            strands.clear();
            Vector from = point(blockEntity.pos,face(blockEntity.blockState));
            links.forEach((p,l) -> { if (l.origin) strands.add(new Strand(from,point(p,l.face),p)); });
        }
        @Override public void show(Player player) { for (var s : strands) s.display.show(player); }
        @Override public void update(Player player) { for (var s : strands) s.display.update(player); }
        @Override public void hide(Player player) { for (var s : strands) s.display.hide(player); }
    }
    private static final class Strand {
        final ItemDisplaySet display;
        final int cords;
        final BlockPos target;
        final Set<BlockPos> lamps = new HashSet<>();
        Strand(Vector from, Vector to, BlockPos target) {
            this.target = target;
            var delta = to.clone().subtract(from);
            double horizontal = Math.hypot(delta.getX(),delta.getZ());
            double sag = horizontal < .05 ? 0 : Math.min(2.4, horizontal*.12+.15);
            cords = Math.max(8, Math.min(48,(int)Math.ceil(delta.length()*3)));
            var curve = new Vector[cords+1];
            double length = 0;
            for (int j=0;j<=cords;j++) {
                double t = (double)j/cords;
                curve[j] = from.clone().add(delta.clone().multiply(t)).subtract(new Vector(0,4*sag*t*(1-t),0));
                if (j>0) length += curve[j].distance(curve[j-1]);
            }
            int lamps = Math.max(1,(int)(length/1.25));
            display = new ItemDisplaySet(cords+lamps);
            double first = (length - (lamps - 1) * 1.25) * .5;
            display.batch(batch -> build(batch, curve, first));
        }
        private void build(ItemDisplaySet.Batch batch, Vector[] curve, double next) {
            var rope = InventoryUtils.createOrEmpty(Key.of("show:kaleidoscopecookery/lantern_cord"));
            var lamp = InventoryUtils.createOrEmpty(Key.of("show:kaleidoscopecookery/lantern_lamp"));
            int index=cords;
            for (int j=0;j<cords;j++) {
                var v = curve[j+1].clone().subtract(curve[j]);
                float size=(float)v.length();
                var middle=curve[j].clone().add(v.clone().multiply(.5));
                var rotation = new Quaternionf().rotationTo(0,1,0,(float)v.getX(),(float)v.getY(),(float)v.getZ());
                set(batch,j,at(middle).item(rope).scale(.028f,size+.008f,.028f).leftRotation(rotation));
                while (index < display.size() && next <= size) {
                    // The display origin is the hanging loop; the lamp body is half a block below it.
                    Vector hook = curve[j].clone().add(v.clone().multiply(next/size));
                    this.lamps.add(new BlockPos(hook.getBlockX(), (int) Math.floor(hook.getY() - .5), hook.getBlockZ()));
                    set(batch,index++,at(hook).item(lamp).brightness(0x00f000f0));
                    next+=1.25;
                }
                next-=size;
            }
        }
        private static ItemDisplayPackets at(Vector p) {
            return ItemDisplayPackets.at(new WorldPosition(null,p.getX(),p.getY(),p.getZ())).itemTransform((byte)0);
        }
        private void set(ItemDisplaySet.Batch batch, int i, ItemDisplayPackets packets) {
            int id = display.id(i);
            batch.setPackets(i, packets.spawn(id, display.uuid(i)), packets.meta(id));
        }
        void collectSwingPackets(List<Object> sink, float amount, int ticks) {
            for (int j = cords; j < display.size(); j++) {
                float a = amount * (float) Math.sin(ticks * .115 + j * .68);
                sink.add(ItemDisplayPackets.builder().interpolation(10, 0).leftRotation(new Quaternionf().rotateZ(a)).meta(display.id(j)));
            }
        }
    }
}
