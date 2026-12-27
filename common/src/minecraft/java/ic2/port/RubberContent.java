package ic2.port;

import com.mojang.serialization.MapCodec;
import dev.architectury.platform.Platform;
import dev.architectury.registry.level.biome.BiomeModifications;
import dev.architectury.registry.registries.DeferredRegister;
import dev.architectury.registry.registries.RegistrySupplier;
import ic2.port.logic.RubberTree;
import ic2.port.worldgen.WorldRules;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.IntUnaryOperator;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.placement.MiscOverworldPlacements;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import static ic2.port.IndustrialContent.id;
import static ic2.port.IndustrialContent.properties;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS;

public final class RubberContent {
    private static final TagKey<Biome> SWAMPS = TagKey.create(Registries.BIOME, id("rubber_swamps"));
    private static final TagKey<Biome> FORESTS = TagKey.create(Registries.BIOME, id("rubber_forests"));
    private static final IntegerProperty RESIN = IntegerProperty.create("resin", 0, 2);
    private static final ResourceKey<Feature> TREE = ResourceKey.create(Registries.FEATURE, id("rubber_tree"));
    private static RegistrySupplier<Wood> wood;
    private static RegistrySupplier<LeavesBlock> leaves;
    private static RegistrySupplier<Sapling> sapling;
    private static RegistrySupplier<SoundEvent> tapSound;

    private static BlockBehaviour.Properties block(String name) {
        return BlockBehaviour.Properties.of().setId(ResourceKey.create(Registries.BLOCK, id(name)));
    }

    static void register() {
        var blocks = DeferredRegister.create("ic2", Registries.BLOCK);
        var items = DeferredRegister.create("ic2", Registries.ITEM);
        var sounds = DeferredRegister.create("ic2", Registries.SOUND_EVENT);
        var features = DeferredRegister.create("ic2", Registries.FEATURE_TYPE);
        wood = blocks.register("rubber_wood", Wood::new);
        leaves = blocks.register("rubber_leaves", Leaves::new);
        sapling = blocks.register("rubber_sapling", Sapling::new);
        for (var block : blocks) {
            String name = block.getId().getPath();
            items.register(name, () -> new BlockItem(block.get(), properties(name).useBlockDescriptionPrefix()));
        }
        items.register("treetap", () -> new Item(properties("treetap").durability(16)) {
            @Override public InteractionResult useOn(UseOnContext context) {
                return tap(context, () -> {
                    if (context.getPlayer() != null)
                        context.getItemInHand().hurtAndBreak(1, context.getPlayer(), context.getHand());
                });
            }
        });
        tapSound = sounds.register("treetap", () -> SoundEvent.createVariableRangeEvent(id("treetap")));
        features.register("rubber_tree", () -> RubberFeature.CODEC);
        blocks.register();
        items.register();
        sounds.register();
        features.register();
        // Mixed chunks can have a non-forest center and an eligible corner.
        if (!Platform.isNeoForge() && WorldRules.Grove.settings().enabled())
            BiomeModifications.addProperties(ctx -> ctx.hasTag(BiomeTags.IS_OVERWORLD),
                    (ctx, props) -> props.getGenerationProperties().addFeature(GenerationStep.Decoration.VEGETAL_DECORATION,
                            ResourceKey.create(Registries.PLACED_FEATURE, id("rubber_trees"))));
    }

    // NeoForge wraps the outer snapshot operation. Direct calls and Fabric complete in the same scope as Item.useOn.
    private static final ThreadLocal<TapAttempt> ACTIVE_TAP = new ThreadLocal<>();
    private static final class TapAttempt {
        final UseOnContext context;
        final BiPredicate<BlockState,BlockState> publish;
        boolean entered;
        BooleanSupplier commit;
        TapAttempt(UseOnContext context,BiPredicate<BlockState,BlockState> publish) {
            this.context=context;
            this.publish=publish;
        }
    }

    public static InteractionResult withTap(UseOnContext context, Supplier<InteractionResult> use,
                                            BiPredicate<BlockState,BlockState> publish) {
        if (ACTIVE_TAP.get()!=null) return InteractionResult.FAIL;
        var attempt=new TapAttempt(context,publish);
        ACTIVE_TAP.set(attempt);
        try {
            var result=use.get();
            if (result.consumesAction() && attempt.commit!=null && !attempt.commit.getAsBoolean())
                return InteractionResult.FAIL;
            return result;
        } finally {
            ACTIVE_TAP.remove();
        }
    }

