package ic2probe;

import com.mojang.blaze3d.platform.Window;
import ic2.port.generation.GeneratorEntity;
import ic2.port.audio.AudioContent;
import ic2.port.config.ExperimentalConfig;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.DustParticle;
import net.minecraft.client.particle.FlameParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SmokeParticle;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.registries.BuiltInRegistries;

import static ic2probe.UXProbe.commands;
import static ic2probe.UXProbe.screenshot;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;

/** A real client in the marked, disposable IC2Review world. Optional IC2 volume test in the temporary profile. */
final class EffectsSurvey {
    private static final String INDUCTION = "machines/induction_furnace/induction_";
    private static final String ELECTRIC = "machines/electro_furnace/electro_furnace_";
    private static final BlockPos LAMP = new BlockPos(8,79,8), MILL = new BlockPos(14,79,8);
    private static final String REACTOR = "generators/nuclear_reactor/nuclear_reactor_loop";
    private static final String GEIGER = "generators/nuclear_reactor/geiger_";
    private static final String MATTER = "generators/mass_fabricator/mass_fab_loop";
    private static final String SCRAP = "generators/mass_fabricator/mass_fab_scrap_solo";
    private static final String CHARGED = "machines/teleporter/tele_charged_loop";
    private static final String USE = "machines/teleporter/tele_use";
    private static final BlockPos SEND = new BlockPos(5,79,8), RECEIVE = new BlockPos(11,79,8);
    private static final String ROD = "item replace block 11 79 8 container.";
    private static final String QUAD = " with ic2:quad_uranium_fuel_rod";

