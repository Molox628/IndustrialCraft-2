package ic2test.cells;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

/** Server thread, disposable test world only. Expectations from IC2 2.8.222 and Forge 2859. */
final class RubberProbe {
    private static final BlockPos P = new BlockPos(7,230,7);
    private final ServerLevel level;
    private final BlockState sap = state("rubber_sapling"), log = state("rubber_wood"), leaf = state("rubber_leaves");
    private final IntegerProperty resin = (IntegerProperty)log.getBlock().getStateDefinition().getProperty("resin");

    private RubberProbe(ServerLevel level) { this.level = level; }
    private static BlockState state(String path) {
        return BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath("ic2",path)).orElseThrow().defaultBlockState();
    }
    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError("Rubber: "+message);
    }
    private static final class Rolls extends LegacyRandomSource {
        final List<Integer> bounds = new ArrayList<>();
        private final int value;
        Rolls(int value) { super(42); this.value=value; }
        @Override public int nextInt(int bound) {
            bounds.add(bound);
            check(value<bound,"unexpected bound "+bound);
            return value;
        }
        @Override public int next(int bits) { throw new AssertionError("unexpected RNG next("+bits+")"); }
    }

    static java.util.function.BiConsumer<ServerLevel,BlockPos> growthEvent;

    static void verify(ServerLevel level) {
        var test = new RubberProbe(level);
        check(level.isLoaded(P),"unloaded plot");
        for (var p:plot()) check(level.isEmptyBlock(p),"occupied "+p);
        try {
            FireProbe.verify(level,P);
            if (growthEvent != null) growthEvent.accept(level,P);
            test.clear();
            test.properties();
            test.palette();
            test.wood();
            test.decay();
            test.staleUpdates();
            test.interruptedCap();
            test.interruptedWhorl();
            for (int room:new int[]{1,2,8}) test.grow(room);
        } finally { test.clear(); }
    }
    private static Iterable<BlockPos> plot() {
        return BlockPos.betweenClosed(P.offset(-2,-1,-2),P.offset(7,12,2));
    }
    private void clear() {
        for (var p:plot()) if (!level.isEmptyBlock(p))
            level.setBlock(p.immutable(),Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }
    private void put(BlockPos pos,BlockState state) {
        level.setBlock(pos,state,Block.UPDATE_CLIENTS);
        check(level.getBlockState(pos).equals(state),"cannot set "+state+" at "+pos);
    }
    private void piston(BlockState state,boolean normal,boolean destroy) {
        put(P,state);
        for (boolean allow:new boolean[]{false,true})
            check(PistonBaseBlock.isPushable(state,level,P,Direction.EAST,allow,Direction.EAST)
                    == (normal || allow && destroy),"piston allowDestroy="+allow+" "+state);
    }
    private void palette() {
        int ids=0, states=0;
        for (var block:BuiltInRegistries.BLOCK) {
            var key=BuiltInRegistries.BLOCK.getKey(block);
            if (!key.getNamespace().equals("ic2")) continue;
            String name=key.getPath();
            int expected=switch (name) {
                case "reinforced_glass","rubber_sheet","resin_sheet","wool_sheet" -> 0;
                case "steam","superheated_steam","air","oxygen","hydrogen" -> 0x999999;
                case "uu_matter","construction_foam","coolant","creosote","hot_coolant","pahoehoe_lava",
                        "biomass","biogas","distilled_water","hot_water","weed_ex","heavy_water","milk" -> 0x4040ff;
                case "iron_scaffold","reinforced_iron_scaffold","wood_scaffold","reinforced_wood_scaffold",
                        "rubber_wood","wooden_storage_box" -> 0x8f7748;
                case "crop_stick","rubber_leaves","rubber_sapling" -> 0x007c00;
                case "dynamite" -> 0xff0000;
                case "tin_ore","lead_ore","uranium_ore","bronze_block","tin_block","lead_block","silver_block",
                        "steel_block","uranium_block","machine","advanced_machine","wall","reinforced_stone","basalt",
                        "coke_kiln","coke_kiln_grate","coke_kiln_hatch","refractory_bricks","reactor_vessel" -> 0x707070;
                case "foam","reinforced_foam" -> 0xc7c7c7;
                default -> name.endsWith("_cable") ? 0xc7c7c7 : 0xa7a7a7;
            };
            for (var blockState:block.getStateDefinition().getPossibleStates()) {
                int actual=blockState.getMapColor(level,P).col;
                if (actual!=expected) throw new AssertionError("map "+blockState+" "+Integer.toHexString(actual)
                        +" expected "+Integer.toHexString(expected));
                states++;
            }
            if (Boolean.getBoolean("ic2.mapSurvey"))
                System.out.println("IC2_MAP_SAMPLE "+name+" "+block.defaultBlockState().getMapColor(level,P).col
                        +" "+block.getClass().getName()+" "+block.getStateDefinition().getPossibleStates().size());
            ids++;
        }
        check(ids>=182 && states>=19755,"incomplete map palette");
        System.out.println("IC2_MAP_COLORS_PASS blocks="+ids+" states="+states);
    }

    private void properties() {
        for (var soil:List.of(Blocks.GRASS_BLOCK,Blocks.DIRT,Blocks.COARSE_DIRT,Blocks.PODZOL,
                              Blocks.FARMLAND,Blocks.MYCELIUM,Blocks.STONE)) {
            put(P.below(),soil.defaultBlockState());
            check(sap.canSurvive(level,P)==(soil!=Blocks.MYCELIUM && soil!=Blocks.STONE),"substrate "+soil);
        }
        put(P.below(),Blocks.DIRT.defaultBlockState());
        piston(sap,false,true);
        var shape=sap.getShape(level,P);
        var b=shape.bounds();
        check(Math.abs(b.minX-.3)<1e-6 && Math.abs(b.minZ-.3)<1e-6 && b.minY==0
                && Math.abs(b.maxX-.7)<1e-6 && Math.abs(b.maxZ-.7)<1e-6 && Math.abs(b.maxY-.6)<1e-6,
                "selection "+b);
        check(sap.getCollisionShape(level,P).isEmpty(),"collision");
        for (double x:new double[]{.299,.301,.699,.701}) {
            var top=Vec3.atLowerCornerOf(P).add(x,1,.5);
            check((shape.clip(top,top.add(0,-2,0),P)!=null)==(x>.3 && x<.7),"ray "+x);
        }
        check(sap.getMapColor(level,P)==MapColor.PLANT,"sapling map");
        piston(leaf,false,true);
        check(leaf.getMapColor(level,P)==MapColor.PLANT,"leaves map");
        for (String id:List.of("tin_ore","lead_ore","uranium_ore")) {
            put(P,state(id));
            check(state(id).getMapColor(level,P)==MapColor.STONE,"map "+id);
        }
        clear();
    }

    // An unpowered dropper resets TRIGGERED only on neighborChanged, not on shape updates.
    private void arm(BlockPos pos) { put(pos,Blocks.DROPPER.defaultBlockState().setValue(TRIGGERED,true)); }
    private boolean notified(BlockPos pos) { return !level.getBlockState(pos).getValue(TRIGGERED); }

    private void wood() {
        for (var axis:Direction.Axis.values()) piston(log.setValue(AXIS,axis),true,false);
        for (var face:List.of(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST))
            for (int hole:new int[]{0,1,2}) for (int roll:new int[]{0,1,6}) {
                var before=log.setValue(HORIZONTAL_FACING,face).setValue(resin,hole);
                piston(before,hole==0,false);
                check(before.getMapColor(level,P)==MapColor.WOOD,"wood map "+before);
                arm(P.east());
                var rng=new Rolls(roll);
                check(before.isRandomlyTicking(),"wood tick disabled "+before);
                before.randomTick(level,P,rng);
                boolean wet=hole==1 && roll==0;
                check(rng.bounds.equals(List.of(7)),"regrowth RNG "+before+" "+rng.bounds);
                check(level.getBlockState(P).equals(wet ? before.setValue(resin,2) : before),"regrowth "+before+" "+roll);
                check(notified(P.east())==wet,"regrowth notification "+before+" "+roll);
            }
        clear();
    }

    private void decay() {
        for (boolean persistent:new boolean[]{false,true}) {
            put(P,log);
            for (int d=1;d<=7;d++) {
                var pos=P.east(d);
                var placed=leaf.setValue(LeavesBlock.PERSISTENT,persistent);
                put(pos,placed);
                placed.tick(level,pos,level.getRandom());
                check(level.getBlockState(pos).getValue(LeavesBlock.DISTANCE)==d,"leaf distance "+d);
            }
            for (int d=7;d>=1;d--) {
                var pos=P.east(d);
                var s=level.getBlockState(pos);
                boolean decay=!persistent && d>4;
                check(s.isRandomlyTicking()==decay,"leaf ticks "+s);
                s.randomTick(level,pos,level.getRandom());
                check(decay ? level.isEmptyBlock(pos) : level.getBlockState(pos).equals(s),"leaf decay "+s);
            }
            clear();
        }
    }

    private void staleUpdates() {
        // A distance update can be queued when a log is added immediately before randomTick.
        put(P, log);
        for (int d=1; d<=4; d++) put(P.east(d),leaf);
        var tip = P.east(4);
        var before = level.getBlockState(tip);
        check(before.isRandomlyTicking(), "expected stale distance");
        before.randomTick(level,tip,level.getRandom());
        var repaired = level.getBlockState(tip);
        check(repaired.is(leaf.getBlock()) && repaired.getValue(LeavesBlock.DISTANCE)==4
                && !repaired.isRandomlyTicking(),"stale distance not repaired");
        before.randomTick(level,tip,level.getRandom());
        check(level.getBlockState(tip)==repaired,"duplicate tick changed repaired leaf");
        // No repeated drop or resin update may replace a different block.
        put(tip,Blocks.STONE.defaultBlockState());
        before.randomTick(level,tip,level.getRandom());
        log.setValue(resin,1).randomTick(level,tip,new Rolls(0));
        sap.randomTick(level,tip,level.getRandom());
        check(level.getBlockState(tip).is(Blocks.STONE),"obsolete random tick replaced stone");
        clear();
        var wet = leaf.setValue(WATERLOGGED,true);
        put(P,wet);
        wet.randomTick(level,P,level.getRandom());
        check(level.getBlockState(P).is(Blocks.WATER),"decay lost water");
        clear();
    }

    private void interruptedCap() {
        // Original 2.8.222 WorldGenRubTree, with and without neighbour notifications.
        int[] seeds={4096,4096,16,2,4096,4099,12,1,0};
        long[] next={7151213602547714498L,64259921001362161L,4022465865852852622L,-6012666436292729252L,
                -355367585163581099L,5525004223184841710L,-6756225001360486210L,7277626163180921831L,-3395352614480012365L};
        int checked=0;
        for (int i=0;i<seeds.length;i++) for (boolean supported:new boolean[]{false,true}) {
            var ceiling=P.above(Math.min(i+2,8));
            int count=Math.max(1,i-5);
            put(P.below(),Blocks.DIRT.defaultBlockState());
            put(P,sap);
            put(ceiling,Blocks.STONE.defaultBlockState());
            if (supported) put(ceiling.above().east(),log);
            var rng=new LegacyRandomSource(seeds[i]);
            ((BonemealableBlock)sap.getBlock()).performBonemeal(level,rng,P,sap,BonemealSource.INTERACTION);
            check(rng.nextLong()==next[i],"cap RNG "+i);
            check(level.getBlockState(P).is(log.getBlock()) && level.getBlockState(ceiling).is(Blocks.STONE),"cap ceiling "+i);
            check(level.isEmptyBlock(ceiling.above(count+1)),"extra cap "+i);
            // Start at the far end. A log beside the lowest leaf supports the whole chain.
            for (int n=count;n>0;n--) {
                var tip=ceiling.above(n);
                var state=level.getBlockState(tip);
                check(state.is(leaf.getBlock()) && state.isRandomlyTicking(),"cap "+i+"/"+n+" "+state);
                state.randomTick(level,tip,level.getRandom());
                var result=level.getBlockState(tip);
                check(supported ? result.is(leaf.getBlock()) && result.getValue(LeavesBlock.DISTANCE)==n
                        : result.isAir(),"cap support "+i+"/"+n+" "+result);
                state.randomTick(level,tip,level.getRandom());
                check(level.getBlockState(tip)==result,"repeated cap tick "+i+"/"+n);
                checked++;
            }
            clear();
        }
        System.out.println("IC2_CROWN_PASS cases="+seeds.length*2+" leaves="+checked);
    }

    private void interruptedWhorl() {
        // With only one log a diagonal leaf can be sealed off by four old stone blocks.
        int checked = 0;
        for (int dx : new int[]{-1,1}) for (int dz : new int[]{-1,1}) for (int mode=0; mode<3; mode++) {
            var target=P.offset(dx,0,dz);
            var ceiling=P.above(2);
            var outer=P.offset(2*dx,0,dz);
            var edge=mode==2 ? log : Blocks.STONE.defaultBlockState();
            put(P.below(),Blocks.DIRT.defaultBlockState());
            put(P,sap);
            put(ceiling,Blocks.STONE.defaultBlockState());
            put(P.offset(dx,0,0),Blocks.STONE.defaultBlockState());
            if (mode!=1) put(P.offset(0,0,dz),Blocks.STONE.defaultBlockState());
            put(outer,edge);
            put(P.offset(dx,0,2*dz),Blocks.STONE.defaultBlockState());
            var rng=new LegacyRandomSource(0);
            ((BonemealableBlock)sap.getBlock()).performBonemeal(level,rng,P,sap,BonemealSource.INTERACTION);
            check(rng.nextLong()==425784808157066482L,"whorl RNG");
            check(level.getBlockState(P).is(log.getBlock()) && level.getBlockState(ceiling).is(Blocks.STONE)
                    && level.getBlockState(outer)==edge && level.getBlockState(P.offset(dx,0,0)).is(Blocks.STONE)
                    && level.getBlockState(P.offset(dx,0,2*dz)).is(Blocks.STONE),"whorl obstacle");
            var state=level.getBlockState(target);
            check(state.is(leaf.getBlock()) && state.isRandomlyTicking()==(mode!=1),"whorl support "+mode+" "+target);
            state.randomTick(level,target,level.getRandom());
            var result=level.getBlockState(target);
            check(mode==0 ? result.isAir() : result.is(leaf.getBlock())
                    && result.getValue(LeavesBlock.DISTANCE)==(mode==1 ? 2 : 1),"whorl decay "+mode+" "+target);
            state.randomTick(level,target,level.getRandom());
            check(level.getBlockState(target)==result,"repeated whorl tick "+mode);
            clear();
            checked++;
        }
        System.out.println("IC2_WHORL_PASS cases="+checked);
    }

    private void grow(int room) {
        put(P.below(),Blocks.DIRT.defaultBlockState());
        put(P,sap);
        put(P.above(room),Blocks.STONE.defaultBlockState());
        var plant=(BonemealableBlock)sap.getBlock();
        var source=BonemealSource.INTERACTION;
        var rng=new Rolls(0);
        // SaplingBlock's inherited target check spends one world draw, even for one feature.
        var worldRng=level.getRandom();
        long seed=worldRng.nextLong();
        worldRng.setSeed(seed);
        long expected=worldRng.nextLong();
        worldRng.setSeed(seed);
        check(plant.isValidBonemealTarget(level,P,sap,source),"bonemeal target "+room);
        check(plant.isBonemealSuccess(level,rng,P,sap,source),"bonemeal success "+room);
        check(worldRng.nextLong()==expected && rng.bounds.isEmpty(),"target RNG "+room);
        var meal=new ItemStack(Items.BONE_MEAL,2);
        check(BoneMealItem.growCrop(meal,level,P) && meal.getCount()==1,"meal consumption "+room);
        if (room==1) check(level.getBlockState(P)==sap,"blocked sapling removed");
        else {
            check(level.getBlockState(P).is(log.getBlock()),"successful bonemeal "+room);
            check(!BoneMealItem.growCrop(meal,level,P) && meal.getCount()==1,"extra meal on log "+room);
            clear();
            put(P.below(),Blocks.DIRT.defaultBlockState());
            put(P,sap);
            put(P.above(room),Blocks.STONE.defaultBlockState());
        }
        arm(P.east());
        plant.performBonemeal(level,rng,P,sap,source);
        check(notified(P.east())==(room>1),"growth notification "+room);
        check(level.getBlockState(P.above(room)).is(Blocks.STONE),"ceiling "+room);
        if (room==1) {
            check(rng.bounds.isEmpty() && level.getBlockState(P).equals(sap),"blocked growth");
        } else {
            var draws=new ArrayList<Integer>();
            draws.add(room==2 ? 2 : 5);
            for (int y=0;y<room;y++) {
                draws.add(100);
                if (y<3) draws.add(4);
                boolean whorl=room==2 || y>=3;
                if (whorl) draws.addAll(Collections.nCopies(12,Math.max(1,y+4-room)));
                var trunk=level.getBlockState(P.above(y));
                check(trunk.is(log.getBlock()) && trunk.getValue(AXIS)==Direction.Axis.Y
                        && trunk.getValue(resin)==(y<3 ? 2 : 0)
                        && (y>=3 || trunk.getValue(HORIZONTAL_FACING)==Direction.SOUTH),"log "+room+"/"+y+" "+trunk);
                for (int x=-2;x<=2;x++) for (int z=-2;z<=2;z++) {
                    var pos=P.offset(x,y,z);
                    if (x==0 && z==0 || pos.equals(P.east())) continue;
                    boolean leaves=whorl && Math.abs(x)+Math.abs(z)<=3;
                    check(leaves ? level.getBlockState(pos).is(leaf.getBlock()) : level.isEmptyBlock(pos),"whorl "+pos);
                }
            }
            // WorldGenRubTree redraws the cap limit each iteration; a blocked cell is skipped.
            draws.addAll(Collections.nCopies(room==2 ? 2 : 4,2));
            check(rng.bounds.equals(draws),"growth RNG "+room+" "+rng.bounds);
            for (int i=1;i<=4;i++) {
                var pos=P.above(room+i);
                check(room==8 && i<=2 ? level.getBlockState(pos).is(leaf.getBlock()) : level.isEmptyBlock(pos),"cap "+pos);
            }
            var second=new ItemStack(Items.BONE_MEAL,2);
            check(!BoneMealItem.growCrop(second,level,P) && second.getCount()==2,"second meal");
        }
        clear();
    }
}
