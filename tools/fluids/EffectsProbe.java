package ic2test.cells;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;

/** Test mod only. Tick the real tiles with the test world frozen. Validate their queued events
 * through BlockState.triggerEvent and a complete vanilla block-event packet round trip. */
final class EffectsProbe {
    private static final BlockPos P = new BlockPos(8,260,8);
    private final ServerLevel world;
    private final Collection<BlockEventData> pending;
    private final List<BlockPos> placed = new ArrayList<>();
    private int packets;

    @SuppressWarnings("unchecked")
    private EffectsProbe(ServerLevel world) throws ReflectiveOperationException {
        this.world = world;
        var field = ServerLevel.class.getDeclaredField("blockEvents");
        field.setAccessible(true);
        pending = (Collection<BlockEventData>)field.get(world);
    }

    static void verify(ServerLevel world) {
        try {
            var probe = new EffectsProbe(world);
            try {
                probe.light();
                probe.activity();
                probe.macerator();
                probe.reactor();
                probe.matter();
                probe.induction();
                probe.teleport();
                probe.teleporterLinks();
                probe.tesla();
                probe.landings();
                check(probe.packets == 32, "unexpected block event count " + probe.packets);
                System.out.println("IC2_EFFECTS_PACKETS " + probe.packets + " block events, 4 Tesla particles");
            } finally {
                probe.clean();
            }
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError("Effects: " + label);
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath("ic2",name)).orElseThrow(() -> new AssertionError(name));
    }

    private void put(BlockPos pos, Block block) {
        check(world.isEmptyBlock(pos), "occupied fixture " + pos);
        placed.add(pos);
        check(world.setBlock(pos,block.defaultBlockState(),Block.UPDATE_CLIENTS), "place " + block);
    }

    private void clean() {
        for (var pos : placed) {
            if (world.getBlockEntity(pos) instanceof Container inventory) inventory.clearContent();
            world.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
        }
        pending.removeIf(event -> placed.contains(event.pos()));
        placed.clear();
    }