    /** Reuse the same single-block snapshot boundary for a hoe. Spend EU and emit drops
     * only once NeoForge has accepted the state and restored the held stack. */
    public static InteractionResult changeOneBlock(UseOnContext context, BlockState from, BlockState to,
                                                    BooleanSupplier finish) {
        var attempt=ACTIVE_TAP.get();
        if (attempt==null) return withTap(context,() -> changeOneBlock(context,from,to,finish),null);
        if (attempt.context!=context || attempt.entered) return InteractionResult.FAIL;
        attempt.entered=true;
        var level=context.getLevel();
        var pos=context.getClickedPos().immutable();
        var player=context.getPlayer();
        var tool=context.getItemInHand();
        if (!(level instanceof ServerLevel server) || player==null || !player.isAlive() || player.isSpectator()
                || tool.isEmpty() || player.getItemInHand(context.getHand())!=tool
                || !server.isLoaded(pos) || server.getBlockState(pos)!=from) return InteractionResult.FAIL;
        var before=tool.copy();
        if (!server.setBlockAndUpdate(pos,to) || attempt.publish!=null && !attempt.publish.test(from,to))
            return InteractionResult.FAIL;
        attempt.commit=() -> {
            if (!server.isLoaded(pos) || server.getBlockState(pos)!=to) return false;
            if (player.isAlive() && !player.isSpectator() && player.level()==server
                    && player.getItemInHand(context.getHand())==tool && ItemStack.matches(before,tool)
                    && finish.getAsBoolean()) return true;
            // Another callback can replace the tool after the soil update. Restore only our
            // unchanged result, without drops. A replacement block belongs to its writer.
            if (server.isLoaded(pos) && server.getBlockState(pos)==to)
                server.setBlock(pos,from,Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
            return false;
        };
        return InteractionResult.SUCCESS;
    }

    public static InteractionResult tap(UseOnContext context, Runnable pay) {
        return tap(context,false,() -> { pay.run(); return true; });
    }

    public static InteractionResult tapElectric(UseOnContext context, BooleanSupplier pay) {
        return tap(context,true,pay);
    }

    private static InteractionResult tap(UseOnContext context, boolean electric, BooleanSupplier pay) {
        var attempt=ACTIVE_TAP.get();
        if (attempt==null) return withTap(context,() -> tap(context,electric,pay),null);
        if (attempt.context!=context || attempt.entered) return InteractionResult.FAIL;
        attempt.entered=true;
        var level=context.getLevel();
        var pos=context.getClickedPos().immutable();
        var player=context.getPlayer();
        var face=context.getClickedFace();
        var tool=context.getItemInHand();
        if (!level.isLoaded(pos)) return InteractionResult.FAIL;
        var state=level.getBlockState(pos);
        if (!state.is(wood.get())) return InteractionResult.PASS;
        if (player==null || player.isSpectator() || !player.isAlive() || !player.isWithinBlockInteractionRange(pos,1)
                || !level.mayInteract(player,pos) || !player.mayUseItemAt(pos,face,tool))
            return InteractionResult.FAIL;
        int hole=state.getValue(RESIN);
        var miss=electric ? InteractionResult.PASS : InteractionResult.FAIL;
        if (hole==RubberTree.PLAIN || face!=state.getValue(HORIZONTAL_FACING)) return miss;
        if (!(level instanceof ServerLevel server)) {
            if (hole==RubberTree.DRY && level.getRandom().nextInt(5)!=0) {
                // A local miss still sends the block packet. Avoid predicting another use with the offhand.
                return context.getHand()==InteractionHand.MAIN_HAND && !player.getOffhandItem().isEmpty()
                        ? InteractionResult.FAIL : miss;
            }
            ic2.port.audio.AudioContent.tapped(player,tapSound.get());
            return InteractionResult.SUCCESS;
        }
        if (player.getItemInHand(context.getHand())!=tool || tool.isEmpty() || server.getBlockState(pos)!=state)
            return InteractionResult.FAIL;
        var before=tool.copy();
        var result=RubberTree.tap(hole,server.getRandom()::nextInt);
        var after=state.setValue(RESIN,result.state());
        if (state!=after) {
            if (!server.setBlock(pos,after,Block.UPDATE_ALL)) return InteractionResult.FAIL;
            if (attempt.publish!=null && !attempt.publish.test(state,after)) return InteractionResult.FAIL;
        }
        if (result.drops()==0) return miss;
        attempt.commit=() -> {
            if (!server.isLoaded(pos) || server.getBlockState(pos)!=after || !player.isAlive()
                    || player.getItemInHand(context.getHand())!=tool || !ItemStack.matches(before,tool) || !pay.getAsBoolean())
                return false;
            var resin=BuiltInRegistries.ITEM.getOptional(id("resin")).orElseThrow();
            for (int i=0;i<result.drops();i++) {
                // Tapping is a tool harvest, independent of breaking blocks and BLOCK_DROPS.
                var item=new ItemEntity(server,pos.getX()+.5+face.getStepX()*.3,pos.getY()+.5,
                        pos.getZ()+.5+face.getStepZ()*.3,new ItemStack(resin));
                var velocity=item.getDeltaMovement();
                // EntityItem used float arithmetic for the launch velocity.
                item.setDeltaMovement((float)(velocity.x * (.2f / .2)),.2f,(float)(velocity.z * (.2f / .2)));
                item.setDefaultPickUpDelay();
                server.addFreshEntity(item);
            }
            return true;
        };
        return InteractionResult.SUCCESS;
    }

    public static final class Wood extends Block {
        public boolean hasResinHole(BlockState state) {
            return state.getValue(RESIN) != RubberTree.PLAIN;
        }

        Wood() {
            super(block("rubber_wood").ignitedByLava().mapColor(MapColor.WOOD).strength(1).randomTicks().sound(net.minecraft.world.level.block.sounds.BlockSoundSets.WOOD));
            registerDefaultState(defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH).setValue(RESIN, 0).setValue(AXIS,Direction.Axis.Y));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(HORIZONTAL_FACING, RESIN, AXIS);
        }
        @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(AXIS,context.getClickedFace().getAxis());
        }
        @Override protected BlockState rotate(BlockState state,Rotation rotation) {
            var result = state.setValue(HORIZONTAL_FACING,rotation.rotate(state.getValue(HORIZONTAL_FACING)));
            var axis = state.getValue(AXIS);
            if (axis == Direction.Axis.Y || rotation==Rotation.NONE || rotation==Rotation.CLOCKWISE_180) return result;
            return result.setValue(AXIS,axis==Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
        }
        @Override protected BlockState mirror(BlockState state,Mirror mirror) {
            return state.setValue(HORIZONTAL_FACING,mirror.mirror(state.getValue(HORIZONTAL_FACING)));
        }
        @Override protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            // The original rolls for every log, including plain wood and wet holes.
            if (random.nextInt(7) == 0 && state.getValue(RESIN) == RubberTree.DRY && level.getBlockState(pos) == state)
                level.setBlock(pos, state.setValue(RESIN, RubberTree.WET), UPDATE_ALL);
        }
    }

    private static final class Leaves extends LeavesBlock {
        private static final int SUPPORT_RADIUS = 4;

        Leaves() {
            super(Optional.empty(), block("rubber_leaves").ignitedByLava().mapColor(MapColor.PLANT).pushReaction(PushReaction.POPPED)
                    .sound(net.minecraft.world.level.block.sounds.BlockSoundSets.GRASS).strength(.2f).noOcclusion().randomTicks());
        }
        @Override protected boolean isRandomlyTicking(BlockState state) {
            return decaying(state);
        }
        @Override protected boolean decaying(BlockState state) {
            return !state.getValue(PERSISTENT) && state.getValue(DISTANCE) > SUPPORT_RADIUS;
        }
        @Override protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            if (level.getBlockState(pos) != state || !decaying(state)) return;
            // Scheduled distance updates can lag behind a newly placed log. Confirm actual support
            // before allowing vanilla to drop anything, and defer at unloaded chunk boundaries.
            if (!level.hasChunksAt(pos.offset(-SUPPORT_RADIUS, 0, -SUPPORT_RADIUS), pos.offset(SUPPORT_RADIUS, 0, SUPPORT_RADIUS))) return;
            var queue = new ArrayDeque<BlockPos>();
            var seen = new HashSet<BlockPos>();
            queue.add(pos.immutable());
            seen.add(queue.element());
            for (int step = 1; step <= SUPPORT_RADIUS && !queue.isEmpty(); step++) {
                for (int remaining = queue.size(); remaining > 0; remaining--) {
                    var current = queue.remove();
                    for (var direction : Direction.values()) {
                        var next = current.relative(direction);
                        if (!seen.add(next)) continue;
                        var distance = getOptionalDistanceAt(level.getBlockState(next));
                        if (distance.isEmpty()) continue;
                        if (distance.getAsInt() == 0) {
                            // Breadth-first traversal found the nearest log. Repair an old
                            // distance even if there is no scheduled shape update left.
                            if (level.getBlockState(pos) == state)
                                level.setBlock(pos, state.setValue(DISTANCE, step), UPDATE_CLIENTS);
                            return;
                        }
                        if (step < SUPPORT_RADIUS) queue.add(next);
                    }
                }
            }
            super.randomTick(state, level, pos, random);
        }
    }

    /** Loader hook for a planted sapling only. A null result vetoes this growth attempt. */
    @FunctionalInterface
    public interface SaplingEvent {
        Holder<Feature> select(ServerLevel level, RandomSource random, BlockPos pos, Holder<Feature> original);
    }
    private static SaplingEvent saplingEvent;
    public static void setSaplingEvent(SaplingEvent event) { saplingEvent = event; }

    private static final class Sapling extends SaplingBlock {
        private static final VoxelShape OUTLINE = Shapes.box(.3f, 0, .3f, .7f, .6f, .7f);

        Sapling() {
            super(new TreeGrower(WeightedList.of(TREE), WeightedList.of(), WeightedList.of(), TREE),
                    block("rubber_sapling").mapColor(MapColor.PLANT).pushReaction(PushReaction.POPPED)
                            .noCollision().randomTicks().instabreak().sound(net.minecraft.world.level.block.sounds.BlockSoundSets.GRASS));
        }
        @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return OUTLINE;
        }
        @Override protected boolean mayPlaceOn(BlockState soil, BlockGetter level, BlockPos pos) {
            return !soil.is(Blocks.MYCELIUM) && super.mayPlaceOn(soil, level, pos);
        }
        @Override public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state, BonemealSource source) {
            // Bypass TreeGrower feature selection. Even a single choice advances the server RNG.
            if (saplingEvent == null || !(level instanceof ServerLevel server)) return true;
            // An early meal listener can change the target. During the later growth event,
            // reject a recursive application before BoneMealItem charges the stack a second time.
            return state.is(this) && server.isLoaded(pos) && server.getBlockState(pos) == state
                    && !growing.contains(new Attempt(server,pos));
        }
        @Override protected void randomTick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random) {
            if (level.getBlockState(pos) != state) return;
            if (!state.canSurvive(level,pos)) {
                level.destroyBlock(pos,true);
            } else if (RubberTree.shouldGrow(level.getMaxLocalRawBrightness(pos.above()),random::nextInt)) {
                advanceTree(level,pos,state,random);
            }
        }
        @Override public boolean isBonemealSuccess(Level level,RandomSource random,BlockPos pos,BlockState state,BonemealSource source) {
            return true;
        }
        // A listener can call advanceTree again, including indirectly via another sapling.
        private record Attempt(ServerLevel level, BlockPos pos) {}
        private final java.util.Set<Attempt> growing = java.util.concurrent.ConcurrentHashMap.newKeySet();

        private static boolean unchanged(ServerLevel level, BlockPos pos, BlockState state) {
            return level.hasChunksAt(pos.offset(-2,0,-2), pos.offset(2,0,2)) && level.getBlockState(pos) == state;
        }

        @Override public void advanceTree(ServerLevel level, BlockPos pos, BlockState state, RandomSource random) {
            if (!state.is(this) || !level.getServer().isSameThread() || !unchanged(level,pos,state)) return;
            if (saplingEvent == null) {
                RubberFeature.grow(level,random::nextInt,pos,Block.UPDATE_ALL);
                return;
            }
            pos = pos.immutable();
            var attempt = new Attempt(level,pos);
            if (!growing.add(attempt)) return;
            try {
                var original = level.registryAccess().lookupOrThrow(Registries.FEATURE).get(TREE).orElse(null);
                var chosen = saplingEvent.select(level,random,pos,original);
                // Listeners may remove or replace the sapling, even with another replaceable block.
                if (chosen == null || !chosen.isBound() || !unchanged(level,pos,state)) return;
                if (chosen == original) RubberFeature.grow(level,random::nextInt,pos,Block.UPDATE_ALL);
                else placeReplacement(level,pos,state,random,chosen.value());
            } finally {
                growing.remove(attempt);
            }
        }

        private static void placeReplacement(ServerLevel level, BlockPos pos, BlockState state, RandomSource random,
                                             Feature replacement) {
            if (!state.canSurvive(level,pos)) return;
            var empty = level.getFluidState(pos).createLegacyBlock();
            // TreeGrower clears the sapling without drops or neighbour updates before calling place.
            int flags = UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE | UPDATE_SUPPRESS_DROPS
                    | UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS | UPDATE_SKIP_ON_PLACE;
            if (!unchanged(level,pos,state) || !level.setBlock(pos,empty,flags)) return;
            boolean placed = false;
            try {
                if (unchanged(level,pos,empty))
                    placed = replacement.place(level,level.getChunkSource().getGenerator(),random,pos);
            } finally {
                // A failed feature may already have written a block. Never erase its changes.
                if (!placed && level.isLoaded(pos) && level.getBlockState(pos) == empty)
                    level.setBlock(pos,state,UPDATE_INVISIBLE | UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS);
            }
        }
    }

    private record RubberFeature(boolean grove) implements Feature {
        private static final WorldRules.Grove SETTINGS = WorldRules.Grove.settings();
        static final MapCodec<RubberFeature> CODEC = com.mojang.serialization.Codec.BOOL.fieldOf("grove")
                .xmap(RubberFeature::new, RubberFeature::grove);
        @Override public MapCodec<RubberFeature> codec() { return CODEC; }
        @Override public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos) {
            if (!grove) return grow(level,random::nextInt,pos,Block.UPDATE_CLIENTS);
            if (!SETTINGS.active(level.getLevel().dimension().identifier().toString())) return false;
            int chunkX=pos.getX()>>4, chunkZ=pos.getZ()>>4;
            var center=new BlockPos(chunkX*16+8,level.getSeaLevel(),chunkZ*16+8);
            int swamps=0, forests=0;
            for (int i=0; i<4; i++) {
                var biome=level.getBiome(center.offset((i&1)*15,0,(i>>1)*15));
                if (biome.is(SWAMPS)) swamps |= 1<<i;
                if (biome.is(FORESTS)) forests |= 1<<i;
            }
            return SETTINGS.populate(level.getSeed(),chunkX,chunkZ,swamps,forests,(x,z,rng) -> {
                var candidate=new BlockPos(x,level.getSeaLevel(),z);
                // WorldGenRubTree searches for the first non-air block. WORLD_SURFACE_WG can still
                // describe terrain before vegetation, planting short trunks under existing canopies.
                var base=level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE,candidate);
                return !pendingSnow(level,generator,base) && grow(level,rng::nextInt,base,Block.UPDATE_CLIENTS);
            });
        }

        private static boolean pendingSnow(WorldGenLevel level, ChunkGenerator generator, BlockPos base) {
            // Forge populated the snow layer before IC2. A 26.4 vegetation feature runs earlier,
            // and the +8 offset can also reach columns in a neighboring, undecorated chunk.
            // Preserve the original failed attempt without placing snow or advancing another chunk.
            if (!level.isInsideBuildHeight(base)) return false;
            var biome=level.getBiome(base);
            if (!biome.value().shouldSnow(level,base)
                    || level.getHeight(Heightmap.Types.MOTION_BLOCKING,base.getX(),base.getZ())!=base.getY()) return false;
            var steps=generator.getBiomeGenerationSettings(biome).features();
            int top=GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal();
            if (steps.size()<=top) return false;
            for (var feature:steps.get(top))
                if (feature.is(MiscOverworldPlacements.FREEZE_TOP_LAYER)) return true;
            return false;
        }

        private static boolean grow(WorldGenLevel level, IntUnaryOperator random, BlockPos base, int flags) {
            if (!sapling.get().defaultBlockState().canSurvive(level, base)) return false;
            if (!level.isInsideBuildHeight(base) || !level.ensureCanWrite(base)) return false;
            var occupant = level.getBlockState(base);
            if (!occupant.isAir() && !occupant.is(sapling.get())
                    && (!occupant.canBeReplaced() || occupant.hasBlockEntity() || !occupant.getFluidState().isEmpty())) return false;
            int room=1;
            while (room<8 && level.isInsideBuildHeight(base.above(room)) && level.isEmptyBlock(base.above(room))) room++;
            var tree = RubberTree.grow(room,random);
            var trunk = tree.sides();
            if (trunk.length == 0) return false;
            var crown = tree.leaves();
            int index = 0;
            for (int h=0; h<trunk.length; h++) {
                var pos = base.above(h);
                // A neighbor notified by the previous layer may have filled the next trunk space.
                if (h > 0 && (!level.ensureCanWrite(pos) || !level.isEmptyBlock(pos))) return true;
                var state = wood.get().defaultBlockState();
                if (trunk[h] > 0) state = state.setValue(RESIN, RubberTree.WET)
                        .setValue(HORIZONTAL_FACING, Direction.from2DDataValue(trunk[h]-1));
                if (!level.setBlock(pos,state,flags)) return h > 0;
                // WorldGenRubTree emits the whorl for this log before the next log.
                int start = index, placed = 0;
                boolean interrupted = false;
                while (index < crown.size() && crown.get(index).y() == h) {
                    var leaf = crown.get(index++);
                    if (addLeaf(level,base,leaf,flags,true)) placed |= leafBit(leaf);
                    else interrupted = true;
                }
                if (interrupted && placed != 0)
                    verifyWhorl(level,base,crown,start,index,placed);
            }
            // The cap can extend beyond a blocked cell. Keep placing it in the original order,
            // but let randomTick verify support above a gap even if no neighbour ever changes.
            boolean connected = true;
            while (index < crown.size())
                connected &= addLeaf(level,base,crown.get(index++),flags,connected);
            return true;
        }

        // A 5x5 layer in six-bit rows. The empty sixth column prevents wrapping at either edge.
        private static int leafBit(RubberTree.Leaf leaf) {
            return 1 << ((leaf.x()+2)*6 + leaf.z()+2);
        }

        private static void verifyWhorl(WorldGenLevel level, BlockPos base, List<RubberTree.Leaf> crown,
                                        int start, int end, int placed) {
            // Each unobstructed leaf has a path of at most three steps to this log. Other trees
            // and longer detours are checked by Leaves.randomTick with the normal support radius.
            int connected = 1 << (2*6 + 2);
            for (int step=0; step<3; step++)
                connected |= placed & ((connected << 1) | (connected >>> 1) | (connected << 6) | (connected >>> 6));
            int pending = placed & ~connected;
            if (pending == 0) return;
            var natural = leaves.get().defaultBlockState();
            for (int i=start; i<end; i++) {
                var leaf = crown.get(i);
                if ((pending & leafBit(leaf)) == 0) continue;
                var pos = base.offset(leaf.x(), leaf.y(), leaf.z());
                // Only change distance on our own still-intact leaf. Never replace an obstacle.
                if (level.ensureCanWrite(pos) && level.getBlockState(pos) == natural.setValue(LeavesBlock.DISTANCE,leaf.distance()))
                    level.setBlock(pos,natural,Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }

        private static boolean addLeaf(WorldGenLevel level, BlockPos base, RubberTree.Leaf leaf, int flags, boolean connected) {
            var pos = base.offset(leaf.x(),leaf.y(),leaf.z());
            if (!level.isInsideBuildHeight(pos) || !level.ensureCanWrite(pos) || !level.isEmptyBlock(pos)) return false;
            var state = leaves.get().defaultBlockState();
            if (connected) state = state.setValue(LeavesBlock.DISTANCE,leaf.distance());
            return level.setBlock(pos,state,flags);
        }
    }

    private RubberContent() {}
}