    private int ticks;
    private boolean muted;
    private final Map<String,Integer> lastLoop = new HashMap<>();
    private final List<SoundInstance> sounds = new ArrayList<>();
    private final Set<Particle> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<SoundInstance> taps = new ArrayList<>();
    private final List<SoundInstance> hisses = new ArrayList<>();
    private int smokeWest, smokeEast;
    private java.util.concurrent.CompletableFuture<Void> evaporation;
    private final SoundEventListener listener = (instance,event,range,loaded) -> {
        if (instance.getIdentifier().toString().equals("ic2:treetap")) taps.add(instance);
        if (instance.getIdentifier().toString().equals("minecraft:block.fire.extinguish")
                && instance.getY()==80.5 && instance.getZ()==11.5
                && (instance.getX()==6.5 || instance.getX()==10.5)) hisses.add(instance);
        // The review world contains a separate running production line within earshot.
        // Count only the machines on our test row, even for one-shots and muted retries.
        if (!instance.getIdentifier().getNamespace().equals("ic2")
                || instance.getY() != 79.5 || instance.getZ() != 8.5
                || instance.getX() < 3.5 || instance.getX() > 14.5) return;
        if (instance.isLooping() && instance.getSource() != SoundSource.MASTER)
            throw new IllegalStateException("IC2 loop used " + instance.getSource());
        sounds.add(instance);
        if (instance.isLooping()) lastLoop.put(instance.getIdentifier().getPath(),ticks);
        System.out.println("IC2_EFFECTS_SOUND "+instance.getIdentifier()+" loop="+instance.isLooping()+
                " x="+instance.getX()+" loaded="+loaded);
    };
    private static boolean aimingDrill(Minecraft mc) {
        return BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem()).toString().equals("ic2:drill")
                && mc.player.pick(5,1,false) instanceof BlockHitResult hit
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && hit.getBlockPos().equals(new BlockPos(8,79,12));
    }

    private static void checkDrill(Minecraft mc, BlockPos pos, String expected) {
        checkDrill(mc, pos, expected, () ->
                mc.level.levelEvent(2001, pos, net.minecraft.world.level.block.Block.getId(mc.level.getBlockState(pos))));
    }

    private static void checkDrill(Minecraft mc, BlockPos pos, String expected, Runnable action) {
        var events = new ArrayList<String>();
        SoundEventListener capture = (instance, event, range, loaded) -> events.add(instance.getIdentifier().toString());
        mc.getSoundManager().addListener(capture);
        try {
            action.run();
        } finally {
            mc.getSoundManager().removeListener(capture);
        }
        if (!events.equals(expected == null ? List.of() : List.of(expected))) throw new IllegalStateException("Drill at "+pos+" "+events);
    }

    private int mutedAt = -1;
    private long furnaceStarts, furnaceLoops;
    private net.minecraft.client.OptionInstance<Float> volume;
    private float priorVolume;

    private TickableSoundInstance maceratorVoice, furnaceVoice;
    private int quietTick = -1;
    private float oldGain;

    private TickableSoundInstance activeVoice(Minecraft mc, String path) {
        for (var sound : sounds)
            if (sound instanceof TickableSoundInstance voice && sound.getIdentifier().getPath().equals(path)
                    && !voice.isStopped() && mc.getSoundManager().isActive(voice)) return voice;
        return null;
    }

    private boolean checkOperationVolume(Minecraft mc) {
        String path = "machines/macerator_op";
        if (maceratorVoice == null) {
            maceratorVoice = activeVoice(mc, path);
            if (maceratorVoice == null) return false;
            oldGain = maceratorVoice.getVolume();
            volume = ic2.port.audio.MachineAudioClient.volumeOption();
            priorVolume = volume.get();
            if (!(oldGain > 0) || !(priorVolume > 0)) throw new IllegalStateException("Operation started muted");
            volume.set(0f);
            quietTick = ticks;
            return false;
        }
        if (ticks - quietTick < 2) return false;
        if (activeVoice(mc, path) != maceratorVoice || heard(path,false) != 1)
            throw new IllegalStateException("Lost or restarted the active operation at zero gain");
        if (volume.get() == 0) {
            if (maceratorVoice.getVolume() != 0) throw new IllegalStateException("Operation still audible");
            volume.set(priorVolume);
            quietTick = ticks;
            return false;
        }
        if (Math.abs(maceratorVoice.getVolume()-oldGain)>1e-5)
            throw new IllegalStateException("Operation gain was not restored");
        System.out.println("IC2_OPERATION_VOLUME_PASS same macerator channel gain="+oldGain+" -> 0 -> "+maceratorVoice.getVolume());
        return true;
    }

    private boolean checkLoopVolume(Minecraft mc) {
        if (mutedAt < 0) {
            if (!playing(mc,ELECTRIC+"loop")) return false;
            volume = ic2.port.audio.MachineAudioClient.volumeOption();
            priorVolume = volume.get();
            if (!(priorVolume > 0)) throw new IllegalStateException("Start with audible IC2 volume");
            if (!muted) furnaceVoice = activeVoice(mc, ELECTRIC+"loop");
            furnaceStarts = heard(ELECTRIC+"start",false);
            furnaceLoops = heard(ELECTRIC+"loop",true);
            mutedAt = ticks;
            volume.set(0f);
            return false;
        }
        if (volume.get() == 0) {
            if (ticks - mutedAt < 30) return false;
            if (muted ? playing(mc,ELECTRIC+"loop") || heard(ELECTRIC+"loop",true) != furnaceLoops
                    : furnaceVoice == null || activeVoice(mc,ELECTRIC+"loop") != furnaceVoice || furnaceVoice.getVolume() != 0)
                throw new IllegalStateException("Furnace loop lost or audible while muted");
            volume.set(priorVolume);
            return false;
        }
        if (muted ? heard(ELECTRIC+"loop",true) <= furnaceLoops : furnaceVoice.getVolume() <= 0) return false;
        if (!muted && activeVoice(mc,ELECTRIC+"loop") != furnaceVoice)
            throw new IllegalStateException("Replayed furnace loop on unmute");
        if (heard(ELECTRIC+"start",false) != furnaceStarts)
            throw new IllegalStateException("Unmuting replayed the furnace start");
        System.out.println("IC2_FURNACE_VOLUME_PASS silent ticks=30 resumed without startup");
        return true;
    }

    private SoundInstance quietStart;

    private void startQuietly(Minecraft mc) {
        volume.set(0f);
        var swings = new ArrayList<String>();
        SoundEventListener capture = (instance, event, range, loaded) -> swings.add(instance.getIdentifier().getPath());
        mc.getSoundManager().addListener(capture);
        try {
            for (int i=0; i<3; i++) AudioContent.saberMining();
            if (!swings.isEmpty()) throw new IllegalStateException("Muted nano saber");
            volume.set(priorVolume);
            AudioContent.saberMining();
            if (swings.size()!=1 || !swings.getFirst().startsWith("tools/nanosabre/nanosabre_swing"))
                throw new IllegalStateException("Lost nano saber count "+swings);
        } finally {
            mc.getSoundManager().removeListener(capture);
        }
        System.out.println("IC2_SABER_VOLUME_PASS fourth query");
        volume.set(0f);
        sounds.clear();
        commands(mc,"setblock 3 79 8 air","setblock 3 79 8 ic2:electric_furnace[facing=south]{ic2Energy:600}",
                "item replace block 3 79 8 container.0 with minecraft:raw_gold",
                "setblock 5 79 8 ic2:macerator[facing=south]{ic2Energy:1200}",
                "item replace block 5 79 8 container.0 with minecraft:raw_copper");
    }

    private boolean checkQuietStart(Minecraft mc) {
        String path = "machines/macerator_op";
        if (!lit(mc,3,"electric_furnace") || !lit(mc,5,"macerator")) return false;
        if (volume.get()==0) {
            maceratorVoice = activeVoice(mc,path);
            quietStart = sounds.stream().filter(s -> s.getIdentifier().getPath().equals(ELECTRIC+"start"))
                    .findFirst().orElse(null);
            if (maceratorVoice==null || quietStart==null) return false;
            if (maceratorVoice.getVolume()!=0 || quietStart.getVolume()!=0
                    || !mc.getSoundManager().isActive(quietStart) || heard(ELECTRIC+"loop",true)!=0)
                throw new IllegalStateException("Unexpected silent startup");
            quietTick=ticks;
            volume.set(priorVolume);
            return false;
        }
        if (ticks-quietTick < 2) return false;
        if (activeVoice(mc,path)!=maceratorVoice || maceratorVoice.getVolume()<=0 || heard(path,false)!=1)
            throw new IllegalStateException("Lost quiet macerator start");
        if (mc.getSoundManager().isActive(quietStart)) {
            if (heard(ELECTRIC+"loop",true)!=0) throw new IllegalStateException("Furnace loop too early");
            return false;
        }
        if (!playing(mc,ELECTRIC+"loop")) return false;
        if (heard(ELECTRIC+"start",false)!=1) throw new IllegalStateException("Double furnace start");
        commands(mc,"setblock 3 79 8 air","setblock 5 79 8 air");
        System.out.println("IC2_QUIET_START_PASS operation continued and loop waited for intro ticks="+(ticks-quietTick));
        return true;
    }

    private Method focus;
    private boolean focused;
    private int step, delay, retries;
    private int core, chamber, macerator, flame, sendBurst, receiveBurst, green, blueAfter;
    private int blueLeft, blueRight, ironFlame, kilnFlame;
    private Field groups, particles, unbatched, red, greenChannel, blue;

    private static Field field(Class<?> owner,String name) throws Exception {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private void attach(Minecraft mc) throws Exception {
        groups = field(ParticleEngine.class,"particles");
        particles = field(ParticleGroup.class,"particles");
        unbatched = field(ParticleEngine.class,"particlesToAdd");
        red = field(SingleQuadParticle.class,"rCol");
        greenChannel = field(SingleQuadParticle.class,"gCol");
        blue = field(SingleQuadParticle.class,"bCol");
        focused = mc.isWindowActive();
        focus = Window.class.getDeclaredMethod("onFocus",boolean.class);
        focus.setAccessible(true);
        muted = mc.options.getFinalSoundSourceVolume(SoundSource.MASTER)==0;
        System.out.println("IC2_EFFECTS_AUDIO "+(muted ? "muted, observing requests" : "live channels"));
        mc.getSoundManager().addListener(listener);
    }

    private void finish(Minecraft mc) throws Exception {
        mc.getSoundManager().removeListener(listener);
        if (!focused && focus != null) focus.invoke(mc.getWindow(),false);
    }

    private long heard(String path,boolean loop) {
        return sounds.stream().filter(s -> s.getIdentifier().getPath().equals(path) && s.isLooping()==loop).count();
    }

    private void checkGains(Minecraft mc) {
        float gain = (float)ExperimentalConfig.number("audio/volume",1);
        float radius = 1.2f*(float)ExperimentalConfig.number("audio/fadeDistance",16);
        // A direct IC2 cue and the same registered event must follow different paths.
        var tap = AudioContent.sound("Tools/Treetap.ogg");
        taps.clear();
        AudioContent.tapped(mc.player,tap);
        mc.level.playSeededSound(mc.player,mc.player.getX(),mc.player.getY(),mc.player.getZ(),
                BuiltInRegistries.SOUND_EVENT.wrapAsHolder(tap),SoundSource.PLAYERS,.25f,1,1L);
        if (taps.size()!=2 || taps.get(1).getVolume()!=.25f || taps.get(1).getSound().getAttenuationDistance(.25f)!=16f)
            throw new IllegalStateException("Changed registered treetap event "+taps);
        checkShot(taps.get(0),gain,radius);
        if (taps.get(0).getX()!=mc.player.getX() || taps.get(0).getY()!=mc.player.getY()
                || taps.get(0).getZ()!=mc.player.getZ()) throw new IllegalStateException("Treetap origin");
        for (String id : List.of(ELECTRIC+"start", ELECTRIC+"stop", INDUCTION+"start", INDUCTION+"stop",
                USE,"machines/interrupt_one")) {
            var shot = sounds.stream().filter(s -> s.getIdentifier().getPath().equals(id)).findFirst().orElseThrow();
            checkShot(shot,gain,radius);
        }
        for (var voice : sounds) if (voice.isLooping() && voice.getAttenuation()!=SoundInstance.Attenuation.NONE)
            throw new IllegalStateException("Double attenuation on "+voice.getIdentifier());
        System.out.println("IC2_EFFECTS_GAIN oneShot="+gain+" radius="+radius+" registered=.25/16");
    }

    private static void checkShot(SoundInstance sound,float gain,float radius) {
        float actual=sound.getSound().getAttenuationDistance(sound.getVolume());
        if (sound.getSource() != SoundSource.MASTER || sound.isLooping() || sound.getAttenuation()!=SoundInstance.Attenuation.LINEAR
                || Math.abs(sound.getVolume()-gain)>1e-5 || Math.abs(actual-radius)>1e-5)
            throw new IllegalStateException("Unexpected gain/range "+sound.getIdentifier()+" "+sound.getVolume()+"/"+actual);
    }

    private boolean playing(Minecraft mc,String path) {
        // SoundEngine notifies listeners before rejecting a muted channel. A looping IC2
        // channel retries after 20 client ticks. Allow four ticks for event ordering, then
        // require its requests to cease. Never turn up the tester's volume.
        if (muted) return ticks-lastLoop.getOrDefault(path,-1000)<=24;
        for (var sound:sounds) {
            if (!sound.getIdentifier().getPath().equals(path) || !sound.isLooping()) continue;
            if (sound instanceof TickableSoundInstance voice && voice.isStopped()) continue;
            if (mc.getSoundManager().isActive(sound)) return true;
        }
        return false;
    }

    private static boolean lit(Minecraft mc, int x, String block) {
        var state = mc.level.getBlockState(new BlockPos(x,79,8));
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("ic2:" + block)
                && state.getValue(LIT) && state.getLightEmission()==0;
    }

    /** Both the render groups and the pending queue are observed, because spawn order within
     * a client tick depends on loader order. Identity de-duplication counts each particle once. */
    private void observe(Minecraft mc) throws Exception {
        blueLeft = blueRight = 0;
        observe((Iterable<?>)unbatched.get(mc.particleEngine));
        for (var group:((Map<?,?>)groups.get(mc.particleEngine)).values()) observe((Iterable<?>)particles.get(group));
        checkColumn();
        sendBurst = Math.max(sendBurst,blueLeft);
        receiveBurst = Math.max(receiveBurst,blueRight);
    }

    private void observe(Iterable<?> batch) throws Exception {
        for (var object:batch) {
            var particle = (Particle)object;
            if (particle instanceof ic2.port.devices.ChargepadParticle && seen.add(particle)) pad(particle);
            if (!(particle instanceof SmokeParticle || particle instanceof FlameParticle
                    || particle instanceof DustParticle) || !seen.add(particle)) continue;
            if (step>=18 && particle instanceof net.minecraft.client.particle.LargeSmokeParticle) {
                var start=BlockPos.containing(field(Particle.class,"xo").getDouble(particle),
                        field(Particle.class,"yo").getDouble(particle),field(Particle.class,"zo").getDouble(particle));
                if (start.equals(new BlockPos(6,80,11))) smokeWest++;
                if (start.equals(new BlockPos(10,80,11))) smokeEast++;
            }
            var at = particle.getBoundingBox().getCenter();
            if (at.y < 78.8 || at.y > 82.5 || at.z < 7.8 || at.z > 9.3) continue;
            if (particle instanceof SmokeParticle) {
                if (inspectSmoke && step==1) {
                    int site=Math.abs(at.x-5.5)<.5 ? 1 : Math.abs(at.x-7.5)<.5 ? 2
                            : Math.abs(at.x-10.5)<.5 ? 4 : Math.abs(at.x-11.5)<.5 ? 8 : 0;
                    if ((smokeSites & site)==0 && site!=0) {
                        inspectSmokeFrame(particle,classicSmoke);
                        smokeSites|=site;
                    }
                }
                if (Math.abs(at.x-5.5)<.5 && at.y >= 79.8) macerator++;
                if (Math.abs(at.x-10.5)<.5 && at.y >= 79.8) chamber++;
                if (Math.abs(at.x-11.5)<.5 && at.y >= 79.8) core++;
            } else if (particle instanceof FlameParticle) {
                if (Math.abs(at.x-7.5)<.5) flame++;
                if (step>=10 && Math.abs(at.x-6.02)<.15 && Math.abs(at.z-8.5)<.48) ironFlame++;
                if (step>=10 && Math.abs(at.x-11.5)<.48 && Math.abs(at.z-9.02)<.15) kilnFlame++;
            }
            else if (particle instanceof DustParticle && at.y >= 79.9 && at.y < 82.1 && Math.abs(at.z-8.5)<.6 && step>=4 && step<=8) {
                boolean left=Math.abs(at.x-5.5)<.6, right=Math.abs(at.x-11.5)<.6;
                if (right && greenChannel.getFloat(particle)>0 && blue.getFloat(particle)==0) {
                    teleportColor(particle,1);
                    green++;
                }
                if ((left || right) && blue.getFloat(particle)>0 && greenChannel.getFloat(particle)==0) {
                    teleportColor(particle,0);
                    if (left) blueLeft++;
                    if (right) { blueRight++; if (step==8) blueAfter++; }
                }
            }
        }
    }

    private final boolean inspectSmoke=Boolean.getBoolean("ic2.smokeFrames");
    private final boolean classicSmoke=!Boolean.getBoolean("ic2.smokeNativeFrames");
    private int smokeSites;

    private static int shortFrame(int age,int lifetime) {
        return age==lifetime ? 1 : age*2<lifetime ? 7 : 3;
    }

    private void inspectSmokeFrame(Particle p, boolean classic) throws Exception {
        var sprites=(net.minecraft.client.particle.SpriteSet)field(net.minecraft.client.particle.BaseAshSmokeParticle.class,
                "sprites").get(p);
        var actual=field(SingleQuadParticle.class,"sprite").get(p);
        int age=field(Particle.class,"age").getInt(p);
        boolean shortPack=Boolean.getBoolean("ic2.shortSmoke") && !(p instanceof net.minecraft.client.particle.LargeSmokeParticle);
        if (sprites.size()!=(shortPack ? 3 : 8) || actual!=sprites.get(age,p.getLifetime()))
            throw new IllegalStateException("Smoke sprite not in sequence at age "+age);
        for (int life:new int[]{8,16,24,32}) for (int n=0;n<=life;n++) {
            int idx=shortPack ? shortFrame(n,life) : classic ? (n==0 ? 0 : Math.max(0,7-n*8/life)) : 7-n*7/life;
            if (!sprites.get(n,life).contents().name().equals(net.minecraft.resources.Identifier.withDefaultNamespace("generic_"+idx)))
                throw new IllegalStateException("Smoke age "+n+"/"+life+" expected "+idx+" classic="+classic);
        }
    }

    private void checkSmoke(Minecraft mc,java.lang.reflect.Method make) throws Exception {
        if (smokeSites!=15) throw new IllegalStateException("Missing local smoke sites "+smokeSites);
        var smoke=net.minecraft.core.particles.ParticleTypes.SMOKE;
        var large=net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE;
        var options=Boolean.getBoolean("ic2.smokeStock") ? smoke
                : (net.minecraft.core.particles.SimpleParticleType)Class.forName("ic2.port.audio.MachineSmoke").getField("LOCAL").get(null);
        if (options.getType()!=smoke) throw new IllegalStateException("Wrong local smoke type");
        int count=0;
        for (var source:new net.minecraft.core.particles.SimpleParticleType[]{options,smoke,large}) {
            var p=make.invoke(mc.particleEngine,source,5.5d,85d,8.5d,0d,0d,0d);
            if (!(p instanceof SmokeParticle particle) || (p instanceof net.minecraft.client.particle.LargeSmokeParticle)!=(source==large))
                throw new IllegalStateException("Wrong smoke provider");
            boolean classic=count++==0 && classicSmoke;
            inspectSmokeFrame(particle,classic);
            lastParticleFrame(particle,classic);
        }
        System.out.println("IC2_SMOKE_FRAMES sites=4 local=1 foreign=2 steps=84 classic="+classicSmoke);
    }

    private final boolean originalRed=Boolean.getBoolean("ic2.teleStock");
    private final int[] dustCount=new int[2], dustRed=new int[2], dustMin={256,256}, dustMax=new int[2];

    private final boolean inspectFrames=Boolean.getBoolean("ic2.teleFrames");
    private int teleFrames, foreignFrames;
    private void inspectDust(Particle particle,boolean local) throws Exception {
        if (!inspectFrames) return;
        var sprites=(net.minecraft.client.particle.SpriteSet)field(net.minecraft.client.particle.DustParticleBase.class,
                "sprites").get(particle);
        var actual=(net.minecraft.client.renderer.texture.TextureAtlasSprite)field(SingleQuadParticle.class,
                "sprite").get(particle);
        int age=field(Particle.class,"age").getInt(particle);
        boolean legacy=local && !originalRed && !Boolean.getBoolean("ic2.teleNativeFrames");
        boolean shortPack=Boolean.getBoolean("ic2.shortDust");
        if (sprites.size()!=(shortPack ? 3 : 8) || actual!=sprites.get(age,particle.getLifetime()))
            throw new IllegalStateException("Dust sprite not in sequence at age "+age);
        for (int life:new int[]{8,16,24,32}) for (int n=0;n<=life;n++) {
            int idx=shortPack ? shortFrame(n,life) : legacy ? (n==0 ? 0 : Math.max(0,7-n*8/life)) : 7-n*7/life;
            if (!sprites.get(n,life).contents().name().equals(net.minecraft.resources.Identifier.withDefaultNamespace("generic_"+idx)))
                throw new IllegalStateException("Dust age "+n+"/"+life+" expected "+idx+" local="+local);
        }
        if (local) teleFrames++; else foreignFrames++;
    }

    private void teleportColor(Particle particle,int group) throws Exception {
        if (dustCount[group]<3) inspectDust(particle,true);
        float r=red.getFloat(particle), strength=(group==0?blue:greenChannel).getFloat(particle);
        int value=net.minecraft.util.ARGB.as8BitChannel(r);
        int magnitude=256-value;
        // Both channels include the same brightness, with independent factors in [0.8,1].
        if (strength<.4799f || strength>1 || (originalRed ? r!=0
                : value<1 || value>134 || r!=value/255f
                || magnitude<Math.floor(strength*255*.8)-1 || magnitude>Math.ceil(strength*255/.8)+1))
            throw new IllegalStateException("Teleporter channel red="+r+" dominant="+strength);
        dustCount[group]++;
        dustRed[group]+=value;
        dustMin[group]=Math.min(dustMin[group],value);
        dustMax[group]=Math.max(dustMax[group],value);
    }

    private static void lastParticleFrame(SingleQuadParticle particle, boolean hidden) throws Exception {
        var alpha=field(SingleQuadParticle.class,"alpha");
        var age=field(Particle.class,"age");
        int life=particle.getLifetime();
        float size=particle.getQuadSize(1);
        for (int tick=0;tick<=life;tick++) {
            float expected=hidden && tick==life ? 0f : 1f;
            if (!particle.isAlive() || particle.getLifetime()!=life || age.getInt(particle)!=tick
                    || alpha.getFloat(particle)!=expected)
                throw new IllegalStateException("Particle alpha/lifetime at "+tick+"/"+life+" expected "+expected);
            if (tick==life-1) size=particle.getQuadSize(.5f);
            if (tick==life && (size<=0 || size!=particle.getQuadSize(.5f)))
                throw new IllegalStateException("Particle final size changed");
            particle.tick();
        }
        if (particle.isAlive()) throw new IllegalStateException("Particle removal delayed");
    }

    private void checkDust(Minecraft mc) throws Exception {
        // Use the installed providers without inserting controls into the game or particle queues.
        var make=ParticleEngine.class.getDeclaredMethod("makeParticle",net.minecraft.core.particles.ParticleOptions.class,
                double.class,double.class,double.class,double.class,double.class,double.class);
        make.setAccessible(true);
        if (inspectSmoke) checkSmoke(mc,make);
        for (int color:new int[]{0x0000ff,0x00ff00,0x1a1aff,0xff00ff,0xffff00}) {
            var options=new net.minecraft.core.particles.DustParticleOptions(color,1);
            var p=make.invoke(mc.particleEngine,options,5.5d,85d,8.5d,0d,0d,0d);
            if (!(p instanceof DustParticle)) throw new IllegalStateException("Missing dust provider");
            inspectDust((Particle)p,false);
            if (inspectFrames) lastParticleFrame((DustParticle)p,false);
            float max=((color>>16)&255)/255f;
            float actual=red.getFloat(p);
            if (actual<.4799f*max || actual>max) throw new IllegalStateException("Foreign dust changed "+color+" "+actual);
        }
        if (inspectFrames) {
            if (!originalRed) {
                var ctor=Class.forName("ic2.port.audio.TeleporterDust").getDeclaredConstructor(boolean.class);
                ctor.setAccessible(true);
                boolean hidden=!Boolean.getBoolean("ic2.teleNativeFrames");
                for (boolean color:new boolean[]{false,true}) {
                    var p=make.invoke(mc.particleEngine,ctor.newInstance(color),5.5d,85d,8.5d,0d,0d,0d);
                    lastParticleFrame((DustParticle)p,hidden);
                }
                System.out.println("IC2_TELE_END local=2 foreign=5 hidden="+hidden);
            }
            if (teleFrames!=6 || foreignFrames!=5) throw new IllegalStateException("Insufficient dust controls");
            System.out.println("IC2_TELE_FRAMES local="+teleFrames+" foreign="+foreignFrames+" steps=84");
        }
        for (int i=0;i<2;i++) {
            double mean=(double)dustRed[i]/dustCount[i];
            if (dustCount[i]<20 || !originalRed && (mean<40 || mean>105 || dustMax[i]-dustMin[i]<20))
                throw new IllegalStateException("Incomplete teleporter color distribution "+i+" "+dustCount[i]+" "+mean);
            System.out.println("IC2_TELE_COLOR "+(i==0?"blue":"green")+" count="+dustCount[i]
                    +" min="+dustMin[i]+" max="+dustMax[i]+" mean="+mean+" controls=5 stock="+originalRed);
        }
    }

    private static final BlockPos PLATE = new BlockPos(8,78,11);
    private final Map<Particle,Vec3> column = new IdentityHashMap<>();
    private Particle tracked;
    private int lastAge=-1;

    private void pad(Particle dot) throws Exception {
        var box=dot.getBoundingBox();
        var center=box.getCenter();
        if (Math.abs(center.x-8.5)>.501 || Math.abs(center.z-11.5)>.501) return;
        if (step!=17 && step!=18)
            throw new IllegalStateException("Chargepad emitted while idle");
        int age=field(Particle.class,"age").getInt(dot);
        double start=box.minY-age*(double).02f;
        var sprite=(net.minecraft.client.renderer.texture.TextureAtlasSprite)field(SingleQuadParticle.class,"sprite").get(dot);
        if (dot.getLifetime()!=60 || red.getFloat(dot)!=.2f || greenChannel.getFloat(dot)!=.2f
                || blue.getFloat(dot)!=1 || field(SingleQuadParticle.class,"alpha").getFloat(dot)!=.6f
                || !sprite.contents().name().toString().equals("minecraft:generic_0")
                || Math.abs(box.getXsize()-.02)>1e-6 || Math.abs(box.getYsize()-.02)>1e-6
                || start<78.89999 || start>79.90001)
            throw new IllegalStateException("Chargepad colour, sprite, lifetime, size or placement "+dot);
        if (tracked==null) tracked=dot;
        column.put(dot,new Vec3(center.x,start,center.z));
    }

    private void checkColumn() throws Exception {
        if (column.isEmpty()) return;
        if (column.size()%20!=0) throw new IllegalStateException("Incomplete pad burst "+column.size());
        var ageField=field(Particle.class,"age");
        for (var entry:column.entrySet()) {
            var dot=entry.getKey();
            int age=ageField.getInt(dot);
            var box=dot.getBoundingBox();
            var from=entry.getValue();
            double rise=box.minY-from.y;
            if (Math.abs(box.getCenter().x-from.x)>1.e-7 || Math.abs(box.getCenter().z-from.z)>1.e-7
                    || Math.abs(rise-age*(double).02f)>1.e-7 || dot.isAlive()!=(age<=60))
                throw new IllegalStateException("Chargepad motion at "+age+" ticks "+dot);
            if (dot==tracked && age!=lastAge) {
                System.out.println("IC2_PAD_FRAME "+age+" "+dot.isAlive()+" "+rise);
                lastAge=age;
            }
        }
    }

    // Exercise the real server-to-client effect at two marked positions without changing dimensions.
    private void evaporate(Minecraft mc) throws Exception {
        var method=ic2.port.fluids.WorldCells.class.getDeclaredMethod("evaporate",
                net.minecraft.world.level.Level.class,BlockPos.class);
        method.setAccessible(true);
        var server=mc.getSingleplayerServer();
        evaporation=server.submit(() -> {
            try {
                method.invoke(null,server.overworld(),new BlockPos(6,80,11));
                method.invoke(null,server.overworld(),new BlockPos(10,80,11));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private void checkEvaporation() throws Exception {
        if (smokeWest!=8 || smokeEast!=8 || hisses.size()!=2)
            throw new IllegalStateException("Evaporation smoke "+smokeWest+"/"+smokeEast+" sounds "+hisses.size());
        var pitch=field(net.minecraft.client.resources.sounds.AbstractSoundInstance.class,"pitch");
        float a=pitch.getFloat(hisses.get(0)), b=pitch.getFloat(hisses.get(1));
        if (a<1.79999f || a>3.40001f || b<1.79999f || b>3.40001f || a==2.6f && b==2.6f)
            throw new IllegalStateException("Evaporation pitch "+a+"/"+b);
        System.out.println("IC2_EVAPORATION_PASS smoke=8/8 pitch="+a+"/"+b);
    }

    private String counts() {
        return "particles core="+core+" chamber="+chamber+" macerator="+macerator+" generator="+flame
                +" iron="+ironFlame+" kiln="+kilnFlame
                +" flash="+sendBurst+"/"+receiveBurst+" green="+green+" restored="+blueAfter;
    }

    private boolean light(Minecraft mc,int expected,boolean attached) {
        var state = mc.level.getBlockState(LAMP);
        int source = mc.level.getBrightness(LightLayer.BLOCK,LAMP);
        int front = mc.level.getBrightness(LightLayer.BLOCK,LAMP.south());
        if (attached && (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("ic2:luminator_flat")
                || state.getValue(LIT)!=(expected>0)) || !attached && !state.isAir()
                || state.getLightEmission()!=expected || source!=expected || front!=Math.max(0,expected-1)) {
            if (retries%40==0)
                System.out.println("IC2_EFFECTS_WAIT_LIGHT "+step+" "+state+" "+source+"/"+front);
            return false;
        }
        System.out.println("IC2_EFFECTS_LIGHT "+step+" "+source+"/"+front+" attached="+attached);
        return true;
    }

    private long millBefore, millAfter;
    private float millStart;

    private boolean mill(Minecraft mc) throws Exception {
        if (!(mc.level.getBlockEntity(MILL) instanceof GeneratorEntity tile) || tile.rotorMotion().speed()!=20)
            return false;
        var renderer = mc.getBlockEntityRenderDispatcher().getRenderer(tile);
        if (renderer==null) throw new IllegalStateException("Missing watermill renderer");
        var frame = renderer.createRenderState();
        long before = net.minecraft.util.Util.getMillis();
        renderer.extractRenderState(tile,frame,0,mc.player.position(),null);
        long after = net.minecraft.util.Util.getMillis();
        float angle = field(frame.getClass(),"angle").getFloat(frame);
        if (field(frame.getClass(),"diameter").getInt(frame)!=2 || field(frame.getClass(),"facing").get(frame)!=Direction.SOUTH)
            throw new IllegalStateException("Watermill facing or diameter");
        if (millAfter==0) {
            millStart=angle;
            millBefore=before;
            millAfter=after;
            return false;
        }
        if (before - millAfter < 100) return false;
        float expected=(before-millAfter)*.4f;
        float actual=angle-millStart;
        float error=Math.floorMod(Math.round((actual-expected)*1000)+180000,360000)/1000f-180;
        if (error < -.01f || error > (after-before+millAfter-millBefore)*.4f+.01f)
            throw new IllegalStateException("Watermill rotation, error="+error+" actual="+actual+" expected="+expected);
        System.out.println("IC2_EFFECTS_ROTOR south diameter=2 elapsedMs="+(before-millAfter)+" advance="+actual+" expected="+expected);
        return true;
    }

    private boolean advance(Minecraft mc) throws Exception {
        switch (step) {
            case 0 -> commands(mc,"time set noon","weather clear","gamemode creative @a","clear @a",
                    "fill 1 78 1 15 86 15 air","fill 1 77 1 15 77 15 smooth_stone",
                    "fill 4 78 7 12 82 7 stone_bricks","fill 4 78 8 12 78 8 smooth_stone",
                    "tp @a 8.5 78 14.5 180 0",
                    "setblock 4 79 8 ic2:induction_furnace[facing=south]{eu:5000,heat:300}",
                    "setblock 4 78 8 redstone_block","setblock 5 79 8 ic2:macerator[facing=south]{ic2Energy:1200}",
                    "item replace block 5 79 8 container.0 with minecraft:raw_copper",
                    "setblock 7 79 8 ic2:generator[facing=south]",
                    "item replace block 7 79 8 container.0 with minecraft:coal",
                    "setblock 8 79 8 ic2:matter_generator[facing=south]{eu:100,previous:100,scrap:5000}",
                    "setblock 11 79 8 ic2:nuclear_reactor[facing=south]{ic2Heat:3500}",
                    "setblock 10 79 8 ic2:reactor_chamber",
                    ROD+"0 with ic2:uranium_fuel_rod","setblock 11 78 8 redstone_block");
            case 1 -> {
                if (!lit(mc,5,"macerator") || !lit(mc,7,"generator") || !lit(mc,8,"matter_generator")
                        || !lit(mc,11,"nuclear_reactor") || !playing(mc,REACTOR) || !playing(mc,GEIGER+"low_eu")
                        || !playing(mc,MATTER) || !playing(mc,SCRAP) || !playing(mc,"generators/generator_loop")
                        || heard("machines/macerator_op",false)==0 || core==0 || chamber==0 || flame==0 || macerator==0
                        || (inspectSmoke && smokeSites!=15))
                    return false;
                if (!lit(mc,4,"induction_furnace") || heard(INDUCTION+"start",false)!=0)
                    throw new IllegalStateException("Induction standby");
                if (Boolean.getBoolean("ic2.controlAudio") && !muted && !checkOperationVolume(mc)) return false;
                screenshot(mc,"effects-active");
                commands(mc,"item replace block 4 79 8 container.0 with minecraft:raw_gold",
                        "item replace block 5 79 8 container.0 with minecraft:air",
                        "data merge block 8 79 8 {scrap:0}","data merge block 11 79 8 {ic2Heat:0,ic2Phase:0}",
                        ROD+"0"+QUAD,ROD+"1"+QUAD,ROD+"2"+QUAD);
            }
            case 2 -> {
                if (heard(INDUCTION+"start",false)==0 || playing(mc,SCRAP) || !playing(mc,MATTER) || !playing(mc,GEIGER+"med_eu")
                        || playing(mc,GEIGER+"low_eu") || heard("machines/interrupt_one",false)==0) return false;
                commands(mc,ROD+"2 with minecraft:air",ROD+"9"+QUAD,ROD+"10"+QUAD,
                        "data merge block 11 79 8 {ic2Heat:0,ic2Phase:0}");
            }
            case 3 -> {
                if (!playing(mc,GEIGER+"high_eu") || playing(mc,GEIGER+"med_eu")) return false;
                commands(mc,"item replace block 4 79 8 container.0 with minecraft:air",
                        "setblock 11 78 8 smooth_stone","setblock 8 78 8 redstone_block",
                        "data merge block 11 79 8 {ic2Heat:3500,ic2Phase:0}");
            }
            case 4 -> {
                if (heard(INDUCTION+"stop",false)==0 || playing(mc,REACTOR) || playing(mc,GEIGER+"high_eu") || playing(mc,MATTER)
                        || !lit(mc,11,"nuclear_reactor")) return false;
                commands(mc,"fill 4 78 8 12 80 8 air","kill @e[type=item,x=4,y=78,z=7,dx=8,dy=3,dz=2]",
                        "setblock 5 78 8 redstone_block","setblock 11 78 8 redstone_block",
                        "setblock 5 79 8 ic2:teleporter{ic2Target:"+RECEIVE.asLong()+"L}",
                        "setblock 11 79 8 ic2:teleporter{ic2Target:"+SEND.asLong()+"L}",
                        "setblock 4 79 8 ic2:batbox[facing=west]",
                        "summon pig 5.5 80 8.5 {NoAI:1b,NoGravity:1b,Tags:[ic2_effects]}");
            }
            case 5 -> {
                if (!lit(mc,5,"teleporter") || !lit(mc,11,"teleporter") || !playing(mc,CHARGED)) return false;
                if (heard(USE,false)>0 || green>0) throw new IllegalStateException("Unpaid teleport");
                commands(mc,"data merge block 4 79 8 {ic2Energy:40000}");
            }
            case 6 -> {
                if (heard(USE,false)<2 || sendBurst<20 || receiveBurst<20 || green==0) return false;
                if (heard(USE,false)!=2 || sounds.stream().filter(s->s.getIdentifier().getPath().equals(USE))
                        .anyMatch(s->s.getX()!=5.5)) throw new IllegalStateException("Duplicate or misplaced TeleUse");
                screenshot(mc,"effects-arrival");
            }
            case 7 -> {
                // Give the receiving pad the full 20-tick cooldown.
            }
            case 8 -> {
                if (blueAfter==0) return false;
                checkDust(mc);
                screenshot(mc,"effects-ready");
                // Clear the tagged passenger and its drop behind the backdrop so neither
                // can appear on top of the coke kiln in the next scene.
                commands(mc,"tp @e[tag=ic2_effects] 1.5 78 1.5","kill @e[tag=ic2_effects]",
                        "kill @e[type=item,x=1,y=77,z=1,dx=1,dy=3,dz=1,nbt={Item:{id:\"minecraft:porkchop\"}}]",
                        "fill 4 78 8 12 81 8 air");
            }
            case 9 -> {
                if (playing(mc,CHARGED) || playing(mc,"generators/generator_loop")) return false;
                commands(mc,"time set midnight","fill 1 78 1 15 86 15 air",
                        "fill 1 77 1 15 77 15 smooth_stone","fill 2 78 7 15 80 7 stone_bricks",
                        "fill 2 78 8 15 78 8 smooth_stone","tp @a 8.5 78 15.5 180 1",
                        "setblock 3 79 8 ic2:electric_furnace[facing=south]{ic2Energy:600}",
                        "item replace block 3 79 8 container.0 with minecraft:raw_gold",
                        "setblock 5 79 8 ic2:iron_furnace[facing=east]",
                        "item replace block 5 79 8 container.0 with ic2:tin_dust 3",
                        "item replace block 5 79 8 container.2 with minecraft:coal",
                        "setblock 8 79 6 ic2:batbox[facing=south]{ic2Energy:500}",
                        "setblock 8 79 7 ic2:insulated_tin_cable",
                        "setblock 8 79 8 ic2:luminator_flat[facing=south]",
                        "setblock 8 78 8 redstone_block",
                        "fill 10 78 6 12 80 8 ic2:refractory_bricks","setblock 11 79 7 air",
                        "setblock 11 80 7 ic2:coke_kiln_hatch","setblock 11 78 7 ic2:coke_kiln_grate",
                        "setblock 11 79 8 ic2:coke_kiln[facing=south]",
                        "item replace block 11 80 7 container.0 with minecraft:coal",
                        "setblock 14 79 8 ic2:water_generator[facing=south]",
                        "item replace block 14 79 8 container.0 with minecraft:water_bucket");
            }
            case 10 -> {
                if (!lit(mc,3,"electric_furnace") || !lit(mc,5,"iron_furnace") || !lit(mc,11,"coke_kiln")
                        || heard(ELECTRIC+"start",false)==0 || !playing(mc,"machines/iron_furnace_op")
                        || !light(mc,15,true) || !mill(mc)) return false;
                screenshot(mc,"effects-machines");
                commands(mc,"item replace block 3 79 8 container.0 with minecraft:air","tp @a 8.5 78 12.5 180 1");
            }
            case 11 -> {
                if (heard(ELECTRIC+"stop",false)==0 || playing(mc,ELECTRIC+"loop") ||
                        mc.player.position().distanceTo(Vec3.atCenterOf(LAMP))>4.5) return false;
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(LAMP).add(0,0,-.4),Direction.SOUTH,LAMP,false));
                commands(mc,"item replace block 3 79 8 container.0 with minecraft:raw_gold 3");
            }
            case 12 -> {
                if (heard(ELECTRIC+"start",false)<2 || !light(mc,0,true)) return false;
                commands(mc,"setblock 8 78 8 smooth_stone");
            }
            case 13 -> {
                if (!light(mc,15,true)) return false;
                // Removing the battery leaves a valid support and at most 5 EU in the lamp.
                commands(mc,"setblock 8 79 6 air");
            }
            case 14 -> {
                if (ironFlame==0 || kilnFlame==0 || !light(mc,0,true)) return false;
                if (Boolean.getBoolean("ic2.controlAudio") ? !checkLoopVolume(mc) : !playing(mc,ELECTRIC+"loop")) return false;
                screenshot(mc,"effects-dark");
                commands(mc,"setblock 8 79 6 ic2:batbox[facing=south]{ic2Energy:100}");
            }
            case 15 -> {
                if (!light(mc,15,true)) return false;
                commands(mc,"setblock 8 79 7 air","setblock 14 79 8 air",
                        "item replace block 3 79 8 container.0 with minecraft:air","setblock 5 79 8 air");
            }
            case 16 -> {
                if (heard(ELECTRIC+"stop",false)<2 || playing(mc,ELECTRIC+"loop")
                        || playing(mc,"machines/iron_furnace_op") || !mc.level.getBlockState(MILL).isAir()
                        || !light(mc,0,false)) return false;
                checkGains(mc);
                commands(mc,"setblock 8 78 11 ic2:chargepad_batbox{ic2Energy:4000}",
                        "tp @a 8.5 78.9375 11.5 180 0");
            }
            case 17 -> {
                if (column.isEmpty() || !mc.level.getBlockState(PLATE).getValue(LIT)) return false;
                commands(mc,"tp @a 8.5 78 14.5 180 15");
                evaporate(mc);
            }
            case 18 -> {
                if (mc.level.getBlockState(PLATE).getValue(LIT)) return false;
                screenshot(mc,"effects-pad");
            }
            case 19 -> {
                if (!evaporation.isDone() || column.keySet().stream().anyMatch(Particle::isAlive)) return false;
                evaporation.join();
                checkEvaporation();
                if (lastAge!=61) throw new IllegalStateException("Chargepad expiry at "+lastAge);
                System.out.println("IC2_PAD_PASS dots="+column.size()+" rise=0.02 age=60 expiry=61");
                commands(mc,"tp @a 8.5 78 14.5 180 0","fill 8 79 12 9 79 12 stone",
                        "item replace entity @a weapon.mainhand with ic2:drill");
            }
            case 20 -> {
                if (!mc.player.isCreative() || !aimingDrill(mc)) return false;
                checkDrill(mc,new BlockPos(8,79,12),"minecraft:block.stone.break");
                commands(mc,"gamemode survival @a");
            }
            case 21 -> {
                if (mc.player.isCreative() || !aimingDrill(mc)) return false;
                checkDrill(mc,new BlockPos(9,79,12),"minecraft:block.stone.break");
                if (Boolean.getBoolean("ic2.controlAudio")) {
                    volume.set(0f);
                    try {
                        checkDrill(mc,new BlockPos(8,79,12),null);
                        checkDrill(mc,new BlockPos(9,79,12),"minecraft:block.stone.break");
                    } finally {
                        volume.set(priorVolume);
                    }
                    System.out.println("IC2_MUTED_DRILL_PASS target silent, neighbour unchanged");
                }
                checkDrill(mc,new BlockPos(8,79,12),"ic2:tools/drill/drill_hard");
                commands(mc,"setblock 8 79 12 dirt");
            }
            case 22 -> {
                var dirt = new BlockPos(8,79,12);
                if (!mc.level.getBlockState(dirt).is(net.minecraft.world.level.block.Blocks.DIRT)
                        || !aimingDrill(mc)) return false;
                checkDrill(mc,dirt,"ic2:tools/drill/drill_soft");
                var custom = SoundEvent.createVariableRangeEvent(Identifier.parse("probe:block.custom.break"));
                checkDrill(mc, dirt, "ic2:tools/drill/drill_soft", () ->
                        mc.level.playLocalSound(8.125,79.8,12.25,custom,SoundSource.BLOCKS,1,1,false));
                commands(mc,"gamemode creative @a","fill 8 79 12 9 79 12 air","clear @a");
                System.out.println("IC2_DRILL_PASS hard soft creative off-target custom");
                System.out.println("IC2_EFFECTS_PASS "+counts()+" geiger low/medium/high, scrap, cooldown, "
                        +"furnace, rotor, lamp 15/14 and 0/0");
            }
            case 23 -> startQuietly(mc);
            case 24 -> { if (!checkQuietStart(mc)) return false; }
            default -> throw new IllegalStateException("Unexpected effects step "+step);
        }
        return true;
    }

    boolean tick(Minecraft mc) throws Exception {
        try {
            ++ticks;
            if (focus==null) attach(mc);
            if (!mc.isWindowActive()) focus.invoke(mc.getWindow(),true);
            observe(mc);
            if (delay>0) { delay--; return false; }
            if (++retries>150) throw new IllegalStateException("Effects timeout at "+step+" "+counts()+" sounds="+sounds.size());
            if (!advance(mc)) return false;
            System.out.println("IC2_EFFECTS_STEP "+step+" "+counts());
            retries=0;
            delay=switch(step) {case 0 -> 35; case 5,6,23 -> 0; case 7,13 -> 24; case 9 -> 12; default -> 8;};
            if (step++==(Boolean.getBoolean("ic2.controlAudio") && !muted ? 24 : 22)) {
                finish(mc);
                return true;
            }
            return false;
        } catch (Throwable failure) {
            commands(mc,"setblock 11 78 8 smooth_stone");
            finish(mc);
            throw failure;
        }
    }
}