    private void change(BlockPos pos, Consumer<CompoundTag> edit) {
        var tile = world.getBlockEntity(pos);
        var tag = tile.saveCustomOnly(world.registryAccess());
        edit.accept(tag);
        tile.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),tag));
    }

    private void tick(BlockPos pos) {
        TankProbe.tick(world,pos,world.getBlockEntity(pos).getType());
    }

    private void event(BlockPos pos, int id, int data) {
        var state = world.getBlockState(pos);
        var signal = new BlockEventData(pos,state.getBlock(),id,data);
        check(pending.remove(signal), "missing " + signal + " queued " + pending);
        check(state.triggerEvent(world,pos,id,data), "block discarded " + signal);
        var codec = ClientboundBlockEventPacket.STREAM_CODEC;
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(),world.registryAccess());
        try {
            codec.encode(buf,new ClientboundBlockEventPacket(pos,state.getBlock(),id,data));
            var decoded = codec.decode(buf);
            check(decoded.getPos().equals(pos) && decoded.getBlock() == state.getBlock()
                    && decoded.getB0()==id && decoded.getB1()==data && !buf.isReadable(), "event codec " + signal);
            packets++;
        } finally {
            buf.release();
        }
    }

    private void light() {
        for (String name : List.of("generator","macerator","iron_furnace","electric_furnace","coke_kiln",
                "matter_generator","teleporter","nuclear_reactor","luminator_flat")) {
            var state = block(name).defaultBlockState();
            check(state.setValue(LIT,false).getLightEmission()==0 &&
                    state.setValue(LIT,true).getLightEmission()==(name.equals("luminator_flat")?15:0), name+" light");
        }
        check(block("pahoehoe_lava").defaultBlockState().getLightEmission()==10, "lava light");
    }

    private void activity() {
        // The random phase only affects when the first window ends. The watermill
        // rotor and its fuel supply are independent of this delayed sound indicator.
        put(P,block("water_generator"));
        change(P,tag -> tag.putInt("ic2Energy",4));
        ((Container)world.getBlockEntity(P)).setItem(0,new ItemStack(Items.WATER_BUCKET));
        for (int i=0; i<257; i++) tick(P);
        var tag = world.getBlockEntity(P).saveCustomOnly(world.registryAccess());
        check(world.getBlockState(P).getValue(LIT) && tag.getIntOr("ic2Energy",0)==4
                && tag.getIntOr("ic2Fuel",0)==500 && tag.getFloatOr("ic2RotorSpeed",0)==20,
                "watermill indicator while full "+tag);
        change(P,nbt -> nbt.putInt("ic2Fuel",0));
        tick(P);
        check(world.getBlockState(P).getValue(LIT), "watermill stopped its delayed indicator immediately");
        for (int i=0; i<512; i++) tick(P);
        tag = world.getBlockEntity(P).saveCustomOnly(world.registryAccess());
        check(!world.getBlockState(P).getValue(LIT) && tag.getIntOr("ic2Energy",0)==4
                && tag.getIntOr("ic2Fuel",1)==0 && tag.getFloatOr("ic2RotorSpeed",1)==0,
                "watermill off after idle window "+tag);
        clean();
    }

    private void macerator() {
        put(P,block("macerator"));
        change(P,tag -> tag.putInt("ic2Energy",500));
        var inventory = (Container)world.getBlockEntity(P);
        inventory.setItem(0,new ItemStack(Items.RAW_COPPER));
        tick(P);
        event(P,114,0);
        inventory.removeItem(0,1);
        tick(P);
        event(P,114,1);
        clean();
    }

    private void reactor() {
        put(P,block("nuclear_reactor"));
        change(P,tag -> tag.putInt("ic2Heat",3500));
        put(P.east(),block("reactor_chamber"));
        put(P.below(),Blocks.REDSTONE_BLOCK);
        var inventory = (Container)world.getBlockEntity(P);
        inventory.setItem(0,new ItemStack(BuiltInRegistries.ITEM.getOptional(Identifier.parse("ic2:uranium_fuel_rod")).orElseThrow()));
        tick(P);
        event(P,115,3*4+1);
        check(world.getBlockState(P).getValue(LIT), "reactor inactive");
        var core = (ic2.port.reactor.ReactorEntity)inventory;
        check(core.ownsChamber(P.east()) && !core.ownsChamber(P.north()), "connected chamber");
        put(P.east(2),block("nuclear_reactor"));
        reactorBands(core);
        check(!core.ownsChamber(P.east()), "shared chamber");
        check(!world.getBlockState(P).triggerEvent(world,P,116,0), "cross-device marker");
        clean();
    }

    private void reactorBands(ic2.port.reactor.ReactorEntity core) {
        var received = new ArrayList<ClientboundBlockEventPacket>();
        var profile = new GameProfile(UUID.randomUUID(),"ReactorViewer");
        var viewer = new ServerPlayer(world.getServer(),world,profile,ClientInformation.createDefault());
        viewer.connection = new ServerGamePacketListenerImpl(world.getServer(),new Connection(PacketFlow.SERVERBOUND),
                viewer,CommonListenerCookie.createInitial(profile,false)) {
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundBlockEventPacket event) received.add(event);
            }
        };
        var map=world.getChunkSource().chunkMap;
        net.minecraft.server.level.PlayerMap players;
        try {
            var field=net.minecraft.server.level.ChunkMap.class.getDeclaredField("playerMap");
            field.setAccessible(true);
            players=(net.minecraft.server.level.PlayerMap)field.get(map);
        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
        var chunk=net.minecraft.world.level.ChunkPos.containing(P);
        var saved=core.saveWithoutMetadata(world.registryAccess());
        var view=core.getUpdateTag(world.registryAccess());
        players.addPlayer(viewer,false);
        try {
            var state=world.getBlockState(P);
            viewer.setPos(P.getX(),P.getY()-80,P.getZ());
            check(!state.triggerEvent(world,P,120,1),"client correction accepted on server");
            check(state.triggerEvent(world,P,115,2) && received.isEmpty(),"untracked viewer");
            viewer.setChunkTrackingView(net.minecraft.server.level.ChunkTrackingView.of(chunk,8));
            var fresh=P.east(2);
            var freshState=world.getBlockState(fresh);
            var freshCore=world.getBlockEntity(fresh);
            var marker=new CompoundTag();
            marker.putBoolean("ic2ReactorBands",true);
            check(view.equals(marker) && !saved.contains("ic2ReactorBands"),"invalid capability hint "+view);
            viewer.setPos(P.getX(),P.getY()-10,P.getZ());
            for (int code:new int[]{4,4,1,1,2,0,1}) check(freshState.triggerEvent(world,fresh,115,code),"fresh relay");
            check(received.size()==1 && received.getFirst().getPos().equals(fresh)
                    && received.getFirst().getB0()==120 && received.getFirst().getB1()==0,"silent placement hint count");
            received.clear();
            var tag=freshCore.saveWithFullMetadata(world.registryAccess());
            tag.putBoolean("ic2ReactorBands",true); // Pretend a stale disk copy has this client field.
            var restored=net.minecraft.world.level.block.entity.BlockEntity.loadStatic(fresh,freshState,tag,world.registryAccess());
            check(restored instanceof ic2.port.reactor.ReactorEntity,"missing restored reactor");
            restored.setLevel(world);
            check(restored.triggerEvent(115,2) && received.isEmpty()
                    && !restored.saveWithoutMetadata(world.registryAccess()).contains("ic2ReactorBands"),"disk was advertised as new");
            System.out.println("IC2_REACTOR_MARKER_PASS fresh=1 restored=0 updateTag=1 disk=0 firstBand=0");
            // No direct packet inside the sphere after the first hint. 115 is still accepted there.
            double[][] rows={{63.99,0,1},{0,63.99,2},{64,0,3},{80,0,3},{0,64,1},{0,80,2},{0,80,0},{80,0,0}};
            int index=0, edges=0, old=2;
            for (var row:rows) {
                viewer.setPos(P.getX()+row[0],P.getY()-row[1],P.getZ());
                int band=(int)row[2];
                received.clear();
                check(state.triggerEvent(world,P,115,(++index<<2)|band),"reactor event rejected");
                boolean expected=(row[0]+row[1]>=64 && band!=old);
                check(received.size()==(expected?1:0),"reactor relay "+index+" "+received.size());
                for (var message:received) {
                    check(message.getPos().equals(P) && message.getBlock()==state.getBlock()
                            && message.getB0()==120 && message.getB1()==band,"wrong reactor relay");
                    edges++;
                }
                old=band;
            }
            check(edges==4 && saved.equals(core.saveWithoutMetadata(world.registryAccess()))
                    && view.equals(core.getUpdateTag(world.registryAccess())),"persisted band");
            System.out.println("IC2_REACTOR_BANDS_PASS near=0 far=4 repeat=0 untracked=0 persistent=0");
        } finally {
            players.removePlayer(viewer);
        }
    }

    private void matterView(BlockPos pos,int expected) {
        var tile = world.getBlockEntity(pos);
        var saved = tile.saveWithoutMetadata(world.registryAccess());
        var view = tile.getUpdateTag(world.registryAccess());
        var wanted = new CompoundTag();
        wanted.putByte("ic2MatterAudio",(byte)expected);
        check(view.equals(wanted) && !saved.contains("ic2MatterAudio")
                && saved.equals(tile.saveWithoutMetadata(world.registryAccess())), "matter sound view "+view);
    }

    private void matterRefresh(BlockPos pos) {
        var received = new ArrayList<ClientboundBlockEventPacket>();
        var profile = new GameProfile(UUID.randomUUID(),"MatterListener");
        var viewer = new ServerPlayer(world.getServer(),world,profile,ClientInformation.createDefault());
        viewer.connection = new ServerGamePacketListenerImpl(world.getServer(),new Connection(PacketFlow.SERVERBOUND),
                viewer,CommonListenerCookie.createInitial(profile,false)) {
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundBlockEventPacket event) received.add(event);
            }
        };
        world.players().add(viewer);
        try {
            for (double distance : new double[]{63.99,64,90}) {
                viewer.setPos(pos.getX()+distance,pos.getY(),pos.getZ());
                received.clear();
                tick(pos);
                check(pending.stream().noneMatch(e -> e.paramA()==117 && pos.equals(e.pos())), "queued refresh");
                check(received.size()==(distance<64 ? 1 : 0),"matter refresh radius "+distance);
                for (var message:received)
                    check(message.getPos().equals(pos) && message.getBlock()==world.getBlockState(pos).getBlock()
                            && message.getB0()==117 && message.getB1()==2,"amplifier recovery packet");
            }
        } finally {
            world.players().remove(viewer);
        }
    }

    private void matter() {
        // Exercise the scheduled refresh without advancing the disposable server clock.
        var pos = P.above(Math.floorMod(-world.getGameTime() - P.asLong(), 20));
        put(pos,block("matter_generator"));
        change(pos,tag -> { tag.putInt("eu",10); tag.putInt("scrap",1); tag.putByte("ic2MatterAudio",(byte)2); });
        matterView(pos,0); // Client-only input on disk must not alter the server.
        tick(pos);
        event(pos,117,2);
        matterView(pos,2); // Sampled before the scrap was consumed.
        change(pos,tag -> tag.putInt("scrap",1)); // Stable energy, same state, no extra EU.
        matterRefresh(pos);
        change(pos,tag -> tag.putInt("scrap",0));
        tick(pos);
        event(pos,117,1);
        matterView(pos,1);
        put(pos.below(),Blocks.REDSTONE_BLOCK);
        tick(pos);
        event(pos,117,0);
        matterView(pos,0);
        check(!world.getBlockState(pos).triggerEvent(world,pos,117,3), "unknown matter state");
        clean();
        put(P,block("replicator"));
        check(!world.getBlockEntity(P).getUpdateTag(world.registryAccess()).contains("ic2MatterAudio"),"foreign audio tag");
        clean();
        System.out.println("IC2_MATTER_VIEW_PASS states=2,1,0 near=1 boundary=0 far=0 saved=0");
    }

    private void induction() {
        put(P,block("induction_furnace"));
        put(P.below(),Blocks.REDSTONE_BLOCK);
        change(P,tag -> { tag.putInt("eu",100); tag.putInt("heat",300); });
        tick(P);
        check(world.getBlockState(P).getValue(LIT)
                && pending.stream().noneMatch(e -> e.paramA()==118 && P.equals(e.pos())), "silent preheat");
        var inventory = (Container)world.getBlockEntity(P);
        inventory.setItem(0,new ItemStack(Items.RAW_GOLD));
        tick(P);
        event(P,118,1);
        inventory.removeItem(0,1);
        tick(P);
        event(P,118,0);
        clean();

        // Simulate loading mid-recipe exactly on the previous 20-tick status refresh.
        var pos = P.above(Math.floorMod(-world.getGameTime() - P.asLong(), 20));
        put(pos,block("induction_furnace"));
        var slots = (Container)world.getBlockEntity(pos);
        slots.setItem(0,new ItemStack(Items.RAW_GOLD));
        change(pos,tag -> { tag.putInt("eu",100); tag.putInt("heat",300); tag.putInt("progress",100); });
        tick(pos);
        check(world.getBlockState(pos).getValue(LIT)
                && pending.stream().noneMatch(e -> e.paramA()==118 && pos.equals(e.pos())), "induction load replay");
        slots.setItem(2,new ItemStack(Items.RAW_GOLD,2));
        slots.removeItem(0,1);
        tick(pos);
        check(pending.stream().noneMatch(e -> e.paramA()==118 && pos.equals(e.pos())), "induction slot switch");
        slots.setItem(0,new ItemStack(Items.RAW_GOLD));
        change(pos,tag -> tag.putInt("progress",4000));
        tick(pos);
        event(pos,118,1);
        check(slots.getItem(1).is(Items.GOLD_INGOT) && slots.getItem(3).is(Items.GOLD_INGOT)
                && slots.getItem(2).getCount()==1, "consecutive induction outputs");
        change(pos,tag -> tag.putInt("progress",4000));
        tick(pos);
        event(pos,118,0);
        check(slots.getItem(1).getCount()==1 && slots.getItem(3).getCount()==2
                && slots.getItem(2).isEmpty(), "final induction output");
        clean();
    }

    private void teleport() {
        var dest = P.east(5);
        put(P,block("teleporter"));
        put(dest,block("teleporter"));
        put(P.below(),Blocks.REDSTONE_BLOCK);
        put(dest.below(),Blocks.REDSTONE_BLOCK);
        put(P.west(),block("batbox"));
        change(P,tag -> tag.putLong("ic2Target",dest.asLong()));
        change(dest,tag -> tag.putLong("ic2Target",P.asLong()));
        var pig = EntityTypes.PIG.create(world,EntitySpawnReason.COMMAND);
        pig.setPos(P.getX()+.5,P.getY()+1,P.getZ()+.5);
        pig.setNoAi(true);
        check(world.addFreshEntity(pig),"pig");
        try {
            tick(P);
            check(pending.stream().noneMatch(e -> e.paramA()==116 && placed.contains(e.pos())), "unpaid flash");
            change(P.west(),tag -> tag.putInt("ic2Energy",40000));
            tick(P);
            check(pig.blockPosition().equals(dest.above()), "transport");
            event(P,116,32);
            event(dest,116,32|20);
            for (int left=19; left>=0; left--) {
                tick(dest);
                event(dest,116,left);
            }
            check(!world.getBlockState(P).triggerEvent(world,P,116,21), "invalid arrival timer");
        } finally {
            pig.discard();
        }
        clean();
    }

    private void select(ServerPlayer player, BlockPos pos, boolean sneak) {
        var tool = player.getMainHandItem();
        var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0,.5,0),Direction.UP,pos,false);
        player.setPos(Vec3.atCenterOf(pos).add(0,1.5,0));
        player.setShiftKeyDown(sneak);
        var result = sneak ? tool.getItem().useOn(new UseOnContext(player,MAIN_HAND,hit))
                : world.getBlockState(pos).useItemOn(tool,world,player,MAIN_HAND,hit);
        check(result.consumesAction(),"select teleporter "+pos);
    }

    private void linkState(BlockPos pos, BlockPos expected) {
        var tag = world.getBlockEntity(pos).saveCustomOnly(world.registryAccess());
        check(tag.getLong("ic2Target").map(BlockPos::of).equals(java.util.Optional.ofNullable(expected)),
                "saved teleporter link "+pos+" to "+expected);
        check(world.getBlockState(pos).getAnalogOutputSignal(world,pos,Direction.NORTH)==(expected==null?0:15),
                "teleporter comparator "+pos);
    }

    private void teleporterLinks() {
        var a = P.east(4);
        var b = P.west(4);
        for (var pos : List.of(P,a,b)) put(pos,block("teleporter"));
        var user = new CargoIntegrityProbe.Actor(world,"IC2Link");
        var tool = new ItemStack(BuiltInRegistries.ITEM.getOptional(Identifier.parse("ic2:frequency_transmitter")).orElseThrow());
        user.setItemInHand(MAIN_HAND,tool);
        select(user,P,true);
        select(user,P,false);
        linkState(P,null);
        select(user,a,false);
        linkState(P,a);
        linkState(a,P);
        select(user,b,true);
        select(user,a,false);
        linkState(P,b);
        linkState(b,P);
        linkState(a,P);
        tool.getItem().use(world,user,MAIN_HAND);
        check(!tool.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().contains("ic2Target"),"air unlink");
        select(user,P,false);
        world.setBlock(P,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
        put(P,block("tank"));
        var other = P.north(4);
        put(other,block("teleporter"));
        select(user,other,false);
        var data = tool.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        check(!data.contains("ic2Target") && !data.contains("ic2Dimension"),"missing transmitter target");
        linkState(other,null);
        put(a.below(),Blocks.REDSTONE_BLOCK);
        put(b.below(),Blocks.REDSTONE_BLOCK);
        put(b.north(),block("batbox"));
        change(b.north(),tag -> tag.putInt("ic2Energy",40000));
        var pig = EntityTypes.PIG.create(world,EntitySpawnReason.COMMAND);
        pig.setPos(Vec3.atCenterOf(b).add(0,1,0));
        check(world.addFreshEntity(pig),"link probe pig");
        try {
            var far = b.east(1_000_000);
            check(!world.isLoaded(far),"unloaded fixture");
            change(b,tag -> tag.putLong("ic2Target",far.asLong()));
            tick(b);
            check(!world.isLoaded(far) && world.getBlockState(b).getValue(LIT),"unloaded receiver");
            linkState(b,far);
            change(b,tag -> tag.putLong("ic2Target",P.asLong()));
            tick(b);
            linkState(b,null);
            check(!world.getBlockState(b).getValue(LIT) && pig.blockPosition().equals(b.above()),"lost receiver with entity");
            check(world.getBlockEntity(b.north()).saveCustomOnly(world.registryAccess()).getIntOr("ic2Energy",0)==40000,
                    "lost receiver consumed EU");
        } finally {
            pig.discard();
        }
        for (int i=0; i<1024; i++) tick(a);
        linkState(a,null);
        check(!world.getBlockState(a).getValue(LIT),"idle receiver cleanup");
        clean();
        System.out.println("IC2_TELEPORTER_LINKS_PASS");
    }

    private void coilPhases() {
        var tile=world.getBlockEntity(P);
        var state=world.getBlockState(P);
        var phases=new java.util.BitSet(32);
        for (int i=0;i<128;i++) {
            var fresh=tile.getType().create(P,state);
            var saved=fresh.saveCustomOnly(world.registryAccess());
            int phase=saved.getIntOr("ic2Progress",-1);
            check(phase>=0 && phase<32,"coil initial phase "+phase);
            phases.set(phase);
            saved.remove("ic2Progress");
            fresh.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),saved));
            check(fresh.saveCustomOnly(world.registryAccess()).getIntOr("ic2Progress",-1)==phase,
                    "absent coil phase reset");
        }
        check(phases.cardinality()>1,"all coils started in the same phase");
        for (int phase=0;phase<32;phase++) {
            int legacy=phase+32*10;
            change(P,tag -> { tag.putInt("ic2Energy",32); tag.putInt("ic2Progress",legacy); });
            var prior=tile.saveCustomOnly(world.registryAccess());
            check(prior.getIntOr("ic2Progress",-1)==phase,"old coil phase "+phase);
            var restored=tile.getType().create(P,state);
            restored.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),prior));
            var after=restored.saveCustomOnly(world.registryAccess());
            check(after.getIntOr("ic2Progress",-1)==phase && after.getIntOr("ic2Energy",-1)==32,
                    "reload coil phase "+phase);
            for (int i=1;i<=32-phase;i++) {
                tick(P);
                var ticked=tile.saveCustomOnly(world.registryAccess());
                check(ticked.getIntOr("ic2Progress",-1)==(phase+i)%32 && ticked.getIntOr("ic2Energy",-1)==32-i,
                        "coil payment "+phase+"/"+i);
            }
        }
        change(P,tag -> { tag.putInt("ic2Energy",0); tag.putInt("ic2Progress",31); });
        tick(P);
        check(tile.saveCustomOnly(world.registryAccess()).getIntOr("ic2Progress",-1)==31,"unpaid coil advance");
        change(P,tag -> tag.putInt("ic2Energy",1));
        tick(P);
        var spent=tile.saveCustomOnly(world.registryAccess());
        check(spent.getIntOr("ic2Progress",-1)==0 && spent.getIntOr("ic2Energy",-1)==0,"last EU");
        System.out.println("IC2_TESLA_PHASES_PASS distinct="+phases.cardinality()+" restored=32");
    }

    // Fresh, detached subjects cannot die, leave drops or reuse a previous damage cooldown.
    private static final class FallingPig extends Pig {
        FallingPig(ServerLevel level) {
            super(EntityTypes.PIG,level);
            getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            setHealth(100);
            setNoAi(true);
        }

        void land(BlockState state,double height,double distance,int safe) {
            setPos(P.getX()+.5,P.getY()+height,P.getZ()+.5);
            if (safe!=3) getAttribute(Attributes.SAFE_FALL_DISTANCE).setBaseValue(safe);
            check(getAttributeValue(Attributes.SAFE_FALL_DISTANCE)==safe,"safe distance "+safe);
            fallDistance=distance;
            checkFallDamage(true,state,P);
        }
    }

    private void landings() {
        var received=new ArrayList<ClientboundLevelParticlesPacket>();
        var profile=new GameProfile(UUID.randomUUID(),"LandingObserver");
        var viewer=new ServerPlayer(world.getServer(),world,profile,ClientInformation.createDefault());
        viewer.setPos(P.getX(),P.getY(),P.getZ()+2);
        viewer.connection=new ServerGamePacketListenerImpl(world.getServer(),new Connection(PacketFlow.SERVERBOUND),
                viewer,CommonListenerCookie.createInitial(profile,false)) {
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundLevelParticlesPacket particle && particle.particle().getType()==ParticleTypes.BLOCK)
                    received.add(particle);
            }
        };
        var errors=new ArrayList<String>();
        int cases=0;
        world.players().add(viewer);
        try {
            for (String id:List.of("stone","bronze_pipe_tiny","copper_cable","printed_wall")) {
                put(P,id.equals("stone") ? Blocks.STONE : block(id));
                var state=world.getBlockState(P);
                double height=state.getCollisionShape(world,P).max(Direction.Axis.Y,.5,.5);
                check(height>0 && height<=1,"landing support "+id);
                for (int safe:new int[]{3,5}) {
                    boolean original=safe==3 && !id.equals("stone");
                    boolean full=safe==3 && (id.equals("stone") || id.equals("bronze_pipe_tiny"));
                    for (int half=6;half<=77;half++) {
                        if (!full && half!=6 && half!=7 && half!=8 && half!=9 && half!=10
                                && half!=11 && half!=12 && half!=13 && half!=34 && half!=77) continue;
                        double distance=half*.5;
                        int damage=Math.max(0,(int)Math.floor(distance+1e-6-safe));
                        int power=original ? Math.max(0,(int)Math.ceil((float)distance-3f)) : damage;
                        // 26.4 sends integral powers as 40,50,...,370,375. Legacy float corrections are client-side.
                        int expected=power==0 ? 0 : Math.min(375,30+10*power);
                        received.clear();
                        var pig=new FallingPig(world);
                        try {
                            pig.land(state,height,distance,safe);
                            boolean valid=received.size()==(expected==0 ? 0 : 1);
                            for (var packet:received) {
                                valid &= packet.particle() instanceof BlockParticleOption option && option.getState()==state
                                        && packet.count()==expected && !packet.overrideLimiter() && !packet.alwaysShow()
                                        && packet.randomizationType()==ClientboundLevelParticlesPacket.RandomizationType.DEFAULT
                                        && packet.xDist()==0 && packet.yDist()==0 && packet.zDist()==0
                                        && packet.xMaxSpeed()==.15f && packet.yMaxSpeed()==.15f && packet.zMaxSpeed()==.15f
                                        && packet.x()==pig.getX() && packet.y()==pig.getY() && packet.z()==pig.getZ();
                            }
                            float lost=100-pig.getHealth();
                            String row=id+" safe="+safe+" height="+distance+" expected="+expected+
                                    " packets="+received.stream().map(ClientboundLevelParticlesPacket::count).toList()+
                                    " damage="+lost+"/"+damage+" reset="+(pig.fallDistance==0);
                            System.out.println("IC2_FALL_PACKET "+row);
                            if (!valid || lost!=damage || pig.fallDistance!=0) errors.add(row);
                            cases++;
                        } finally {
                            pig.discard();
                        }
                    }
                }
                clean();
            }
        } finally {
            world.players().remove(viewer);
            clean();
        }
        check(cases==204 && errors.isEmpty(),"landing cases="+cases+" mismatches="+errors.size()+
                " first="+(errors.isEmpty()?"none":errors.getFirst()));
        System.out.println("IC2_FALL_PACKETS_PASS cases="+cases);
    }

    private void tesla() {
        put(P,block("tesla_coil"));
        change(P,tag -> { tag.putInt("ic2Energy",401); tag.putInt("ic2Progress",31); });
        tick(P);
        var idle=world.getBlockEntity(P).saveCustomOnly(world.registryAccess());
        check(idle.getIntOr("ic2Energy",-1)==401 && idle.getIntOr("ic2Progress",-1)==31,"unpowered coil");
        put(P.below(),Blocks.REDSTONE_BLOCK);
        coilPhases();
        var pig = EntityTypes.PIG.create(world,EntitySpawnReason.COMMAND);
        pig.setNoAi(true);
        pig.setPos(P.getX()+1.5,P.getY()+1,P.getZ()+.5);
        check(world.addFreshEntity(pig),"Tesla target");
        try {
            var packets = new ArrayList<ClientboundLevelParticlesPacket>();
            var profile = new GameProfile(UUID.randomUUID(),"EffectObserver");
            var player = new ServerPlayer(world.getServer(),world,profile,ClientInformation.createDefault());
            player.setPos(P.getX(),P.getY(),P.getZ()+2);
            // Observe the actual vanilla server sends. No connection is opened or registered.
            player.connection = new ServerGamePacketListenerImpl(world.getServer(),new Connection(PacketFlow.SERVERBOUND),
                    player,CommonListenerCookie.createInitial(profile,false)) {
                @Override public void send(Packet<?> packet) {
                    if (packet instanceof ClientboundLevelParticlesPacket particle) packets.add(particle);
                }
            };
            Consumer<CompoundTag> prime = tag -> { tag.putInt("ic2Energy",1601); tag.putInt("ic2Progress",31); };
            change(P,prime);
            world.players().add(player);
            try {
                pig.setPermanentlyInvulnerable(true);
                tick(P);
                check(packets.isEmpty(), "spark on failed shock");
                check(world.getBlockEntity(P).saveCustomOnly(world.registryAccess()).getIntOr("ic2Energy",-1)==1600,
                        "failed shock charged damage");
                pig.setPermanentlyInvulnerable(false);
                // The next window must take 32 paid ticks, including a save/load halfway through.
                change(P,tag -> tag.putInt("ic2Energy",1632));
                for (int i=1;i<32;i++) {
                    tick(P);
                    if (i==16) change(P,tag -> {});
                    var data=world.getBlockEntity(P).saveCustomOnly(world.registryAccess());
                    check(packets.isEmpty() && pig.getHealth()==pig.getMaxHealth()
                            && data.getIntOr("ic2Energy",-1)==1632-i && data.getIntOr("ic2Progress",-1)==i,
                            "early shock or unexpected payment at "+i);
                }
                tick(P);
            } finally {
                world.players().remove(player);
            }
            check(world.getBlockEntity(P).saveCustomOnly(world.registryAccess()).getIntOr("ic2Energy",-1)==0,
                    "accepted shock payment");
            check(pig.getHealth()==pig.getMaxHealth()-4 && packets.size()==4,"shock and count "+packets.size());
            for (var packet:packets) {
                check(packet.particle() instanceof DustParticleOptions dust && dust.getColor().z()==1
                        && Math.abs(dust.getColor().x()-.1)<.01 && Math.abs(dust.getColor().y()-.1)<.01
                        && packet.overrideLimiter() && packet.count()==1 && Math.abs(packet.x()-pig.getX())<=.5
                        && Math.abs(packet.y()-pig.getY())<=1 && Math.abs(packet.z()-pig.getZ())<=.5,"spark "+packet);
            }
        } finally {
            pig.discard();
        }
        clean();
    }
}
