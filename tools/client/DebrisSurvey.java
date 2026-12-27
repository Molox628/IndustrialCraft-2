package ic2probe;

import ic2.port.energy.WireEntity;
import ic2.port.materials.Obscuration;
import ic2.port.materials.WallEntity;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import static ic2probe.UXProbe.commands;

/** Only inside UXProbe's marked disposable IC2Review world. Never changes particle settings. */
final class DebrisSurvey {
    private static final BlockPos P = new BlockPos(8,79,12);
    private static final String COPPER = "ic2:copper_cable";
    private static final String RED = Boolean.getBoolean("ic2.debrisAlternate")
            ? "minecraft:block/lapis_block" : "ic2:block/wall_red";
    private static final String BARE = "ic2:block/energy/copper_cable_0";
    private static final Obscuration.Sample PRINT = new Obscuration.Sample(
            Blocks.BRICKS.defaultBlockState(),Direction.NORTH,List.of(-1));
    private static final Case WIRE = new Case("bare",COPPER,4,0,null,BARE,-1);

    // Width is in sixteenths. The slab is the only non-cubic control.
    private record Case(String label, String block, int width, int foam, Direction print, String sprite, int rgb) {
        boolean covered() { return label.equals("bronze_pipe_tiny_east_cover"); }
        boolean slab() { return block.equals("minecraft:oak_slab"); }
        boolean wall() { return block.equals("ic2:printed_wall"); }
        String properties() {
            if (wall()) return "[color=red]";
            if (block.equals("ic2:insulated_copper_cable")) return "[color="+label.substring("insulated_".length())+"]";
            return "";
        }
        String placement() {
            var tag = new CompoundTag();
            if (foam>0) tag.putInt("ic2Foam",foam);
            if (foam==2) tag.putInt("ic2FoamColor",DyeColor.RED.ordinal());
            if (print!=null) {
                var sides = new Obscuration();
                if (!sides.apply(print,PRINT)) throw new IllegalStateException(label);
                sides.sync(tag);
            }
            return "setblock 8 79 12 "+block+properties()+(tag.isEmpty() ? "" : tag.toString());
        }

