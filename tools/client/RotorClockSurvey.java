package ic2probe;

import ic2.port.rotors.Rotor;
import ic2.port.rotors.RotorMotion;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/** Drive the registered renderer on detached client blocks. Never place machines or advance a server tick. */
final class RotorClockSurvey {
    private record Sample(String id, RotorMotion motion, float multiplier) {
        float change(long elapsed) {
            if (motion.speed()==0) return 0;
            if (motion.diameter()==2) return elapsed*.4f*multiplier;
            if (id.startsWith("water_")) return elapsed*multiplier*.1f;
            return elapsed*multiplier;
        }
    }
    private record Frame(BlockEntity tile,Sample sample,Object clock,long tick,float angle) {}
    private static Sample kinetic(String name,Rotor.Flow flow,float speed,float multiplier) {
        return new Sample(name,new RotorMotion(Rotor.IRON,Rotor.IRON.diameter(flow),100,321,speed),multiplier);
    }
    private static final List<Sample> SAMPLES=List.of(
            new Sample("wind_generator",RotorMotion.mill(100,321,20),1),
            new Sample("water_generator",RotorMotion.mill(100,321,4),.2f),
            new Sample("water_generator",RotorMotion.mill(100,321,0),0),
            kinetic("wind_kinetic_generator",Rotor.Flow.WIND,25,.5f),
            kinetic("water_kinetic_generator",Rotor.Flow.OCEAN,5,1),
            kinetic("water_kinetic_generator",Rotor.Flow.RIVER,-2.5f,-.5f));
    private final List<Frame> frames=new ArrayList<>();
    private CompletableFuture<Void> reload;
    private int stage,wait;

    private static Object read(Object object,String key) throws Exception {
        var field=object.getClass().getDeclaredField(key);
        field.setAccessible(true);
        return field.get(object);
    }
    private static void set(BlockEntity tile,RotorMotion motion) throws Exception {
        var field=tile.getClass().getDeclaredField("motion");
        field.setAccessible(true);
        field.set(tile,motion);
    }
    private static void require(boolean passed,String message) {
        if (!passed) throw new IllegalStateException(message);
    }
    private static BlockEntity create(Minecraft mc,Sample sample) throws Exception {
        var block=BuiltInRegistries.BLOCK.getValue(Identifier.parse("ic2:"+sample.id));
        var tile=((EntityBlock)block).newBlockEntity(mc.player.blockPosition(),block.defaultBlockState());
        tile.setLevel(mc.level);
        set(tile,sample.motion);
        return tile;
    }

    private static Frame measure(Minecraft mc,BlockEntity tile,Sample sample,Frame previous) throws Exception {
        var renderer=mc.getBlockEntityRenderDispatcher().getRenderer(tile);
        require(renderer!=null,"Missing renderer "+sample.id);
        var state=renderer.createRenderState();
        renderer.extractRenderState(tile,state,.5f,Vec3.ZERO,null);
        var clocks=(Map<?,?>)read(renderer,"CLOCKS");
        Object clock=clocks.get(tile);
        require(clock!=null && (previous==null || clock==previous.clock),"Unexpected clock "+sample);
        if (sample.motion.rotor()==null) {
            require(read(state,"rotor")==null,"Empty rotor still visible");
            return previous;
        }
        long tick=(long)read(clock,"previousMillis");
        float angle=(float)read(state,"angle");
        long elapsed=previous==null?(long)read(clock,"firstWallMillis"):tick-previous.tick;
        float expected=((previous==null?0:previous.angle)+sample.change(elapsed))%360f;
        require(angle==expected && read(state,"rotor")==sample.motion.rotor()
                && (int)read(state,"diameter")==sample.motion.diameter(),
                "Wrong phase "+sample+" "+angle+" expected "+expected);
        require(read(tile,"motion")==sample.motion,"Renderer changed movement data");
        System.out.println("IC2_ROTOR_FRAME "+sample.id+" first="+(previous==null)
                +" elapsed="+elapsed+" angle="+angle+" speed="+sample.motion.speed());
        return new Frame(tile,sample,clock,tick,angle);
    }

