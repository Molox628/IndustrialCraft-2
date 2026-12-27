package ic2probe;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static ic2probe.UXProbe.commands;

/** Only invoke behind UXProbe's disposable IC2Review world guard. No options are written. */
final class WrenchSoundSurvey {
    private static final BlockPos A = new BlockPos(8,79,12), B = A.east();
    private static final String GENERATOR="ic2:generator", KEY="ic2:wrench_new", AIR="minecraft:air";
    private static final String STONE="minecraft:stone", OLD="ic2:wrench", DRILL="ic2:drill";
    private static final String TOOL="ic2:tools/wrench";
    private final String mode=System.getProperty("ic2.wrenchAudio","on");
    private int step, wait, delay, checks;
    private float gain;

    private record Cue(String id, SoundSource category) {}
    private void capture(Minecraft mc,String label,Cue expected,Runnable action) {
        var requests=new ArrayList<SoundInstance>();
        SoundEventListener listener=(voice,event,range,loaded)->requests.add(voice);
        mc.getSoundManager().addListener(listener);
        try { action.run(); }
        finally { mc.getSoundManager().removeListener(listener); }
        var actual=requests.stream().map(s->new Cue(s.getIdentifier().toString(),s.getSource())).toList();
        if (!actual.equals(expected==null ? List.of() : List.of(expected)))
            throw new IllegalStateException(mode+" step="+step+" "+label+" expected="+expected+" heard="+actual);
        if (expected!=null && expected.id().equals(TOOL)) {
            var s=requests.getFirst();
            if (s.isLooping() || s.getAttenuation()!=SoundInstance.Attenuation.LINEAR
                    || Math.abs(s.getVolume()-gain)>1e-5 || Math.abs(s.getPitch()-1)>1e-5)
                throw new IllegalStateException("wrench gain/pitch "+s.getVolume()+"/"+s.getPitch());
        }
        ++checks;
        System.out.println("IC2_WRENCH_REQUEST "+mode+" "+step+" "+label+" "+actual);
    }

    private void pair(Minecraft mc,BlockPos pos,boolean precision,boolean wrenchable) {
        var state=mc.level.getBlockState(pos);
        var sounds=state.getSounds(mc.level);
        var hit=sounds.hitSound().orElseThrow().value().location().toString();
        var broken=sounds.breakSound().orElseThrow().value().location().toString();
        if (!hit.endsWith(".hit") || !broken.endsWith(".break"))
            throw new IllegalStateException("unexpected control sounds "+hit+" "+broken);
        boolean intercept=precision && !mode.equals("off") && pos.equals(A);
        // ItemToolWrenchNew.getHitSoundForBlock returns "" even on stone and in creative.
        capture(mc,"hit "+pos,intercept ? null : new Cue(hit,SoundSource.BLOCKS),
                ()->mc.level.addBreakingBlockEffects(pos,Direction.SOUTH,true));
        var custom = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(
                net.minecraft.resources.Identifier.parse("ic2probe:metal.hit"));
        for (var source : List.of(SoundSource.BLOCKS, SoundSource.NEUTRAL)) {
            var cue = intercept && source==SoundSource.NEUTRAL ? null : new Cue("ic2probe:metal.hit",source);
            capture(mc,"custom "+source+" "+pos,cue,()->mc.level.playLocalSound(
                    pos.getX()+.25,pos.getY()+.625,pos.getZ()+.5,custom,source,1,1,false));
        }
        boolean replace=intercept && wrenchable && !mc.player.isCreative();
        Cue expected=!replace ? new Cue(broken,SoundSource.BLOCKS)
                : mode.equals("muted") ? null : new Cue(TOOL,SoundSource.MASTER);
        capture(mc,"break "+pos,expected,()->mc.level.levelEvent(2001,pos,Block.getId(state)));
    }