        boolean ready(Level level) {
            var state=level.getBlockState(P);
            if (!block.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString())) return false;
            var tile=level.getBlockEntity(P);
            if (block.startsWith("ic2:") && (tile==null || tile.isRemoved())) return false;
            if (state.getBlock() instanceof PipeBlock) {
                for (var prop:PipeBlock.PROPERTY_BY_DIRECTION.values()) if (state.getValue(prop)) return false;
            }
            if (!properties().isEmpty()) {
                var value = state.getValue(state.getBlock().getStateDefinition().getProperty("color"));
                if (!(value instanceof DyeColor dye) || !properties().equals("[color="+dye.getName()+"]")) return false;
            }
            if (rgb!=-1) return "ic2:transport".equals(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(tile.getType()).toString())
                    && tile.getUpdateTag(level.registryAccess()).getIntOr("ic2PipeCovers",-1)
                    ==(covered()?1<<Direction.EAST.ordinal():0);
            Map<Direction,Obscuration.Sample> expected=print==null ? Map.of() : Map.of(print,PRINT);
            if (wall()) return tile instanceof WallEntity w && w.skins().sides().equals(expected);
            if (block.startsWith("ic2:")) {
                if (!(tile instanceof WireEntity w) || w.isFoamed()!=(foam>0) || w.hardened()!=(foam==2)) return false;
                return w.skins().sides().equals(expected) && (foam!=2 ||
                        w.getUpdateTag(level.registryAccess()).getIntOr("ic2FoamColor",-1)==DyeColor.RED.ordinal());
            }
            return true;
        }
    }

    private static List<Case> matrix() {
        var list=new ArrayList<Case>();
        list.add(new Case("stone","minecraft:stone",16,0,null,"minecraft:block/stone",-1));
        list.add(new Case("slab","minecraft:oak_slab",16,0,null,"minecraft:block/oak_planks",-1));
        for (String metal:List.of("bronze","steel")) {
            int width=4;
            for (String size:List.of("tiny","small","medium","large")) {
                String name=metal+"_pipe_"+size;
                list.add(new Case(name,"ic2:"+name,width,0,null,"ic2:block/pipe_side",
                        metal.equals("bronze") ? 0xae5111 : 0x808080));
                width+=2;
            }
        }
        list.add(new Case("bronze_pipe_tiny_east_cover","ic2:bronze_pipe_tiny",4,0,null,"ic2:block/pipe_side",0xae5111));
        list.add(WIRE);
        for (var dye : DyeColor.values()) {
            String texture = dye == DyeColor.RED && Boolean.getBoolean("ic2.debrisAlternate")
                    ? "minecraft:block/emerald_block" : "ic2:block/energy/copper_cable_1_"+dye.getName();
            list.add(new Case("insulated_"+dye.getName(),"ic2:insulated_copper_cable",6,0,null,texture,-1));
        }
        list.add(new Case("soft",COPPER,16,1,null,"ic2:block/foam",-1));
        list.add(new Case("red",COPPER,16,2,null,RED,-1));
        for (Direction side:List.of(Direction.UP,Direction.SOUTH)) {
            String texture=side==Direction.UP ? "minecraft:block/bricks" : RED;
            list.add(new Case("wire_"+side,COPPER,16,2,side,texture,-1));
            list.add(new Case("wall_"+side,"ic2:printed_wall",16,0,side,texture,-1));
        }
        list.add(new Case("stone_after","minecraft:stone",16,0,null,"minecraft:block/stone",-1));
        return List.copyOf(list);
    }

    private static Field field(Class<?> owner,String name) throws ReflectiveOperationException {
        var f=owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private final Method sprint = Entity.class.getDeclaredMethod("spawnSprintParticle");
    private final Field dx=field(Particle.class,"xd"), dy=field(Particle.class,"yd"), dz=field(Particle.class,"zd");
    private final Field pending=field(ParticleEngine.class,"particlesToAdd");
    private final Field groups=field(ParticleEngine.class,"particles");
    private final Field particles=field(ParticleGroup.class,"particles");
    private final Field sprite=field(SingleQuadParticle.class,"sprite");
    private final Field red=field(SingleQuadParticle.class,"rCol"), green=field(SingleQuadParticle.class,"gCol"),
            blue=field(SingleQuadParticle.class,"bCol");
    private final Field age=field(Particle.class,"age");
    private final Field x=field(Particle.class,"x"), y=field(Particle.class,"y"), z=field(Particle.class,"z");
    private final Field xo=field(Particle.class,"xo"), yo=field(Particle.class,"yo"), zo=field(Particle.class,"zo");
    private final Field origin=field(TerrainParticle.class,"pos");
    private final List<Case> cases=matrix();
    private final List<String> failures=new ArrayList<>();
    private final Set<TerrainParticle> seen=Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<Dot> batch=new ArrayList<>();
    private record Dot(double x,double y,double z,float r,float g,float b,String sprite,int age,boolean correctLayer,
                       boolean vanilla,double vx,double vy,double vz) {}
    private int index,step,waiting,grace,checks;
    private boolean stripped;
    private CompletableFuture<Boolean> confirmation;
    private CompletableFuture<Void> install;
    private final List<String> breaks=new ArrayList<>();
    private final SoundEventListener listener=(voice,event,range,loaded)->{
        String id=voice.getIdentifier().toString();
        if (id.endsWith(".break") && P.equals(BlockPos.containing(voice.getX(),voice.getY(),voice.getZ())))
            breaks.add(voice.getSource()+"/"+id);
    };
    private String expectedBreak;

    private void beginSound(Minecraft mc) {
        breaks.clear();
        var sound=mc.level.getBlockState(P).getSounds(mc.level).breakSound().orElseThrow().value();
        expectedBreak=SoundSource.BLOCKS+"/"+sound.location();
        mc.getSoundManager().addListener(listener);
    }
    private void endSound(Minecraft mc, boolean check) {
        if (expectedBreak==null) return;
        mc.getSoundManager().removeListener(listener);
        if (check) {
            String result=cases.get(index).label+" "+(stripped?"second_break":"break")+
                    " count="+breaks.size()+" expected="+expectedBreak+" heard="+breaks;
            System.out.println("IC2_DEBRIS_SOUND "+result);
            if (!breaks.equals(List.of(expectedBreak))) failures.add(result);
        }
        expectedBreak=null;
    }

    private static void checkCover(VoxelShape shape) {
        // A 1/10 plate on the east edge, an empty gap and the original tiny core.
        var expected=Shapes.or(Shapes.box(.375,.375,.375,.625,.625,.625),Shapes.box(.9,0,0,1,1,1));
        if (Shapes.joinIsNotEmpty(shape,expected,BooleanOp.NOT_SAME))
            throw new IllegalStateException("Disconnected cover or core missing "+shape.toAabbs());
    }

    DebrisSurvey() throws ReflectiveOperationException { sprint.setAccessible(true); }

    // Read pending particles synchronously. A shell can also break via a later server event.
    // Include render groups so a queue transfer cannot drop or duplicate the observation.
    private void scan(Minecraft mc, boolean capture, boolean immediate) throws Exception {
        scan((Iterable<?>)pending.get(mc.particleEngine),capture,immediate);
        for (Object group:((Map<?,?>)groups.get(mc.particleEngine)).values())
            scan((Iterable<?>)particles.get(group),capture,immediate);
    }
    private void scan(Iterable<?> source,boolean capture,boolean immediate) throws Exception {
        for (Object p:source) {
            if (!(p instanceof TerrainParticle t) || !seen.add(t) || !capture) continue;
            if (!immediate && !P.equals(origin.get(t))) continue;
            int ticks=age.getInt(t);
            var texture=(TextureAtlasSprite)sprite.get(t);
            batch.add(new Dot((ticks==0?x:xo).getDouble(t)-P.getX(),(ticks==0?y:yo).getDouble(t)-P.getY(),
                    (ticks==0?z:zo).getDouble(t)-P.getZ(),red.getFloat(t),green.getFloat(t),blue.getFloat(t),
                    texture.contents().name().toString(),ticks,SingleQuadParticle.Layer.bySprite(texture).equals(t.getLayer()),
                    t.getClass()==TerrainParticle.class,dx.getDouble(t),dy.getDouble(t),dz.getDouble(t)));
        }
    }
    private void begin(Minecraft mc) throws Exception {
        seen.clear();
        batch.clear();
        scan(mc,false,false);
    }

    private static boolean near(double a,double b) { return Math.abs(a-b)<1e-6; }
    private static int axis(double value) {
        for(int i=0;i<4;i++) if (near(value,(i+.5)/4)) return i;
        return -1;
    }
    private static boolean hitAxis(double value,int normal,double min,double max) {
        if (normal<0) return near(value,min-.1);
        if (normal>0) return near(value,max+.1);
        return value>=min+.1-1.e-6 && value<=max-.1+1.e-6;
    }
    private void verify(Minecraft mc,Case c,String action,Direction face) throws Exception {
        boolean hit=face!=null;
        int count=hit ? 1 : c.slab()?32:64;
        double min=.5-c.width/32.,max=1-min;
        var grid=new HashSet<Integer>();
        int badColor=0,badSprite=0,badPosition=0,late=0;
        var rows=new StringBuilder();
        var label=cases.get(index).label;
        for(var d:batch) {
            if (d.age>1) late++;
            if (!d.sprite.equals(c.sprite) || !d.correctLayer) badSprite++;
            if (!near(d.r,c.rgb==-1?.6f:((c.rgb>>16)&255)/255f)
                    || !near(d.g,c.rgb==-1?.6f:((c.rgb>>8)&255)/255f)
                    || !near(d.b,c.rgb==-1?.6f:(c.rgb&255)/255f)) badColor++;
            if (hit) {
                if (!hitAxis(d.x,face.getStepX(),min,max) || !hitAxis(d.y,face.getStepY(),min,c.slab()?.5:max)
                        || !hitAxis(d.z,face.getStepZ(),min,max)) badPosition++;
            } else {
                int i=axis(d.x),j=axis(d.y),k=axis(d.z);
                if (i<0 || j<0 || k<0 || c.slab() && j>1 || !grid.add(i*16+j*4+k)) badPosition++;
            }
            rows.append(label).append('\t').append(action).append('\t').append(d.x).append('\t').append(d.y)
                    .append('\t').append(d.z).append('\t').append(d.r).append('\t').append(d.g).append('\t')
                    .append(d.b).append('\t').append(d.sprite).append('\t').append(d.age).append('\t')
                    .append(d.correctLayer).append('\n');
        }
        Files.writeString(mc.gameDirectory.toPath().resolve("debris.tsv"),rows,StandardOpenOption.APPEND);
        String result=label+" "+action+" count="+batch.size()+"/"+count+" wrongXYZ="+badPosition+
                " wrongRGB="+badColor+" wrongSprite="+badSprite+" late="+late+" expected="+c.sprite+
                " first="+(batch.isEmpty()?"none":batch.getFirst());
        System.out.println("IC2_DEBRIS "+result);
        checks++;
        if (batch.size()!=count || badPosition+badColor+badSprite+late!=0) failures.add(result);
    }

    // Exercise vanilla's actual spawn method on a detached entity. No player movement,
    // entity registration or server packet is needed. Read both queues before the next tick.
    private void movement(Minecraft mc, Case c) throws Exception {
        if (mc.options.particles().get()!=ParticleStatus.ALL)
            throw new IllegalStateException("Debris movement checks require ALL particles in the test instance");
        var state=mc.level.getBlockState(P);
        double height=state.getCollisionShape(mc.level,P).max(Direction.Axis.Y,.5,.5);
        if (!(height>0 && height<=1)) throw new IllegalStateException("No support at center "+c.label);
        var runner=new ItemEntity(EntityTypes.ITEM,mc.level);
        runner.setId(Integer.MAX_VALUE-BuiltInRegistries.ENTITY_TYPE.getId(EntityTypes.ITEM));
        runner.setPos(P.getX()+.5,P.getY()+height,P.getZ()+.5);
        runner.setDeltaMovement(.07,0,-.09);
        if (mc.level.getEntity(runner.getId())!=null || !runner.getOnPosLegacy().equals(P))
            throw new IllegalStateException("Invalid detached runner "+c.label);
        begin(mc);
        sprint.invoke(runner);
        verifyMotion(mc,c,"run",height,1,false);
        var option=new BlockParticleOption(ParticleTypes.BLOCK,state);
        landing(mc,c,option,"land",height,50,false);
        if (c.label.equals("wall_up") || c.label.equals("bronze_pipe_tiny")) {
            // The detached runner can report P as its support while we vary the viewing distance.
            // Neither the player nor any object tracked by the server is moved.
            var distant=new ItemEntity(EntityTypes.ITEM,mc.level) {
                @Override public BlockPos getOnPosLegacy() {return P;}
            };
            var settings=mc.options.particles();
            var initial=settings.get();
            try {
                settings.set(ParticleStatus.MINIMAL);
                begin(mc);
                mc.getConnection().handleParticleEvent(new ClientboundLevelParticlesPacket(option,false,false,
                        P.getX()+.5,P.getY()+height,P.getZ()+.5,0,0,0,.15f,50));
                scan(mc,true,true);
                if (!batch.isEmpty()) failures.add("MINIMAL landing "+batch.size());
                checks++;
                for (double distance:new double[]{32.,32.01}) {
                    distant.setPos(mc.player.getX(),mc.player.getY()+distance,mc.player.getZ());
                    begin(mc);
                    boolean handled=ic2.port.transport.BlockDebris.sprint(mc.level,distant,option,
                            P.getX()+.5,P.getY()+height+.1,P.getZ()+.5,0.,1.5,0.);
                    scan(mc,true,true);
                    if (!handled || batch.size()!=(distance==32.?1:0))
                        failures.add("Sprint range "+distance+" "+batch.size());
                    checks++;
                }
            } finally { settings.set(initial); }
            System.out.println("IC2_DEBRIS_RANGE "+c.label+" MINIMAL near=32 far=32.01");
            for (int count:new int[]{40,170,310,320,340,350,375})
                landing(mc,c,option,"level_"+count,height,count,false);
            landing(mc,c,option,"override",height,50,true);
            landing(mc,c,option,"other_count",height,51,false);
            if (dev.architectury.platform.Platform.isNeoForge()) {
                var constructor=BlockParticleOption.class.getConstructor(
                        net.minecraft.core.particles.ParticleType.class,
                        net.minecraft.world.level.block.state.BlockState.class,BlockPos.class);
                var exact=constructor.newInstance(ParticleTypes.BLOCK,state,P);
                landing(mc,c,exact,"neo_pos",height,50,false);
                // Packet coords still point to P. The supplied support is empty, so never re-infer P.
                if (!mc.level.isEmptyBlock(P.east())) throw new IllegalStateException("Nonempty control");
                var stale=constructor.newInstance(ParticleTypes.BLOCK,state,P.east());
                landing(mc,c,stale,"neo_stale",height,50,false);
            }
        }
    }

    private void landing(Minecraft mc,Case c,BlockParticleOption option,String action,double height,int n,
                         boolean override) throws Exception {
        var packet=new ClientboundLevelParticlesPacket(option,override,false,
                P.getX()+.5,P.getY()+height,P.getZ()+.5,0,0,0,.15f,n);
        begin(mc);
        mc.getConnection().handleParticleEvent(packet);
        int expected=switch(n) {
            case 170 -> 169;
            case 310 -> 309;
            case 320 -> 319;
            case 340 -> 339;
            default -> n;
        };
        verifyMotion(mc,c,action,height,expected,override || n==51 || action.equals("neo_stale"));
    }

    private void verifyMotion(Minecraft mc,Case c,String action,double height,int n,boolean control) throws Exception {
        scan(mc,true,true);
        boolean run=action.equals("run");
        boolean vanilla=control || c.block.startsWith("minecraft:");
        int bad=0;
        double square=0;
        var rows=new StringBuilder();
        for (var d:batch) {
            boolean position=run ? near(d.y,height+.1) && Math.abs(d.x-.5)<=.125001 && Math.abs(d.z-.5)<=.125001
                    : near(d.x,.5) && near(d.y,height) && near(d.z,.5);
            // The negative controls must keep the genuine vanilla factory output, even on a printed tile.
            boolean material=control || d.sprite.equals(c.sprite)
                    && near(d.r,c.rgb==-1?.6f:((c.rgb>>16)&255)/255f)
                    && near(d.g,c.rgb==-1?.6f:((c.rgb>>8)&255)/255f)
                    && near(d.b,c.rgb==-1?.6f:(c.rgb&255)/255f);
            if (!position || !material || d.vanilla!=vanilla || !d.correctLayer || d.age!=0) bad++;
            square+=d.vx*d.vx+d.vy*d.vy+d.vz*d.vz;
            rows.append(c.label).append('\t').append(action).append('\t').append(d.x).append('\t')
                    .append(d.y).append('\t').append(d.z).append('\t').append(d.r).append('\t').append(d.g)
                    .append('\t').append(d.b).append('\t').append(d.sprite).append('\t').append(d.vanilla)
                    .append('\t').append(d.vx).append('\t').append(d.vy).append('\t').append(d.vz).append('\n');
        }
        Files.writeString(mc.gameDirectory.toPath().resolve("debris-motion.tsv"),rows,StandardOpenOption.APPEND);
        double rms=Math.sqrt(square/(3*n));
        String result=c.label+" "+action+" count="+batch.size()+"/"+n+" wrong="+bad+" rms="+rms+
                " first="+(batch.isEmpty()?"none":batch.getFirst());
        System.out.println("IC2_DEBRIS_MOTION "+result);
        checks++;
        if (batch.size()!=n || bad!=0 || !Double.isFinite(rms)) failures.add(result);
    }

    private boolean afterBreak(Level level,Case c) {
        return c.foam>0 ? WIRE.ready(level) : level.isEmptyBlock(P) && level.getBlockEntity(P)==null;
    }

    boolean tick(Minecraft mc) throws Exception {
        try {
            return advance(mc);
        } catch (Exception | Error failure) {
            endSound(mc,false);
            throw failure;
        }
    }

    private boolean advance(Minecraft mc) throws Exception {
        Case c=stripped?WIRE:cases.get(index);
        if (++waiting>220) throw new IllegalStateException("Debris timeout "+c.label+" step="+step+" state="+
                mc.level.getBlockState(P)+" tile="+mc.level.getBlockEntity(P)+" hand="+mc.player.getMainHandItem()+" ray="+mc.hitResult);
        switch (step) {
            case 0 -> {
                Files.writeString(mc.gameDirectory.toPath().resolve("debris-motion.tsv"),
                        "case\taction\tx\ty\tz\tr\tg\tb\tsprite\tvanilla\tvx\tvy\tvz\n");
                Files.writeString(mc.gameDirectory.toPath().resolve("debris.tsv"),
                        "case\taction\tx\ty\tz\tr\tg\tb\tsprite\tage\tcorrect_layer\n");
                commands(mc,"gamemode creative @a","clear @a","fill 6 78 10 10 83 15 air",
                        "fill 6 77 10 10 77 15 smooth_stone","tp @a 8.5 78 14.5 180 3.4");
            }
            case 1 -> {
                // A cover scattered by the previous pipe may land in the selected slot.
                if (mc.player.getMainHandItem().is(BuiltInRegistries.ITEM.getOptional(
                        Identifier.parse("ic2:pump_lv_cover")).orElseThrow())) {
                    if (waiting%10==1) commands(mc,"clear @a ic2:pump_lv_cover");
                    return false;
                }
                if (!mc.player.isCreative() || !mc.player.getMainHandItem().isEmpty() ||
                        !mc.level.isLoaded(P) || !mc.level.isEmptyBlock(P)) return false;
                commands(mc,"tp @a 8.5 78 14.5 180 "+(c.slab()?"10.5":"3.4"),c.placement());
            }
            case 2 -> {
                if (c.covered()) {
                    if (install==null) {
                        if (!mc.level.getBlockState(P).is(BuiltInRegistries.BLOCK.getOptional(Identifier.parse(c.block)).orElseThrow())
                                || mc.level.getBlockEntity(P)==null) return false;
                        var server=mc.getSingleplayerServer();
                        install=server.submit(()->{
                            var world=server.overworld();
                            int slot=Direction.EAST.ordinal();
                            var pump=BuiltInRegistries.ITEM.getOptional(Identifier.parse("ic2:pump_lv_cover")).orElseThrow();
                            if (!(world.getBlockEntity(P) instanceof Container pipe) || !pipe.getItem(slot).isEmpty()
                                    || !world.isEmptyBlock(P.east()))
                                throw new IllegalStateException("Expected unconnected pipe with empty east slot");
                            pipe.setItem(slot,new ItemStack(pump));
                            pipe.setChanged();
                            if (!pipe.getItem(slot).is(pump) || !c.ready(world))
                                throw new IllegalStateException("Missing server cover");
                        });
                        return false;
                    }
                    if (!install.isDone()) return false;
                    install.join();
                }
                // A rare random cure during setup should not turn a wet sample into a dry one.
                if (c.foam==1 && mc.level.getBlockEntity(P) instanceof WireEntity wire && wire.hardened()) {
                    if (waiting%10==0) commands(mc,"setblock 8 79 12 air",c.placement());
                    return false;
                }
                if (!c.ready(mc.level) || !(mc.player.pick(5,1,false) instanceof BlockHitResult hit)
                        || hit.getType()!=HitResult.Type.BLOCK || !hit.getBlockPos().equals(P)) return false;
                var shape=mc.level.getBlockState(P).getShape(mc.level,P).bounds();
                if (c.covered()) {
                    checkCover(mc.level.getBlockState(P).getShape(mc.level,P));
                    checkCover(mc.level.getBlockState(P).getCollisionShape(mc.level,P));
                } else if (!near(shape.getXsize(),c.width/16.) || !near(shape.getZsize(),c.width/16.)
                        || !near(shape.getYsize(),c.slab()?.5:c.width/16.))
                    throw new IllegalStateException("Unexpected shape "+c.label+" "+shape);
                movement(mc,c);
                for (Direction side:Direction.values()) {
                    begin(mc);
                    mc.level.addBreakingBlockEffects(P,side,false);
                    scan(mc,true,true);
                    verify(mc,c,"hit_"+side,side);
                }
            }
            case 3 -> {
                if (!c.ready(mc.level)) throw new IllegalStateException("Changed before effect "+c.label);
                begin(mc);
                mc.level.addDestroyBlockEffect(P,mc.level.getBlockState(P));
                scan(mc,true,true);
                verify(mc,c,"direct",null);
            }
            case 4 -> {
                if (!c.ready(mc.level)) throw new IllegalStateException("Changed before break "+c.label);
                begin(mc);
                if (c.foam>0 || stripped) beginSound(mc);
                boolean started=mc.gameMode.startDestroyBlock(P,Direction.SOUTH);
                scan(mc,true,true);
                System.out.println("IC2_DEBRIS_START "+c.label+" accepted="+started+" immediate="+batch.size());
                grace=0;
                confirmation=null;
            }
            case 5 -> {
                scan(mc,true,false);
                if (!afterBreak(mc.level,c)) return false;
                if (confirmation==null) {
                    var server=mc.getSingleplayerServer();
                    confirmation=server.submit(()->{
                        var level=server.overworld();
                        if (!afterBreak(level,c)) return false;
                        if (c.covered()) {
                            var pump=BuiltInRegistries.ITEM.getOptional(Identifier.parse("ic2:pump_lv_cover")).orElseThrow();
                            int ground=level.getEntitiesOfClass(ItemEntity.class,new AABB(P).inflate(5)).stream()
                                    .map(ItemEntity::getItem).filter(s->s.is(pump)).mapToInt(ItemStack::getCount).sum();
                            int held=level.players().stream().mapToInt(p->p.getInventory().countItem(pump)).sum();
                            if (ground+held!=1) throw new IllegalStateException("Cover count "+ground+"+"+held);
                            System.out.println("IC2_DEBRIS_COVER ground="+ground+" held="+held);
                        }
                        return true;
                    });
                    return false;
                }
                if (!confirmation.isDone()) return false;
                if (!confirmation.join()) { confirmation=null; return false; }
                if (++grace<10) return false;
                endSound(mc,true);
                verify(mc,c,stripped?"second_break":"break",null);
                waiting=0;
                if (c.foam>0) {
                    stripped=true;
                    step=4;
                    return false;
                }
                stripped=false;
                if (++index<cases.size()) { step=1; return false; }
                System.out.println("IC2_DEBRIS_SUMMARY cases="+cases.size()+" checks="+checks+" failures="+failures.size());
                if (!failures.isEmpty()) throw new IllegalStateException("Debris mismatches="+failures.size()+" first="+failures.getFirst());
                return true;
            }
            default -> throw new IllegalStateException("Debris step "+step);
        }
        step++;
        waiting=0;
        return false;
    }
}
