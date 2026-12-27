package ic2probe;

import ic2.port.fluids.NativeCells;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static ic2probe.UXProbe.commands;
import static net.minecraft.world.InteractionHand.MAIN_HAND;

/** Packet-level world transfers in UXProbe's disposable, single-player IC2Review profile. */
final class CellSoundSurvey {
    private static final BlockPos SITE=new BlockPos(8,78,8);
    private static final boolean BASELINE=Boolean.getBoolean("ic2.cellSoundsBaseline");
    private static final String EMPTY="ic2:fluid_cell", BUCKET="minecraft:bucket";
    private enum Action { FILL, POUR, FLOW_DENIED, SHEET, SHEET_DENIED, BUCKET_FILL, BUCKET_POUR, PARTIAL_DENIED }
    private record Case(boolean lava,Action action) {
        String liquid() { return lava?"lava":"water"; }
        boolean sheet() { return action==Action.SHEET || action==Action.SHEET_DENIED; }
        boolean bucket() { return action==Action.BUCKET_FILL || action==Action.BUCKET_POUR; }
        boolean fill() { return action==Action.FILL || action==Action.BUCKET_FILL; }
        boolean continued() { return action==Action.POUR || action==Action.BUCKET_POUR; }
        boolean denied() { return action==Action.FLOW_DENIED || action==Action.SHEET_DENIED || action==Action.PARTIAL_DENIED; }
        int flow() { return lava?2:1; }
        String id(boolean after) {
            if (sheet()) return "ic2:"+liquid()+"_sheet";
            if (action==Action.PARTIAL_DENIED) return "ic2:partial_water_cell";
            boolean full=after?fill():continued();
            if (bucket()) return full?"minecraft:"+liquid()+"_bucket":BUCKET;
            return full?"ic2:"+liquid()+"_cell":EMPTY;
        }
        int count(boolean after) { return sheet() && !(after && action==Action.SHEET)?2:1; }
        int level(boolean after) {
            if (action==Action.FLOW_DENIED) return flow();
            return (after?continued() || action==Action.SHEET:fill())?0:-1;
        }
        String expected() {
            if (denied()) return "";
            if (sheet() && !BASELINE) return "minecraft:block.stone.place";
            if (!bucket() && !BASELINE) return "";
            return "minecraft:item.bucket."+(fill()?"fill":"empty")+(lava?"_lava":"");
        }
        void setup(Minecraft mc) {
            if (continued()) return; // Reuse the same filled shell, player and now-empty well.
            var init=new ArrayList<>(List.of("clear @a","gamemode "+(action==Action.SHEET_DENIED?"adventure":"survival")+" @a",
                    "fill 6 78 7 9 78 9 smooth_stone","setblock 8 78 8 air","tp @a 8.5 79 9.5 180 69"));
            if (action==Action.FLOW_DENIED) init.add("setblock 7 78 8 minecraft:"+liquid());
            if (level(false)>=0) init.add("setblock 8 78 8 minecraft:"+liquid()+"[level="+level(false)+"]");
            String data=bucket()||sheet()?"":"[custom_data={serial:19"+(action==Action.PARTIAL_DENIED?",ic2CropMb:377":"")+"}]";
            init.add("item replace entity @a weapon.mainhand with "+id(false)+data+" "+count(false));
            commands(mc,init.toArray(String[]::new));
        }

        boolean matches(Player player,boolean after) {
            if (player==null || !player.isAlive() || player.gameMode()!=(action==Action.SHEET_DENIED?GameType.ADVENTURE:GameType.SURVIVAL))
                return false;
            var world=player.level();
            if (!world.isLoaded(SITE) || !world.getBlockState(SITE.below()).is(Blocks.SMOOTH_STONE)
                    || !world.isEmptyBlock(SITE.above())) return false;
            var state=world.getBlockState(SITE);
            int level=level(after);
            if (level<0) {
                if (!state.isAir()) return false;
            } else if (!state.is(lava?Blocks.LAVA:Blocks.WATER) || state.getValue(LiquidBlock.LEVEL)!=level ||
                    state.getFluidState().isSource()!=(level==0) || state.getFluidState().getAmount()!=8-level) return false;
            if (action==Action.FLOW_DENIED && !world.getFluidState(SITE.west()).isSourceOfType(lava?Fluids.LAVA:Fluids.WATER))
                return false;
            var hand=player.getMainHandItem();
            if (!BuiltInRegistries.ITEM.getKey(hand.getItem()).toString().equals(id(after)) || hand.getCount()!=count(after)
                    || !player.getOffhandItem().isEmpty()) return false;
            int total=0;
            for (var item:player.getInventory().getNonEquipmentItems()) total+=item.getCount();
            if (total!=count(after)) return false;
            if (!bucket() && !sheet()) {
                var cell=NativeCells.resolve().read(hand);
                int mb=action==Action.PARTIAL_DENIED?377:id(after).equals(EMPTY)?0:1000;
                if (cell==null || cell.amount()!=mb || mb>0 && cell.fluid()!=(lava?Fluids.LAVA:Fluids.WATER)
                        || hand.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getIntOr("serial",0)!=19) return false;
            }
            return world.getEntitiesOfClass(ItemEntity.class,new AABB(SITE).inflate(2)).isEmpty();
        }
    }

