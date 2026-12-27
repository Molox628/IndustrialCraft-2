package ic2probe;

import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static ic2probe.UXProbe.commands;
import static net.minecraft.world.InteractionHand.MAIN_HAND;

/** On the isolated IC2Review client predict a dry miss while the integrated server has a wet hole. */
final class TapSurvey {
    private static final BlockPos SITE=new BlockPos(8,79,8);
    private int index,step,delay,timeout,sounds;
    private IntegerProperty hole;
    private boolean listening;
    private final SoundEventListener listener=(voice,event,range,loaded)->{
        if (voice.getIdentifier().toString().equals("ic2:treetap")) sounds++;
    };
    private CompletableFuture<Integer> confirmed;

    private boolean ready(Player player,boolean tapped) {
        if (player==null || !player.isAlive() || player.isCreative() || player.getOffhandItem().isEmpty()!=(index!=2)) return false;
        var stack=player.getMainHandItem();
        var id=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (index==0) return id.equals("ic2:treetap") && stack.getDamageValue()==(tapped?1:0);
        return id.equals("ic2:electric_treetap")
                && stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getIntOr("ic2Charge",0)==(tapped?10:60);
    }

    private void stop(Minecraft mc) {
        if (listening) mc.getSoundManager().removeListener(listener);
        listening=false;
    }

    boolean advance(Minecraft mc) {
        try {
            if (++timeout>180) throw new IllegalStateException("Tap timeout "+index+" step "+step+" "+mc.level.getBlockState(SITE));
            if (delay-->0) return false;
            switch (step) {
                case 0 -> {
                    commands(mc,"gamemode survival @a","clear @a","kill @e[type=item]",
                            "fill 3 78 3 13 84 14 air","fill 3 77 3 13 77 14 smooth_stone","tp @a 8.5 78 11.5 180 0",
                            "setblock 8 79 8 ic2:rubber_wood[facing=south,resin=2]",
                            "item replace entity @a weapon.mainhand with ic2:"+(index==0?"treetap":"electric_treetap[custom_data={ic2Charge:60}]"),
                            "item replace entity @a weapon.offhand with minecraft:"+(index==2?"stick":"air"));
                    delay=10;
                }
                case 1 -> {
                    var state=mc.level.getBlockState(SITE);
                    if (!ready(mc.player,false) || !BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("ic2:rubber_wood")) return false;
                    hole=(IntegerProperty)state.getBlock().getStateDefinition().getProperty("resin");
                    if (state.getValue(hole)!=2) return false;
                    if (!mc.level.setBlock(SITE,state.setValue(hole,1),Block.UPDATE_CLIENTS))
                        throw new IllegalStateException("No local dry prediction");
                    sounds=0;
                    mc.getSoundManager().addListener(listener);
                    listening=true;
                    var hit=new BlockHitResult(Vec3.atCenterOf(SITE).relative(Direction.SOUTH,.5),Direction.SOUTH,SITE,false);
                    mc.level.getRandom().setSeed(2); // first nextInt(5)=3, local miss
                    var result=mc.gameMode.useItemOn(mc.player,MAIN_HAND,hit);
                    if (result!=(index==1?InteractionResult.PASS:InteractionResult.FAIL) || !ready(mc.player,false))
                        throw new IllegalStateException("Tap local prediction "+index+" "+result);
                    delay=14;
                }
                case 2 -> {
                    if (!ready(mc.player,true)) return false;
                    var server=mc.getSingleplayerServer();
                    var uuid=mc.player.getUUID();
                    confirmed=server.submit(()->{
                        var player=server.getPlayerList().getPlayer(uuid);
                        if (!ready(player,true)) return -1;
                        var world=server.overworld();
                        int count=0;
                        for (var stack:player.getInventory().getNonEquipmentItems())
                            if (BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals("ic2:resin")) count+=stack.getCount();
                        for (var d:world.getEntitiesOfClass(ItemEntity.class,new AABB(SITE).inflate(5)))
                            if (BuiltInRegistries.ITEM.getKey(d.getItem().getItem()).toString().equals("ic2:resin")) count+=d.getItem().getCount();
                        return count;
                    });
                }
                case 3 -> {
                    if (!confirmed.isDone()) return false;
                    stop(mc);
                    int n=confirmed.join();
                    System.out.println("IC2_TAP_PACKET case="+index+" drops="+n+" sounds="+sounds);
                    if (n<1 || n>3 || sounds!=0 || !ready(mc.player,true))
                        throw new IllegalStateException("Tap packet, charge, sound or drops "+index);
                    if (++index==3) return true;
                    step=-1;
                }
                default -> throw new IllegalStateException("Tap step "+step);
            }
            step++;
            timeout=0;
            return false;
        } catch (RuntimeException | Error failure) {
            stop(mc);
            throw failure;
        }
    }
}
