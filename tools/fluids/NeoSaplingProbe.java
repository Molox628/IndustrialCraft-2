package ic2test.cells;

import com.mojang.serialization.MapCodec;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.BonemealEvent;
import net.neoforged.neoforge.event.level.BlockGrowFeatureEvent;

/** Only inside RubberProbe's previously checked plot on an isolated dedicated server. */
final class NeoSaplingProbe {
    private final ServerLevel level;
    private final BlockPos pos;
    private final BlockState sap = BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:rubber_sapling"))
            .orElseThrow().defaultBlockState();
    private final SaplingBlock block = (SaplingBlock)sap.getBlock();
    private final ResourceKey<Feature> key = ResourceKey.create(Registries.FEATURE,Identifier.parse("ic2:rubber_tree"));
    private Consumer<BlockGrowFeatureEvent> action;
    private RandomSource expected;
    private int calls, placements;
    private boolean cancelMeal;
    private BlockState earlyReplacement;
    private RuntimeException placementFailure;
    private final StringBuilder order = new StringBuilder();

    private NeoSaplingProbe(ServerLevel level, BlockPos pos) { this.level=level; this.pos=pos; }
    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError("Sapling event "+message);
    }

    static void verify(ServerLevel level, BlockPos pos) {
        var test=new NeoSaplingProbe(level,pos);
        Consumer<BlockGrowFeatureEvent> tree=test::onTree;
        Consumer<BonemealEvent> meal=test::onMeal;
        var bus=NeoForge.EVENT_BUS;
        bus.addListener(BlockGrowFeatureEvent.class,tree);
        try {
            bus.addListener(BonemealEvent.class,meal);
            try { test.run(); }
            finally { bus.unregister(meal); }
        } finally { bus.unregister(tree); }
    }

    private void onMeal(BonemealEvent event) {
        if (event.getLevel()!=level || !pos.equals(event.getPos())) return;
        check(event.isValidBonemealTarget()==(order.indexOf("G")==-1),"nested meal validity "+order);
        order.append('M');
        check(event.getStack().getCount()==2,"paid before meal event");
        if (cancelMeal) event.setCanceled(true);
        if (earlyReplacement!=null) put(pos,earlyReplacement);
    }

    private void onTree(BlockGrowFeatureEvent event) {
        if (event.getLevel()!=level || !pos.equals(event.getPos())) return;
        check(level.getServer().isSameThread() && level.getBlockState(pos)==sap,"thread or original state");
        check(event.getFeature()!=null && event.getFeature().is(key) && event.getRandom()==expected,"feature or RNG");
        check(order.indexOf("G")==-1,"duplicate event");
        order.append('G');
        calls++;
        action.accept(event);
    }

    private void put(BlockPos at,BlockState value) {
        level.setBlock(at,value,Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        check(level.getBlockState(at)==value,"write "+at+" "+value);
    }
    private void advance(Consumer<BlockGrowFeatureEvent> observer,BlockState after) {
        put(pos,sap);
        order.setLength(0);
        action=observer;
        expected=new LegacyRandomSource(1234L);
        block.advanceTree(level,pos,sap,expected);
        check(order.toString().equals("G") && level.getBlockState(pos)==after,"post event "+after);
        check(expected.nextLong()==new LegacyRandomSource(1234L).nextLong(),"unexpected height draw");
    }

    private Holder<Feature> feature(boolean result,BlockState write) {
        return Holder.direct(new Feature() {
            @Override public MapCodec<? extends Feature> codec() { throw new AssertionError("unexpected serialization"); }
            @Override public boolean place(WorldGenLevel world, ChunkGenerator generator, RandomSource random, BlockPos base) {
                check(world==level && pos.equals(base) && level.isEmptyBlock(base) && random==expected,"replacement input");
                placements++;
                if (placementFailure!=null) throw placementFailure;
                if (write!=null) put(base,write);
                return result;
            }
        });
    }

    private void run() {
        put(pos.below(),Blocks.DIRT.defaultBlockState());
        put(pos,sap);
        expected=level.getRandom();
        var meal=new ItemStack(Items.BONE_MEAL,2);
        action=e->{ check(meal.getCount()==2,"paid before tree event"); e.setCanceled(true); };
        cancelMeal=true;
        check(!BoneMealItem.growCrop(meal,level,pos) && meal.getCount()==2 && order.toString().equals("M"),
                "early cancellation");
        order.setLength(0);
        cancelMeal=false;
        check(BoneMealItem.growCrop(meal,level,pos) && meal.getCount()==1 && order.toString().equals("MG")
                && level.getBlockState(pos)==sap,"late cancellation");
        order.setLength(0);
        for (var replacement:new BlockState[]{Blocks.SHORT_GRASS.defaultBlockState(),sap.cycle(SaplingBlock.STAGE),Blocks.BARREL.defaultBlockState()}) {
            var early=new ItemStack(Items.BONE_MEAL,2);
            earlyReplacement=replacement;
            check(!BoneMealItem.growCrop(early,level,pos) && early.getCount()==2 && order.toString().equals("M")
                    && level.getBlockState(pos)==replacement,"stale bonemeal target "+replacement);
            if (replacement.hasBlockEntity()) check(level.getBlockEntity(pos)!=null,"early tile lost");
            put(pos,sap);
            order.setLength(0);
        }
        earlyReplacement=null;
        var shared=new ItemStack(Items.BONE_MEAL,2);
        action=e->{
            check(!BoneMealItem.growCrop(shared,level,pos) && shared.getCount()==2,"recursive payment");
            e.setCanceled(true);
        };
        check(BoneMealItem.growCrop(shared,level,pos) && shared.getCount()==1 && order.toString().equals("MGM")
                && level.getBlockState(pos)==sap,"single payment after recursive attempt");
        order.setLength(0);
        action=e->e.setCanceled(true);
        var rolls=new LegacyRandomSource(42L) {
            int draws;
            @Override public int nextInt(int bound) {
                check(bound==30 && ++draws==1,"natural tick draws");
                return 0;
            }
        };
        expected=rolls;
        check(level.getMaxLocalRawBrightness(pos.above())>=9,"need daylight in the disposable plot");
        sap.randomTick(level,pos,rolls);
        check(order.toString().equals("G") && rolls.draws==1 && level.getBlockState(pos)==sap,"tick cancellation");

        advance(e->e.setFeature((Holder<Feature>)null),sap);
        advance(e->e.setFeature(ResourceKey.create(Registries.FEATURE,Identifier.parse("ic2_test:absent"))),sap);
        advance(e->{e.setFeature(feature(true,Blocks.STONE.defaultBlockState())); e.setCanceled(true);},sap);
        advance(e->{block.advanceTree(level,pos,sap,expected); e.setCanceled(true);},sap);
        advance(e->put(pos,Blocks.AIR.defaultBlockState()), Blocks.AIR.defaultBlockState());
        advance(e->put(pos,Blocks.SHORT_GRASS.defaultBlockState()),Blocks.SHORT_GRASS.defaultBlockState());
        advance(e->put(pos,sap.cycle(SaplingBlock.STAGE)),sap.cycle(SaplingBlock.STAGE));
        int before=calls;
        block.advanceTree(level,pos,sap,expected);
        check(calls==before && level.getBlockState(pos)==sap.cycle(SaplingBlock.STAGE),"stale growth");
        var marker=Blocks.BARREL.defaultBlockState();
        advance(e->{put(pos,marker); e.setFeature(feature(true,null));},marker);
        check(placements==0 && level.getBlockEntity(pos)!=null,"listener tile overwritten");
        placementFailure=new IllegalStateException("test failure before writing a root");
        try {
            advance(e->e.setFeature(feature(false,null)),sap);
            throw new AssertionError("replacement exception swallowed");
        } catch (IllegalStateException failure) {
            check(failure==placementFailure && level.getBlockState(pos)==sap,"failed replacement restoration");
        } finally { placementFailure=null; }
        // The next event must not be blocked by the earlier attempt.
        advance(e->e.setFeature(feature(false,null)),sap);
        advance(e->e.setFeature(feature(false,marker)),marker);
        check(level.getBlockEntity(pos)!=null,"replacement tile overwritten");
        advance(e->e.setFeature(feature(true,Blocks.STONE.defaultBlockState())),Blocks.STONE.defaultBlockState());
        check(placements==4,"replacement count "+placements);
        put(pos,Blocks.AIR.defaultBlockState());
        for (var p:BlockPos.betweenClosed(pos.offset(-2,0,-2),pos.offset(2,12,2)))
            check(level.isEmptyBlock(p),"unexpected tree block at "+p);
        System.out.println("IC2_SAPLING_EVENT_PASS calls="+calls+" replacements="+placements+" mealCancel=0 growthCancel=1 tick=1 nested=1 earlyReplaced=3 failedPlacement=1");
    }
}
