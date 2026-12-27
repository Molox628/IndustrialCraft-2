package ic2test.cells;

import dev.architectury.platform.Platform;
import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;

/** Execute only inside RubberProbe's checked, empty plot. The fire state is never placed. */
final class FireProbe {
    private final ServerLevel level;
    private final BlockPos air;
    private final boolean neo = Platform.isNeoForge();
    private final Method spread, burn;
    private int blocks, states, wet, sides;

    private FireProbe(ServerLevel level, BlockPos air) throws ReflectiveOperationException {
        this.level=level;
        this.air=air;
        spread=odds("getIgniteOdds");
        burn=odds("getBurnOdds");
    }
    private Method odds(String name) throws ReflectiveOperationException {
        // NeoForge checks the state's directional hooks and data map, not the vanilla FireBlock tables.
        if (neo) return BlockState.class.getMethod(name,BlockGetter.class,BlockPos.class,Direction.class);
        var method=FireBlock.class.getDeclaredMethod(name,BlockState.class);
        method.setAccessible(true);
        return method;
    }
    private int read(Method method,BlockState state,Direction face) throws ReflectiveOperationException {
        return (int)(neo ? method.invoke(state,level,air,face) : method.invoke(Blocks.FIRE,state));
    }
    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(Identifier.parse(id.contains(":")?id:"ic2:"+id)).orElseThrow();
    }
    private void measure(String id,int spreadOdds,int burnOdds,boolean lava) throws ReflectiveOperationException {
        int count=0, water=0;
        for (var state:block(id).getStateDefinition().getPossibleStates()) {
            boolean soaked=state.getValueOrElse(WATERLOGGED,false);
            if (soaked) ++water;
            for (var side:Direction.values()) {
                int s=read(spread,state,side), b=read(burn,state,side);
                if (s!=(soaked?0:spreadOdds) || b!=(soaked?0:burnOdds) || state.ignitedByLava()!=lava)
                    throw new AssertionError(state+" "+side+" spread/burn/lava "+s+"/"+b+"/"+state.ignitedByLava()
                            +" expected "+(soaked?0:spreadOdds)+"/"+(soaked?0:burnOdds)+"/"+lava);
                if (!neo) break;
            }
            count++;
        }
        if (count==0 || id.equals("rubber_leaves") && (water==0 || water==count)) throw new AssertionError(id);
        states+=count;
        wet+=water;
        blocks++;
        System.out.println("IC2_FIRE_ODDS "+id+" states="+count+" wet="+water+" drySpread="+spreadOdds
                +" dryBurn="+burnOdds+" lava="+lava);
    }

    private void support(BlockState sample,boolean expected) {
        var east=air.east();
        int flags=Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        try {
            level.setBlock(east,sample,flags);
            if (!level.getBlockState(east).equals(sample)) throw new AssertionError("Support setup "+sample);
            var fire=BaseFireBlock.getState(level,air);
            boolean survives=fire.canSurvive(level,air);
            if (!fire.is(Blocks.FIRE) || survives!=expected || fire.getValue(FireBlock.EAST)!=expected
                    || fire.getValue(FireBlock.UP) || fire.getValue(FireBlock.WEST)
                    || fire.getValue(FireBlock.NORTH) || fire.getValue(FireBlock.SOUTH) || !level.isEmptyBlock(air))
                throw new AssertionError("Side support "+sample+" fire="+fire+" survives="+survives+" expected="+expected);
            System.out.println("IC2_FIRE_SIDE "+sample+" survives="+survives+" east="+fire.getValue(FireBlock.EAST));
            sides++;
        } finally {
            level.setBlock(east,Blocks.AIR.defaultBlockState(),flags);
        }
    }

    private void run() throws ReflectiveOperationException {
        measure("rubber_wood",4,20,true);
        measure("rubber_leaves",30,20,true);
        measure("rubber_sapling",0,0,false);
        for (String id:List.of("wood_scaffold","reinforced_wood_scaffold")) measure(id,8,20,true);
        for (String id:List.of("iron_scaffold","reinforced_iron_scaffold","iron_storage_box","bronze_storage_box",
                "steel_storage_box","iridium_storage_box","generator","wall","printed_wall","crop_stick","itnt","nuke",
                "barrel","minecraft:stone")) measure(id,0,0,false);
        for (String id:List.of("foam","reinforced_foam","dynamite","wooden_storage_box","copper_cable",
                "insulated_copper_cable","tin_cable","insulated_tin_cable","gold_cable","insulated_gold_cable",
                "double_insulated_gold_cable","iron_cable","insulated_iron_cable","double_insulated_iron_cable",
                "triple_insulated_iron_cable","glass_cable","detector_cable","splitter_cable")) measure(id,0,0,true);
        measure("minecraft:oak_planks",5,20,true);
        for (String id:List.of("minecraft:stone","wall","rubber_sapling","iron_scaffold"))
            support(block(id).defaultBlockState(),false);
        for (String id:List.of("printed_wall","generator","copper_cable","wooden_storage_box","minecraft:oak_log",
                "rubber_wood","rubber_leaves","wood_scaffold","reinforced_wood_scaffold"))
            support(block(id).defaultBlockState(),true);
        support(block("rubber_leaves").defaultBlockState().setValue(WATERLOGGED,true),false);
        System.out.println("IC2_FIRE_PASS loader="+(neo?"neoforge":"fabric")+" blocks="+blocks+" states="+states
                +" wet="+wet+" supports="+sides);
    }

    static void verify(ServerLevel level,BlockPos air) {
        try {
            new FireProbe(level,air).run();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot inspect active fire implementation",e);
        }
    }
}
