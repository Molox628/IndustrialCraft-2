package ic2test.cells;

import com.mojang.authlib.GameProfile;
import ic2.port.energy.WireEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import ic2.port.materials.Radiation;

/** Run only from VehiclesProbe on its empty, disposable test site. Record actual sound packets. */
final class RowingProbe {
    // NeoForge exposes a read-only view. Work only on the backing list of
    // this empty disposable server, restoring it before the command returns.
    @SuppressWarnings("unchecked")
    private static List<ServerPlayer> audience(Class<?> owner,Object list) {
        try {
            var field=owner.getDeclaredField("players");
            field.setAccessible(true);
            return (List<ServerPlayer>)field.get(list);
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
    }

    private static ServerPlayer listener(ServerLevel level, BlockPos site, String name, List<ClientboundSoundPacket> packets) {
        return listener(level,site,name,packets,null);
    }

    private static ServerPlayer listener(ServerLevel level,BlockPos site,String name,List<ClientboundSoundPacket> packets,
                                         List<ClientboundLevelParticlesPacket> particles) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var player = new ServerPlayer(level.getServer(),level,profile,ClientInformation.createDefault());
        player.setPos(site.getX()+.5,site.getY(),site.getZ()+.5);
        player.connection = new ServerGamePacketListenerImpl(level.getServer(),new Connection(PacketFlow.SERVERBOUND),
                player,CommonListenerCookie.createInitial(profile,false)) {
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundSoundPacket sound) packets.add(sound);
                if (particles!=null && packet instanceof ClientboundLevelParticlesPacket effect) particles.add(effect);
            }
        };
        return player;
    }

    static void verify(ServerLevel level, BlockPos site) {
        melt(level,site);
        var packets = new ArrayList<ClientboundSoundPacket>();
        var nearby = new ArrayList<ClientboundSoundPacket>();
        var rider = listener(level,site,"PaddleTester",packets);
        var observer = listener(level,site.east(3),"PaddleNeighbor",nearby);
        // One synchronous server command. The observer never joins the level or opens a connection.
        var audience = audience(PlayerList.class,level.getServer().getPlayerList());
        if (!audience.isEmpty()) throw new AssertionError("Expected an isolated server");
        audience.addAll(List.of(rider,observer));
        try {
            if (level.getServer().isDedicatedServer()) {
                remote(level,rider,packets,nearby);
                food(level,site,nearby);
                lateHoe(level,site.below(),rider,packets,nearby);
                hoe(level,site.below(),rider,packets,nearby);
            }
            level.setBlockAndUpdate(site.below(),Blocks.WATER.defaultBlockState());
            for (String id : List.of("ic2:rubber_boat","ic2:carbon_boat","ic2:electric_boat","minecraft:oak_boat")) {
                var type = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse(id)).orElseThrow();
                var boat = (AbstractBoat)type.create(level,EntitySpawnReason.COMMAND);
                boat.setPos(site.getX()+.5,site.getY()-.15,site.getZ()+.5);
                try {
                    if (!rider.startRiding(boat)) throw new AssertionError(id + " mount");
                    exercise(id,boat,packets,nearby);
                } finally {
                    rider.stopRiding();
                    boat.discard();
                }
            }
        } finally {
            audience.remove(observer);
            audience.remove(rider);
            level.setBlockAndUpdate(site.below(),Blocks.AIR.defaultBlockState());
        }
    }

    private static void remote(ServerLevel level,ServerPlayer actor,List<ClientboundSoundPacket> packets,
                               List<ClientboundSoundPacket> nearby) {
        var hand=net.minecraft.world.InteractionHand.MAIN_HAND;
        var id=Identifier.parse("ic2:tools/dynamiteomote");
        // Positive control. A plain Player would miss the former server-only hand packet.
        ic2.port.audio.AudioContent.hand(actor,"Tools/dynamiteomote.ogg");
        if (packets.size()!=1 || !packets.getFirst().getSound().value().location().equals(id) || !nearby.isEmpty())
            throw new AssertionError("Remote control packet not captured");
        packets.clear();
        var item=BuiltInRegistries.ITEM.getOptional(Identifier.parse("ic2:remote")).orElseThrow();
        var stack=new net.minecraft.world.item.ItemStack(item);
        actor.setItemInHand(hand,stack);
        try {
            for (int i=0;i<2;++i) {
                if (!stack.use(level,actor,hand).consumesAction() || stack.getCount()!=1)
                    throw new AssertionError("Remote use "+i);
            }
            if (!packets.isEmpty() || !nearby.isEmpty())
                throw new AssertionError("Dedicated remote sounds "+packets.size()+" nearby "+nearby.size());
        } finally {
            actor.setItemInHand(hand,net.minecraft.world.item.ItemStack.EMPTY);
        }
        System.out.println("IC2_REMOTE_DEDICATED_PASS control=1 uses=2 actor=0 neighbor=0");
    }

    // Direct Item.useOn avoids re-entering the NeoForge ItemStack wrapper. Inject a callback
    // after the world change, before withTap commits the cost, sound and any hanging roots.
    private static void lateHoe(ServerLevel level,BlockPos pos,ServerPlayer actor,
                                List<ClientboundSoundPacket> packets,List<ClientboundSoundPacket> nearby) {
        if (!level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())) throw new AssertionError("Late hoe plot occupied");
        var hand=InteractionHand.MAIN_HAND;
        var held=actor.getItemInHand(hand);
        var chest=actor.getItemBySlot(EquipmentSlot.CHEST);
        var creative=actor.getAbilities().instabuild;
        var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),
                net.minecraft.core.Direction.UP,pos,false);
        var area=new net.minecraft.world.phys.AABB(pos).inflate(3);
        try {
            actor.getAbilities().instabuild=false;
            for (var soil:List.of(Blocks.COARSE_DIRT,Blocks.PODZOL,Blocks.ROOTED_DIRT)) for (boolean replace:List.of(false,true)) {
                var tool=new ItemStack(BuiltInRegistries.ITEM.getOptional(Identifier.parse("ic2:electric_hoe")).orElseThrow());
                var pack=new ItemStack(BuiltInRegistries.ITEM.getOptional(Identifier.parse("ic2:batpack")).orElseThrow());
                CustomData.update(DataComponents.CUSTOM_DATA,tool,t->t.putInt("ic2Charge",60));
                CustomData.update(DataComponents.CUSTOM_DATA,pack,t->t.putInt("ic2Charge",500));
                var before=tool.copy();
                var battery=pack.copy();
                var other=new ItemStack(net.minecraft.world.item.Items.STICK);
                actor.setItemInHand(hand,tool);
                actor.setItemSlot(EquipmentSlot.CHEST,pack);
                var from=soil.defaultBlockState();
                level.setBlockAndUpdate(pos,from);
                var changed=soil==Blocks.ROOTED_DIRT ? Blocks.DIRT : Blocks.FARMLAND;
                var context=new net.minecraft.world.item.context.UseOnContext(actor,hand,hit);
                var foreign=new net.minecraft.world.level.block.entity.BlockEntity[1];
                packets.clear();
                nearby.clear();
                var result=ic2.port.RubberContent.withTap(context,()->{
                    var action=tool.getItem().useOn(context);
                    if (!action.consumesAction() || !level.getBlockState(pos).is(changed))
                        throw new AssertionError("Missing provisional till "+soil);
                    actor.setItemInHand(hand,other);
                    if (replace) {
                        level.setBlockAndUpdate(pos,Blocks.BARREL.defaultBlockState());
                        foreign[0]=level.getBlockEntity(pos);
                        if (foreign[0]==null) throw new AssertionError("Missing third-party barrel");
                    }
                    return action;
                },null);
                if (result!=net.minecraft.world.InteractionResult.FAIL || actor.getItemInHand(hand)!=other
                        || actor.getItemBySlot(EquipmentSlot.CHEST)!=pack || !ItemStack.matches(tool,before)
                        || !ItemStack.matches(pack,battery) || !packets.isEmpty() || !nearby.isEmpty()
                        || !level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area,
                                e->e.getItem().is(net.minecraft.world.item.Items.HANGING_ROOTS)).isEmpty())
                    throw new AssertionError("Late hoe side effect "+soil+" replace="+replace);
                if (replace ? !level.getBlockState(pos).is(Blocks.BARREL) || level.getBlockEntity(pos)!=foreign[0]
                        || foreign[0].isRemoved() : level.getBlockState(pos)!=from)
                    throw new AssertionError("Late hoe state "+soil+" replace="+replace);
            }
            System.out.println("IC2_HOE_LATE_PASS restored=3 preserved=3 sounds=0 roots=0 euChange=0");
        } finally {
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
            actor.setItemInHand(hand,held);
            actor.setItemSlot(EquipmentSlot.CHEST,chest);
            actor.getAbilities().instabuild=creative;
            packets.clear();
            nearby.clear();
        }
    }

    private static void hoe(ServerLevel level,BlockPos pos,ServerPlayer actor,
                            List<ClientboundSoundPacket> packets,List<ClientboundSoundPacket> nearby) {
        if (!level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())) throw new AssertionError("Hoe plot occupied");
        var hand=InteractionHand.MAIN_HAND;
        var empty=actor.getItemInHand(hand);
        var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),
                net.minecraft.core.Direction.UP,pos,false);
        boolean creative=actor.getAbilities().instabuild;
        try {
            actor.getAbilities().instabuild=false;
            for (var soil:List.of(Blocks.DIRT,Blocks.GRASS_BLOCK,Blocks.MYCELIUM,Blocks.COARSE_DIRT,Blocks.PODZOL,Blocks.DIRT_PATH,Blocks.STONE)) {
                var hoe=new ItemStack(BuiltInRegistries.ITEM.getOptional(Identifier.parse("ic2:electric_hoe")).orElseThrow());
                actor.setItemInHand(hand,hoe);
                level.setBlockAndUpdate(pos,soil.defaultBlockState());
                packets.clear();
                nearby.clear();
                var context=new net.minecraft.world.item.context.UseOnContext(actor,hand,hit);
                if (hoe.useOn(context).consumesAction() || !packets.isEmpty() || !nearby.isEmpty()
                        || !level.getBlockState(pos).is(soil)) throw new AssertionError("Uncharged hoe "+soil);
                CustomData.update(DataComponents.CUSTOM_DATA,hoe,t->t.putInt("ic2Charge",100));
                boolean ok=hoe.useOn(context).consumesAction();
                boolean refused=soil==Blocks.STONE;
                var after=refused?soil:Blocks.FARMLAND;
                if (ok==refused || !level.getBlockState(pos).is(after) || ic2.port.energy.EnergizedItem.charge(hoe)!=(refused?100:50))
                    throw new AssertionError("Hoe effect or EU "+soil);
                boolean legacy=soil==Blocks.DIRT || soil==Blocks.GRASS_BLOCK || soil==Blocks.MYCELIUM || soil==Blocks.COARSE_DIRT || soil==Blocks.PODZOL;
                var name=Identifier.parse(legacy?"minecraft:block.gravel.step":"minecraft:item.hoe.till");
                for (var deliveries:List.of(packets,nearby)) {
                    if (deliveries.size()!=(refused?0:1)) throw new AssertionError("Hoe packet count "+soil+" "+deliveries);
                    for (var p:deliveries)
                        if (!p.getSound().value().location().equals(name) || p.getSource()!=net.minecraft.sounds.SoundSource.BLOCKS
                                || p.getVolume()!=1 || p.getPitch()!=(legacy?.8f:1f)
                                || p.getX()!=pos.getX()+.5 || p.getY()!=pos.getY()+.5 || p.getZ()!=pos.getZ()+.5)
                            throw new AssertionError("Hoe packet parameters "+soil+" "+p);
                }
            }
            System.out.println("IC2_HOE_SOUND_PASS gravel=5 till=1 empty=0 stone=0 listeners=2 eu=50");
        } finally {
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
            actor.setItemInHand(hand,empty);
            actor.getAbilities().instabuild=creative;
            packets.clear();
            nearby.clear();
        }
    }

    private static ItemStack foodItem(String name,int count) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(Identifier.parse("ic2:"+name)).orElseThrow(),count);
    }

    private static void food(ServerLevel level,BlockPos site,List<ClientboundSoundPacket> nearby) {
        var packets=new ArrayList<ClientboundSoundPacket>();
        var actor=listener(level,site,"FoodTester",packets);
        actor.getAbilities().instabuild=false;
        var hand=InteractionHand.MAIN_HAND;
        var tin=foodItem("tin_can",1).getItem();
        var can=foodItem("filled_tin_can",2);
        actor.getFoodData().setFoodLevel(20);
        actor.setItemInHand(hand,can);
        if (can.use(level,actor,hand).consumesAction() || can.getCount()!=2) throw new AssertionError("Full stomach");
        actor.getFoodData().setFoodLevel(18);
        if (!can.use(level,actor,hand).consumesAction() || !can.isEmpty()
                || actor.getFoodData().getFoodLevel()!=20 || actor.getInventory().countItem(tin)!=2)
            throw new AssertionError("Manual can consumption");
        var tablets=foodItem("iodine_tablet",2);
        actor.setItemInHand(hand,tablets);
        if (tablets.use(level,actor,hand).consumesAction() || tablets.getCount()!=2) throw new AssertionError("No radiation");
        actor.addEffect(new MobEffectInstance(Radiation.effect(),60,0));
        if (!tablets.use(level,actor,hand).consumesAction() || !tablets.isEmpty()
                || actor.getEffect(Radiation.effect()).getDuration()!=20) throw new AssertionError("Manual tablets");
        actor.removeEffect(Radiation.effect());
        var eat=Identifier.parse("ic2:tools/eat");
        if (packets.stream().anyMatch(p->p.getSound().value().location().equals(eat))
                || nearby.stream().anyMatch(p->p.getSound().value().location().equals(eat)))
            throw new AssertionError("Dedicated manual eating cue");
        packets.clear();
        // Keep the separate equipment path as a positive delivery control.
        var cap=foodItem("quantum_helmet",1);
        CustomData.update(DataComponents.CUSTOM_DATA,cap,tag->tag.putInt("ic2Charge",2000));
        actor.setItemSlot(EquipmentSlot.HEAD,cap);
        actor.setAirSupply(300);
        actor.getFoodData().setFoodLevel(19);
        actor.setItemInHand(hand,foodItem("filled_tin_can",1));
        int before=actor.getInventory().countItem(tin);
        cap.inventoryTick(level,actor,EquipmentSlot.HEAD);
        if (actor.getFoodData().getFoodLevel()!=20 || actor.getInventory().countItem(tin)!=before+1
                || ic2.port.energy.EnergizedItem.charge(cap)!=1000
                || packets.stream().filter(p->p.getSound().value().location().equals(eat)).count()!=1
                || nearby.stream().anyMatch(p->p.getSound().value().location().equals(eat)))
            throw new AssertionError("Quantum feeding regression");
        System.out.println("IC2_FOOD_DEDICATED_PASS can=0 iodine=0 rejected=0 helmet=1 eu=1000");
    }

    static void pointEffects(ServerLevel level, BlockPos site, Runnable tick, String phase) {
        var global=audience(PlayerList.class,level.getServer().getPlayerList());
        var local=audience(ServerLevel.class,level);
        if (!global.isEmpty() || !local.isEmpty()) throw new AssertionError("Expected isolated server");
        var sounds=new ArrayList<ClientboundSoundPacket>();
        var particles=new ArrayList<ClientboundLevelParticlesPacket>();
        var viewer=listener(level,site.south(4),"PointTester",sounds,particles);
        try {
            global.add(viewer);
            local.add(viewer);
            tick.run(); // Last tick of the flight before detonation.
            if (particles.size()!=1 || particles.getFirst().particle()!=ParticleTypes.SMOKE
                    || particles.getFirst().count()!=1 || particles.getFirst().x()!=site.getX()+.5
                    || particles.getFirst().y()!=site.getY()+1. || particles.getFirst().z()!=site.getZ()+.5)
                throw new AssertionError("Missing or misplaced flight smoke");
            var blastId=SoundEvents.GENERIC_EXPLODE.value().location();
            if (sounds.stream().anyMatch(s->s.getSound().value().location().equals(blastId)))
                throw new AssertionError("Premature explosion");
            particles.clear();
            tick.run();
            var matches=sounds.stream().filter(s->s.getSound().value().location().equals(blastId)).toList();
            int blasts=matches.size();
            for (var sound:matches) {
                if (sound.getSource()!=net.minecraft.sounds.SoundSource.BLOCKS || sound.getVolume()!=4f
                        || !(sound.getPitch()>=.55f && sound.getPitch()<=.85f))
                    throw new AssertionError("Unexpected point explosion sound");
            }
            if (!particles.isEmpty() || blasts!=(phase.equals("platform") ? 0 : 1))
                throw new AssertionError("Point effects sounds="+blasts+" packets="+particles.size());
            System.out.println("IC2_POINT_EFFECTS phase="+phase+" blasts="+blasts+" packets=0 smoke=1");
        } finally {
            local.remove(viewer);
            global.remove(viewer);
        }
    }

    private static void melt(ServerLevel level,BlockPos site) {
        var other=site.east();
        var global=audience(PlayerList.class,level.getServer().getPlayerList());
        var local=audience(ServerLevel.class,level);
        if (!global.isEmpty() || !local.isEmpty() || !level.isEmptyBlock(site) || !level.isEmptyBlock(other))
            throw new AssertionError("Expected empty cable site and isolated server");
        var wire=BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:insulated_copper_cable")).orElseThrow();
        var packets=new ArrayList<ClientboundSoundPacket>();
        var smoke=new ArrayList<ClientboundLevelParticlesPacket>();
        var actor=listener(level,site.south(2),"MeltTester",packets,smoke);
        try {
            global.add(actor);
            local.add(actor); // Particle delivery uses ServerLevel, sound delivery uses PlayerList.
            level.setBlockAndUpdate(site,wire.defaultBlockState());
            level.setBlockAndUpdate(other,wire.defaultBlockState());
            if (!(level.getBlockEntity(site) instanceof WireEntity target)
                    || !(level.getBlockEntity(other) instanceof WireEntity neighbor))
                throw new AssertionError("Missing test cables");
            packets.clear();
            smoke.clear();
            level.playSound(null,site,SoundEvents.GENERIC_BURN,net.minecraft.sounds.SoundSource.BLOCKS,.5f,1f);
            if (packets.size()!=1 || packets.getFirst().getSound().value()!=SoundEvents.GENERIC_BURN)
                throw new AssertionError("Melt sound tap disconnected");
            packets.clear();
            for (int pass=1;pass<=2;pass++) {
                target.melt(level);
                if (!target.isRemoved() || !level.isEmptyBlock(site) || level.getBlockEntity(site)!=null
                        || !level.getBlockState(other).is(wire) || level.getBlockEntity(other)!=neighbor || neighbor.isRemoved())
                    throw new AssertionError("Expected exactly one removed cable on call "+pass);
                if (!packets.isEmpty() || smoke.size()!=8)
                    throw new AssertionError("Melt call "+pass+" sounds="+packets.size()+" particles="+smoke.size());
                for (var p:smoke) {
                    if (p.particle()!=ParticleTypes.LARGE_SMOKE || p.count()!=1
                            || !(p.x()>=site.getX() && p.x()<site.getX()+1 && p.z()>=site.getZ() && p.z()<site.getZ()+1)
                            || p.y()!=site.getY()+1.2 || p.xDist()!=0 || p.yDist()!=0 || p.zDist()!=0
                            || p.xMaxSpeed()!=0 || p.yMaxSpeed()!=0 || p.zMaxSpeed()!=0)
                        throw new AssertionError("Unexpected melt smoke "+p);
                }
            }
        } finally {
            local.remove(actor);
            global.remove(actor);
            for (var p:List.of(site,other)) if (level.getBlockState(p).is(wire)) level.removeBlock(p,false);
        }
        if (!global.isEmpty() || !local.isEmpty() || !level.isEmptyBlock(site) || !level.isEmptyBlock(other))
            throw new AssertionError("Melt fixture leaked");
        System.out.println("IC2_MELT_PASS calls=2 removed=1 sounds=0 smoke=8");
    }

    private static void exercise(String id, AbstractBoat boat, List<ClientboundSoundPacket> packets,
                                 List<ClientboundSoundPacket> nearby) {
        boolean vanilla = id.equals("minecraft:oak_boat");
        float[] angle = {0,0};
        var times = new ArrayList<Integer>();
        float[] partials = {0,.25f,.5f,.75f,1};
        for (int tick=1;tick<=403;++tick) {
            // Both, left only, idle, right only and a silent finish.
            boolean left=tick<=365, right=tick<=340 || tick>370;
            boat.setSilent(tick>=390);
            boat.setPaddleState(left,right);
            packets.clear();
            nearby.clear();
            boat.tick();
            if (!packets.equals(nearby)) throw new AssertionError(id+" rider and neighbor differ at "+tick);
            int sounds=0;
            boolean leftSplash=false;
            for (int i=0;i<2;++i) {
                boolean on=i==0 ? left : right;
                float a=angle[i];
                boolean splash = vanilla
                        ? a % (float)(Math.PI*2) <= (float)(Math.PI/4) && (a+.3926991f) % (float)(Math.PI*2) >= (float)(Math.PI/4)
                        : a % (2*Math.PI) <= Math.PI/4 && (a+.4) % (2*Math.PI) >= Math.PI/4;
                if (on && splash && !boat.isSilent()) {
                    if (i==0) leftSplash=true;
                    sounds++;
                }
                angle[i]=!on ? 0 : vanilla ? a+.3926991f : (float)(a+.04);
                for (float partial : partials) {
                    float expected=on ? (float)(angle[i]-(1.0-partial)*.3926991f) : 0;
                    float actual=boat.getRowingTime(i,partial);
                    if (vanilla ? Math.abs(expected-actual)>2e-5 : expected!=actual)
                        throw new AssertionError(id+" angle "+tick+"/"+i+"/"+partial+" "+expected+" vs "+actual);
                }
            }
            int heard=0;
            for (var sound:packets) {
                if (sound.getSound().value()!=SoundEvents.BOAT_PADDLE_WATER) continue;
                if (sound.getVolume()!=1 || sound.getPitch()<.8f || sound.getPitch()>1.2f
                        || sound.getSource()!=boat.getSoundSource())
                    throw new AssertionError(id+" sound mix at "+tick);
                if (!vanilla && sound.getSource()!=net.minecraft.sounds.SoundSource.NEUTRAL)
                    throw new AssertionError(id+" category "+sound.getSource());
                double side=leftSplash && heard==0 ? 1 : -1;
                if (Math.abs(sound.getX()-(boat.getX()+side))>.125
                        || Math.abs(sound.getY()-boat.getY())>.125 || Math.abs(sound.getZ()-boat.getZ())>.125)
                    throw new AssertionError(id+" position "+tick+" "+sound.getX()+" "+sound.getY()+" "+sound.getZ());
                heard++;
                times.add(tick);
            }
            if (heard!=sounds) throw new AssertionError(id+" tick "+tick+" expected "+sounds+" sounds, got "+heard);
        }
        System.out.println("IC2_ROWING_PASS "+id+" ticks=403 samples=4030 sounds="+times.size()+" events="+times);
    }
}