    // getPitch() and getVolume() include a randomly selected vanilla sound variant.
    // The IC2 contract is the original request, before applying that variant.
    private static float requested(Object voice, String field) {
        try {
            var f=net.minecraft.client.resources.sounds.AbstractSoundInstance.class.getDeclaredField(field);
            f.setAccessible(true);
            return f.getFloat(voice);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
    private record Cue(String id,SoundSource source,BlockPos pos,float gain,float pitch,float resolvedPitch) {}
    private final List<Cue> heard=new ArrayList<>();
    private final SoundEventListener listener=(voice,event,range,loaded)->{
        String id=voice.getIdentifier().toString();
        var pos=BlockPos.containing(voice.getX(),voice.getY(),voice.getZ());
        if (id.startsWith("minecraft:item.bucket.") || id.equals("minecraft:block.stone.place")
                || pos.equals(SITE) && id.startsWith("ic2:"))
            heard.add(new Cue(id,voice.getSource(),pos,requested(voice,"volume"),requested(voice,"pitch"),voice.getPitch()));
    };
    private final List<Case> tests=new ArrayList<>();
    private final List<String> failures=new ArrayList<>();
    private int index,step,wait,delay,sounds;
    private boolean listening;
    private CompletableFuture<Boolean> confirmed;

    CellSoundSurvey() {
        for (boolean lava:new boolean[]{false,true}) for (Action action:Action.values())
            if (!lava || action!=Action.PARTIAL_DENIED) tests.add(new Case(lava,action));
    }
    private void stop(Minecraft mc) {
        if (listening) mc.getSoundManager().removeListener(listener);
        listening=false;
    }
    private void verify(Case c) {
        String expected=c.expected();
        boolean ok=expected.isEmpty()?heard.isEmpty():heard.size()==1;
        if (ok && !expected.isEmpty()) {
            var cue=heard.getFirst();
            boolean playerFill=c.action==Action.BUCKET_FILL;
            ok=cue.id.equals(expected) && (playerFill ? cue.source==SoundSource.PLAYERS : cue.source==SoundSource.BLOCKS && cue.pos.equals(SITE))
                    && Math.abs(cue.gain-1)<1e-5 && Math.abs(cue.pitch-(c.sheet()&&!BASELINE?.8f:1f))<1e-5;
        }
        String info=c.liquid()+" "+c.action+" hand="+c.id(true)+"*"+c.count(true)+" level="+c.level(true)+
                " expected="+(expected.isEmpty()?"silent":expected)+" heard="+heard;
        System.out.println("IC2_CELL_SOUND "+info+" ok="+ok);
        sounds+=heard.size();
        if (!ok) failures.add(info);
    }

    boolean tick(Minecraft mc) throws Exception {
        try { return advance(mc); }
        catch (Exception | Error failure) { stop(mc); throw failure; }
    }

    private boolean advance(Minecraft mc) {
        Case c=tests.get(index);
        if (++wait>180) throw new IllegalStateException("Cell sounds "+c+" step="+step+" hand="+mc.player.getMainHandItem()
                +" site="+mc.level.getBlockState(SITE)+" ray="+mc.player.pick(4.5,1,false)+" heard="+heard);
        switch (step) {
            case 0 -> {
                commands(mc,"time set noon","weather clear","fill 6 79 7 10 84 11 air","fill 6 77 7 10 77 11 smooth_stone");
            }
            case 1 -> {
                c.setup(mc);
                delay=c.continued()?2:7;
            }
            case 2 -> {
                if (delay-->0 || !c.matches(mc.player,false)) return false;
                if (!(mc.player.pick(4.5,1,false) instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK
                        || !hit.getBlockPos().equals(SITE.below()) || hit.getDirection()!=Direction.UP) return false;
                heard.clear();
                mc.getSoundManager().addListener(listener);
                listening=true;
                if (c.sheet()) mc.gameMode.useItemOn(mc.player,MAIN_HAND,hit);
                else mc.gameMode.useItem(mc.player,MAIN_HAND);
                delay=10;
            }
            case 3 -> {
                if (delay-->0 || !c.matches(mc.player,true)) return false;
                var server=mc.getSingleplayerServer();
                var uuid=mc.player.getUUID();
                confirmed=server.submit(()->c.matches(server.getPlayerList().getPlayer(uuid),true));
            }
            case 4 -> {
                if (!confirmed.isDone()) return false;
                stop(mc);
                if (!confirmed.join() || !c.matches(mc.player,true))
                    throw new IllegalStateException("Unsynchronized transfer "+c);
                verify(c);
                if (++index<tests.size()) { step=1; wait=0; return false; }
                commands(mc,"gamemode survival @a");
                System.out.println("IC2_CELL_SOUND_SUMMARY baseline="+BASELINE+" actions="+tests.size()+" sounds="+sounds+" failures="+failures.size());
                if (!failures.isEmpty()) throw new IllegalStateException("Cell sounds: "+failures.getFirst());
                return true;
            }
            default -> throw new IllegalStateException();
        }
        wait=0;
        step++;
        return false;
    }
}