    private static void receive(Minecraft mc,BlockEntity tile,net.minecraft.nbt.CompoundTag tag,float expected) {
        tile.loadCustomOnly(net.minecraft.world.level.storage.TagValueInput.create(
                net.minecraft.util.ProblemReporter.DISCARDING,mc.level.registryAccess(),tag));
        var display=tile.getUpdateTag(mc.level.registryAccess());
        require(display.getFloatOr("rotorRate",0)==expected && display.contains("rotorRate")==(expected!=0),
                "Rate survived invalid or missing update "+tag+" -> "+display);
    }

    private static void exactRates(Minecraft mc) throws Exception {
        for (boolean water:new boolean[]{false,true}) {
            float low=water?-.96f:Math.nextDown(.33f);
            float high=water?Math.nextUp(low):.33f;
            float scale=water?5f:50f;
            require(low*scale==high*scale,"Test rates no longer have equal display speeds");
            for (float rate:new float[]{low,high}) {
                var sample=kinetic(water?"water_kinetic_generator":"wind_kinetic_generator",
                        water?Rotor.Flow.OCEAN:Rotor.Flow.WIND,rate*scale,rate);
                var tile=create(mc,sample);
                var tag=tile.getUpdateTag(mc.level.registryAccess());
                tag.putFloat("rotorRate",rate);
                receive(mc,tile,tag,rate);
                var current=new Sample(sample.id,(RotorMotion)read(tile,"motion"),rate);
                var frame=measure(mc,tile,current,null);
                float changed=rate==low?high:low;
                tag.putFloat("rotorRate",changed);
                receive(mc,tile,tag,changed);
                measure(mc,tile,new Sample(sample.id,(RotorMotion)read(tile,"motion"),changed),frame);
                tag.remove("rotorRate");
                receive(mc,tile,tag,0);
                for (float invalid:new float[]{Float.NaN,Float.NEGATIVE_INFINITY,-rate,3f}) {
                    tag.putFloat("rotorRate",rate);
                    receive(mc,tile,tag,rate);
                    tag.putFloat("rotorRate",invalid);
                    receive(mc,tile,tag,0);
                }
                tag.putFloat("rotorRate",rate);
                tag.putString("rotorView","");
                receive(mc,tile,tag,0);
            }
        }
        System.out.println("IC2_ROTOR_RATE_PASS pairs=2 frames=8");
    }

    boolean advance(Minecraft mc) throws Exception {
        require(++wait<2000,"Rotor resource reload timeout");
        if (stage==0) {
            exactRates(mc);
            for (var sample:SAMPLES) frames.add(measure(mc,create(mc,sample),sample,null));
            stage++;
            return false;
        }
        if (stage==1) {
            for (int i=0;i<frames.size();i++) {
                var old=frames.get(i);
                frames.set(i,measure(mc,old.tile,old.sample,old));
            }
            reload=mc.reloadResourcePacks();
            stage++;
            return false;
        }
        if (!reload.isDone() || mc.gui.overlay()!=null) return false;
        reload.join();
        for (var old:frames) {
            var current=measure(mc,old.tile,old.sample,old);
            if (old.sample.motion.diameter()!=2) {
                set(old.tile,RotorMotion.EMPTY);
                measure(mc,old.tile,new Sample(old.sample.id,RotorMotion.EMPTY,0),current);
                set(old.tile,old.sample.motion);
                measure(mc,old.tile,old.sample,current);
            }
            var other=measure(mc,create(mc,old.sample),old.sample,null);
            require(other.clock!=old.clock,"Clock leaked across replacement "+old.sample.id);
        }
        System.out.println("IC2_ROTOR_CLOCK_PASS samples="+frames.size()+" reload=1 replacement=6 reinsert=3");
        return true;
    }
}