    private static boolean ready(Minecraft mc,boolean creative,String main,String off,String block) {
        return mc.player.isCreative()==creative && !mc.player.isSpectator()
                && BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem()).toString().equals(main)
                && BuiltInRegistries.ITEM.getKey(mc.player.getOffhandItem().getItem()).toString().equals(off)
                && BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(A).getBlock()).toString().equals(block)
                && BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(B).getBlock()).toString().equals(GENERATOR)
                && mc.player.pick(5,1,false) instanceof BlockHitResult h
                && h.getType()==HitResult.Type.BLOCK && h.getBlockPos().equals(A);
    }
    private static String hand(String id) { return "item replace entity @a weapon.mainhand with "+id; }

    boolean tick(Minecraft mc) {
        if (delay>0) { --delay; return false; }
        if (++wait>180) throw new IllegalStateException("Wrench timeout "+step);
        switch (step) {
            case 0 -> {
                var volume=ic2.port.audio.MachineAudioClient.volumeOption();
                gain=volume==null ? -1 : volume.get();
                if (!(switch(mode) {
                    case "off" -> volume==null;
                    case "muted" -> gain==0;
                    case "on" -> gain>0;
                    default -> false;
                })) throw new IllegalStateException("Expected profile "+mode+" but IC2 gain="+gain);
                commands(mc,"gamemode creative @a","clear @a","fill 7 78 11 10 82 15 air",
                        "fill 7 77 11 10 77 15 smooth_stone","tp @a 8.5 78 14.5 180 0",
                        "fill 8 79 12 9 79 12 ic2:generator[facing=south]",hand(KEY));
            }
            case 1 -> {
                if (!ready(mc,true,KEY,AIR,GENERATOR)) return false;
                pair(mc,B,true,true); // audible control first, so silence alone cannot pass
                pair(mc,A,true,true);
                commands(mc,"gamemode survival @a");
            }
            case 2 -> {
                if (!ready(mc,false,KEY,AIR,GENERATOR)) return false;
                pair(mc,A,true,true);
                pair(mc,B,true,true);
                var event=mc.level.getBlockState(A).getSounds(mc.level).breakSound().orElseThrow().value();
                capture(mc,"unrelated category",new Cue(event.location().toString(),SoundSource.PLAYERS),
                        ()->mc.level.playLocalSound(A,event,SoundSource.PLAYERS,1,1,false));
                commands(mc,"setblock 8 79 12 stone");
            }
            case 3 -> {
                if (!ready(mc,false,KEY,AIR,STONE)) return false;
                pair(mc,A,true,false);
                commands(mc,"setblock 8 79 12 ic2:wall[color=red]");
            }
            case 4 -> {
                if (!ready(mc,false,KEY,AIR,"ic2:wall")) return false;
                pair(mc,A,true,false);
                commands(mc,"setblock 8 79 12 ic2:printed_wall[color=red]");
            }
            case 5 -> {
                if (!ready(mc,false,KEY,AIR,"ic2:printed_wall")) return false;
                pair(mc,A,true,true);
                commands(mc,"setblock 8 79 12 ic2:generator[facing=south]",hand(OLD));
            }
            case 6 -> {
                if (!ready(mc,false,OLD,AIR,GENERATOR)) return false;
                pair(mc,A,false,true);
                commands(mc,hand("minecraft:stick"),"item replace entity @a weapon.offhand with "+KEY);
            }
            case 7 -> {
                if (!ready(mc,false,"minecraft:stick",KEY,GENERATOR)) return false;
                pair(mc,A,false,true);
                commands(mc,"clear @a",hand(DRILL));
            }
            case 8 -> {
                if (!ready(mc,false,DRILL,AIR,GENERATOR)) return false;
                var hit=mc.level.getBlockState(A).getSounds(mc.level).hitSound().orElseThrow().value();
                capture(mc,"drill hit",new Cue(hit.location().toString(),SoundSource.BLOCKS),
                        ()->mc.level.addBreakingBlockEffects(A,Direction.SOUTH,true));
                commands(mc,"gamemode creative @a","fill 8 79 12 9 79 12 air","clear @a");
            }
            case 9 -> {
                if (!mc.player.isCreative() || !mc.player.getMainHandItem().isEmpty()
                        || !mc.level.isEmptyBlock(A) || !mc.level.isEmptyBlock(B)) return false;
                System.out.println("IC2_WRENCH_PASS "+mode+" checks="+checks);
                return true;
            }
            default -> throw new IllegalStateException("Unexpected wrench step "+step);
        }
        ++step;
        wait=0;
        delay=8;
        return false;
    }
}
