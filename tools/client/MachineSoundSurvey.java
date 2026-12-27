package ic2probe;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import static ic2probe.UXProbe.commands;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;

/** Run only behind UXProbe's disposable IC2Review guard. Synthesizes client observations, never a recipe. */
final class MachineSoundSurvey {
    private static final BlockPos MILL=new BlockPos(8,78,5), OVEN=MILL.east(), IRON=MILL.west();
    private static final String OP="macerator_op", RECYCLE="recycler_op", START="electro_furnace/electro_furnace_start",
            STOP="electro_furnace/electro_furnace_stop",
            FIRE="iron_furnace_op", INTERRUPT="interrupt_one";
    private static final String IN_START="induction_furnace/induction_start",
            IN_LOOP="induction_furnace/induction_loop", IN_STOP="induction_furnace/induction_stop";
    private static final String NEAR="tp @a 8.5 78 8.5 180 0", FAR="tp @a 8.5 100 8.5 180 0";
    private final Map<BlockPos,Block> inserted=new HashMap<>();
    private record Request(SoundInstance voice, boolean loop, float gain) {}
    private final List<Request> calls=new ArrayList<>();
    private int step, elapsed, total;
    private static final BlockPos SAFE=MILL.east(2);
    private int chestSounds;
    private static final BlockPos MASS=MILL.north();
    private final List<Integer> solos=new ArrayList<>();
    private final Map<SoundInstance,Boolean> soloVoices=new java.util.IdentityHashMap<>();
    private int massStart;
    private final List<SoundInstance> amplifiers=new ArrayList<>(), matterLoops=new ArrayList<>();
    private final List<SoundInstance> reactors=new ArrayList<>(), counters=new ArrayList<>();
    private void reactor(int main,int extra,String band) {
        if (reactors.size()!=main || counters.size()!=extra
                || band!=null && !counters.getLast().getIdentifier().getPath().endsWith("geiger_"+band+"_eu"))
            throw new IllegalStateException("Reactor step="+step+" main="+reactors.size()+" counts="+counters.size()+" expected="+band);
    }
    private void reactorQuiet() {
        for (var sound:List.of(reactors.getLast(),counters.getLast()))
            if (!(sound instanceof net.minecraft.client.resources.sounds.TickableSoundInstance voice) || !voice.isStopped())
                throw new IllegalStateException("Reactor sound still active "+step);
    }
    private void reactorEvent(Minecraft mc,int id,int data) {
        if (!mc.level.getBlockEntity(OVEN).triggerEvent(id,data)) throw new IllegalStateException("Rejected "+id+"/"+data);
    }
    private void matter(int main,int extra) {
        if (matterLoops.size()!=main || amplifiers.size()!=extra)
            throw new IllegalStateException("Matter step="+step+" main="+matterLoops.size()+" scrap="+amplifiers.size());
    }
    private void amplifierStopped() {
        if (!(amplifiers.getLast() instanceof net.minecraft.client.resources.sounds.TickableSoundInstance voice)
                || !voice.isStopped()) throw new IllegalStateException("Still playing amplifier "+step);
    }
    private void matterEvent(Minecraft mc,int code) {
        if (!mc.level.getBlockEntity(OVEN).triggerEvent(117,code)) throw new IllegalStateException("Rejected 117/"+code);
    }
    private void matterView(Minecraft mc,int code) {
        var tag=new net.minecraft.nbt.CompoundTag();
        tag.putByte("ic2MatterAudio",(byte)code);
        var tile=mc.level.getBlockEntity(OVEN);
        tile.loadCustomOnly(net.minecraft.world.level.storage.TagValueInput.create(
                net.minecraft.util.ProblemReporter.DISCARDING,mc.level.registryAccess(),tag));
    }
    private boolean massLit=true;

    private void massPower(Minecraft mc,boolean lit) {
        massLit=lit;
        mc.level.setBlock(MASS,mc.level.getBlockState(MASS).setValue(LIT,lit),Block.UPDATE_CLIENTS);
        if (lit) massStart=total;
    }
    private void massCount(int expected) {
        if (solos.size()!=expected) throw new IllegalStateException("Expected "+expected+" scrap cues at "+(total-massStart)+" got "+solos);
    }
    private void massPhase(int index,int expected) {
        // The sound listener and this survey may run in either order on CLIENT_POST.
        if (Math.abs(solos.get(index)-expected)>1) throw new IllegalStateException("Wrong scrap phase "+solos);
    }
    private static float angle(Minecraft mc) {
        try {
            var field=ic2.port.devices.DeviceEntity.class.getDeclaredField("door");
            field.setAccessible(true);
            var door=(ic2.port.devices.SafeDoor)field.get(mc.level.getBlockEntity(SAFE));
            return door.angle(1f);
        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
    }
    private void hinge(Minecraft mc,int openTicks) {
        float t=openTicks/10f;
        float actual=angle(mc);
        if (!Float.isFinite(actual) || Math.abs(actual+90*t*t*t)>.001f || chestSounds!=0)
            throw new IllegalStateException("Safe step="+openTicks+" angle="+actual+" sounds="+chestSounds);
    }
    private final SoundEventListener listener=(voice,event,range,loaded)-> {
        String id=voice.getIdentifier().toString();
        if (id.equals("minecraft:block.chest.open") || id.equals("minecraft:block.chest.close")) chestSounds++;
        if (id.equals("ic2:generators/mass_fabricator/mass_fab_scrap_solo")
                && BlockPos.containing(voice.getX(),voice.getY(),voice.getZ()).equals(MASS)) {
            if (soloVoices.put(voice,true)!=null) return;
            if (voice.isLooping() || !(voice.getVolume()>0)) throw new IllegalStateException("Bad scrap voice");
            solos.add(total-massStart);
            System.out.println("IC2_SCRAP_REQUEST step="+step+" phase="+(total-massStart));
        }
        if (id.startsWith("ic2:generators/nuclear_reactor/")
                && BlockPos.containing(voice.getX(),voice.getY(),voice.getZ()).equals(OVEN)) {
            if (!voice.isLooping() || !(voice.getVolume()>0)) throw new IllegalStateException("Bad reactor voice");
            var list=id.endsWith("/nuclear_reactor_loop") ? reactors : counters;
            if (list.stream().noneMatch(v->v==voice)) list.add(voice);
        }
        if (id.startsWith("ic2:generators/mass_fabricator/")
                && BlockPos.containing(voice.getX(),voice.getY(),voice.getZ()).equals(OVEN)) {
            if (!voice.isLooping() || !(voice.getVolume()>0)) throw new IllegalStateException("Bad matter generator voice");
            var list=id.endsWith("/mass_fab_loop") ? matterLoops : amplifiers;
            if (list.stream().noneMatch(v->v==voice)) {
                list.add(voice);
                System.out.println("IC2_MATTER_REQUEST step="+step+" tick="+total+" "+id);
            }
        }
        if (id.startsWith("ic2:machines/")) {
            var source=BlockPos.containing(voice.getX(),voice.getY(),voice.getZ());
            if (!source.equals(MILL) && !source.equals(IRON) && !source.equals(OVEN)) {
                System.out.println("IC2_OTHER_MACHINE "+id+" at "+source);
                return;
            }
            // SoundEngine notifies listeners again for an already playing loop every ten ticks.
            if (voice.isLooping() && calls.stream().anyMatch(earlier -> earlier.voice == voice)) {
                System.out.println("IC2_MACHINE_LOOP_UPDATE tick="+total+" "+id);
                return;
            }
            calls.add(new Request(voice,voice.isLooping(),voice.getVolume()));
            String marker=id.startsWith("ic2:machines/induction_furnace/") ? "IC2_INDUCTION_REQUEST" : "IC2_MACHINE_REQUEST";
            System.out.println(marker+" step="+step+" tick="+total+" "+voice.getIdentifier()
                    +" at="+source+" loop="+voice.isLooping()+" gain="+voice.getVolume());
        }
    };

    private boolean at(Minecraft mc,int y) {
        return mc.player.position().distanceToSqr(8.5,y,8.5)<.01;
    }
    private void insert(Minecraft mc,BlockPos pos,String id) {
        var block=BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:"+id)).orElseThrow();
        if (!mc.level.isEmptyBlock(pos)) throw new IllegalStateException("Occupied fixture "+pos);
        inserted.put(pos,block);
        mc.level.setBlock(pos,block.defaultBlockState().setValue(LIT,true),Block.UPDATE_CLIENTS);
        checkTiles(mc);
    }
    private void checkTiles(Minecraft mc) {
        inserted.forEach((pos,block)->{
            var tile=mc.level.getBlockEntity(pos);
            if (tile==null || tile.isRemoved() || !tile.getBlockState().is(block) || tile.getBlockState().getValue(LIT)!=(pos.equals(MASS) ? massLit : step!=22 || !pos.equals(SAFE)))
                throw new IllegalStateException("Missing active test tile "+pos+" tick="+total);
        });
    }
    private void remove(Minecraft mc,BlockPos pos) {
        var block=inserted.remove(pos);
        if (block!=null && mc.level.getBlockState(pos).is(block))
            mc.level.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
    }
    private void send(Minecraft mc,BlockPos pos,int code) {
        if (!mc.level.getBlockEntity(pos).triggerEvent(114,code))
            throw new IllegalStateException("Rejected machine event "+pos+" code="+code);
    }
    private void induction(Minecraft mc,int code) {
        if (!mc.level.getBlockEntity(OVEN).triggerEvent(118,code))
            throw new IllegalStateException("Rejected induction event "+code);
    }
    private void expect(String... paths) {
        var actual=calls.stream().map(s->s.voice.getIdentifier().getPath().substring("machines/".length())).toList();
        if (!actual.equals(List.of(paths))) throw new IllegalStateException("step="+step+" expected="+List.of(paths)+" received="+actual);
        for (int i=0;i<paths.length;i++) {
            var s=calls.get(i);
            if (s.loop!=(paths[i].equals(FIRE) || paths[i].equals(IN_LOOP)) || !(s.gain>0))
                throw new IllegalStateException("Wrong loop or gain "+s.voice.getIdentifier());
        }
    }
    private void stopped(int index) {
        if (!(calls.get(index).voice instanceof net.minecraft.client.resources.sounds.TickableSoundInstance loop)
                || !loop.isStopped()) throw new IllegalStateException("Still playing induction loop "+index);
    }
    private static Object read(Object object,String key) {
        try {
            var field=object.getClass().getDeclaredField(key);
            field.setAccessible(true);
            return field.get(object);
        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
    }
    private static Object massExtra() {
        try {
            var field=ic2.port.audio.MachineAudioClient.class.getDeclaredField("instance");
            field.setAccessible(true);
            var sites=(Map<?,?>)read(field.get(null),"sites");
            return read(sites.get(MASS),"extra");
        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
    }
    private static int scrapPhase(Minecraft mc) {
        return (int)read(mc.level.getBlockEntity(MASS),"clientScrapTicks");
    }
    private void cleanup(Minecraft mc) {
        mc.getSoundManager().removeListener(listener);
        for (var pos:List.copyOf(inserted.keySet())) remove(mc,pos);
        for (var s:calls) mc.getSoundManager().stop(s.voice);
    }
    // Directly sample the sound engine's listener ray before installing any test machines.
    private void obstacles(Minecraft mc) throws ReflectiveOperationException {
        var type=ic2.port.audio.MachineAudioClient.class;
        var field=type.getDeclaredField("instance");
        field.setAccessible(true);
        var audio=field.get(null);
        var ray=type.getDeclaredMethod("gain",net.minecraft.world.phys.Vec3.class,net.minecraft.world.phys.Vec3.class);
        ray.setAccessible(true);
        var listener=net.minecraft.world.phys.Vec3.atCenterOf(MILL.south(3));
        var origin=net.minecraft.world.phys.Vec3.atCenterOf(MILL);
        var wall=MILL.south();
        var original=mc.level.getBlockState(wall);
        if (!original.isAir()) throw new IllegalStateException("Occupied obstacle test "+wall);
        float free=(float)ray.invoke(audio,listener,origin);
        if (!Float.isFinite(free) || !(free>.1f)) throw new IllegalStateException("No attenuation on test ray "+free);
        int checks=0;
        List<String> differences=new ArrayList<>();
        try {
            for (Block block:List.of(Blocks.STONE,Blocks.JUKEBOX,Blocks.SLIME_BLOCK,Blocks.BARRIER,Blocks.SPAWNER,
                    Blocks.GLASS,Blocks.PISTON,Blocks.STICKY_PISTON,Blocks.OBSERVER,Blocks.REDSTONE_BLOCK,
                    Blocks.SEA_LANTERN,Blocks.GLOWSTONE,Blocks.TNT,Blocks.SNOW,Blocks.SNOW_BLOCK)) {
                boolean dense=block==Blocks.STONE || block==Blocks.JUKEBOX || block==Blocks.SLIME_BLOCK || block==Blocks.BARRIER
                        || block==Blocks.SPAWNER || block==Blocks.SNOW_BLOCK;
                for (var state:block.getStateDefinition().getPossibleStates()) {
                    mc.level.setBlock(wall,state,Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    if (mc.level.getBlockState(wall)!=state) throw new IllegalStateException("Cannot install "+state);
                    float actual=(float)ray.invoke(audio,listener,origin);
                    if (!Float.isFinite(actual) || Math.abs(actual-free*(dense?.6f:.8f))>1.e-6f)
                        differences.add(state+"="+actual/free);
                    checks++;
                }
            }
            for (String id:List.of("foam","reinforced_foam","batbox","mfsu","mining_pipe","bronze_pipe_tiny",
                    "copper_cable","detector_cable","splitter_cable")) {
                var block=BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:"+id)).orElseThrow();
                boolean cable=id.endsWith("_cable");
                int cases=cable?3:id.equals("mining_pipe")?2:1;
                for (int i=0;i<cases;i++) {
                    var state=block.defaultBlockState();
                    if (id.equals("mining_pipe"))
                        state=state.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.TIP,i==1);
                    mc.level.setBlock(wall,state,Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    if (mc.level.getBlockState(wall)!=state) throw new IllegalStateException("Cannot install "+state);
                    if (cable) {
                        var wire=(ic2.port.energy.WireEntity)mc.level.getBlockEntity(wall);
                        var tag=new net.minecraft.nbt.CompoundTag();
                        tag.putInt("ic2Foam",i);
                        wire.loadCustomOnly(net.minecraft.world.level.storage.TagValueInput.create(
                                net.minecraft.util.ProblemReporter.DISCARDING,mc.level.registryAccess(),tag));
                        if (wire.isFoamed()!=(i>0)) throw new IllegalStateException("Cable coating "+id+" "+i);
                    }
                    boolean dense=switch(id) {
                        case "mining_pipe","copper_cable","detector_cable","splitter_cable" -> i>0;
                        case "bronze_pipe_tiny" -> false;
                        default -> true;
                    };
                    float actual=(float)ray.invoke(audio,listener,origin);
                    if (!Float.isFinite(actual) || Math.abs(actual-free*(dense?.6f:.8f))>1.e-6f)
                        differences.add(id+"."+i+"="+actual/free);
                    checks++;
                }
            }
        } finally {
            mc.level.setBlock(wall,original,Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        System.out.println("IC2_OBSTACLES blocks=24 states="+checks+" mismatch="+differences.size()+" free="+free);
        if (!differences.isEmpty()) throw new IllegalStateException("Incorrect attenuation "+differences);
        if ((float)ray.invoke(audio,listener,origin)!=free) throw new IllegalStateException("Obstacle cleanup");
    }

    boolean tick(Minecraft mc) {
        try {
            if (++total>1450) throw new IllegalStateException("Timeout step="+step+" player="+mc.player.position());
            checkTiles(mc);
            ++elapsed;
            switch(step) {
                case 0 -> commands(mc,"gamemode creative @a","fill 5 78 3 11 103 10 air",
                        "fill 5 77 3 11 77 10 stone","fill 7 99 7 9 99 9 stone",NEAR);
                case 1 -> {
                    if (!at(mc,78) || !mc.level.getBlockState(new BlockPos(8,99,8)).is(Blocks.STONE) || elapsed<10) return false;
                    try { obstacles(mc); }
                    catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
                    mc.getSoundManager().addListener(listener);
                    insert(mc,MILL,"macerator");
                    insert(mc,OVEN,"electric_furnace");
                    insert(mc,IRON,"iron_furnace");
                }
                case 2 -> {
                    if (elapsed<12) return false; // Two complete five-tick scans. No START for either processing machine.
                    expect(FIRE);
                    remove(mc,IRON);
                    send(mc,MILL,2);
                    send(mc,OVEN,2);
                }
                case 3 -> {
                    if (elapsed<3) return false;
                    expect(FIRE);
                    send(mc,OVEN,3); // Legacy STOP is independent of whether the listener received START.
                }
                case 4 -> {
                    if (elapsed<3) return false;
                    expect(FIRE,STOP);
                    remove(mc,OVEN);
                    commands(mc,FAR);
                }
                case 5 -> {
                    if (!at(mc,100)) return false;
                    expect(FIRE,STOP);
                    send(mc,MILL,0); // Within horizontal event range, outside 19.2 by height.
                }
                case 6 -> {
                    if (elapsed<4) return false;
                    expect(FIRE,STOP);
                    commands(mc,NEAR);
                }
                case 7 -> {
                    if (!at(mc,78)) return false;
                }
                case 8 -> {
                    if (elapsed<4) return false;
                    expect(FIRE,STOP,OP);
                    commands(mc,FAR);
                }
                case 9 -> { if (!at(mc,100)) return false; }
                case 10 -> {
                    if (elapsed<4) return false;
                    expect(FIRE,STOP,OP);
                    commands(mc,NEAR);
                }
                case 11 -> { if (!at(mc,78)) return false; }
                case 12 -> {
                    if (elapsed<4) return false;
                    expect(FIRE,STOP,OP,OP);
                    commands(mc,FAR);
                }
                case 13 -> { if (!at(mc,100)) return false; }
                case 14 -> {
                    if (elapsed<4) return false;
                    send(mc,MILL,2); // FINISH while culled, still lit for consecutive cycles.
                }
                case 15 -> {
                    if (elapsed<3) return false;
                    commands(mc,NEAR);
                }
                case 16 -> { if (!at(mc,78)) return false; }
                case 17 -> {
                    if (elapsed<8) return false;
                    expect(FIRE,STOP,OP,OP);
                    send(mc,MILL,0);
                }
                case 18 -> {
                    if (elapsed<3) return false;
                    expect(FIRE,STOP,OP,OP,OP);
                    send(mc,MILL,1);
                }
                case 19 -> {
                    if (elapsed<3) return false;
                    expect(FIRE,STOP,OP,OP,OP,INTERRUPT);
                    insert(mc,OVEN,"electric_furnace");
                    send(mc,OVEN,0);
                }
                case 20 -> {
                    if (calls.size()<7) return false;
                    expect(FIRE,STOP,OP,OP,OP,INTERRUPT,START);
                    remove(mc,OVEN);
                    remove(mc,MILL);
                    insert(mc,SAFE,"personal_chest");
                    hinge(mc,0);
                }
                case 21 -> {
                    hinge(mc,elapsed);
                    if (elapsed<10) return false;
                    mc.level.setBlock(SAFE,mc.level.getBlockState(SAFE).setValue(LIT,false),Block.UPDATE_CLIENTS);
                }
                case 22 -> {
                    hinge(mc,10-elapsed);
                    if (elapsed<10) return false;
                    System.out.println("IC2_SAFE_PASS opening=10 closing=10 sounds=0");
                    expect(FIRE,STOP,OP,OP,OP,INTERRUPT,START);
                    remove(mc,SAFE);
                    insert(mc,MILL,"recycler");
                    send(mc,MILL,0);
                }
                case 23 -> {
                    if (calls.size()<8 || mc.getSoundManager().isActive(calls.get(7).voice)) return false;
                    expect(FIRE,STOP,OP,OP,OP,INTERRUPT,START,RECYCLE);
                    send(mc,MILL,0); // Duplicate START after physical EOF.
                }
                case 24 -> {
                    if (elapsed<6) return false;
                    expect(FIRE,STOP,OP,OP,OP,INTERRUPT,START,RECYCLE);
                    commands(mc,FAR);
                }
                case 25 -> {
                    if (!at(mc,100) || elapsed<5) return false;
                    commands(mc,NEAR);
                }
                case 26 -> {
                    if (!at(mc,78) || elapsed<6) return false;
                    expect(FIRE,STOP,OP,OP,OP,INTERRUPT,START,RECYCLE,RECYCLE);
                    send(mc,MILL,2);
                    send(mc,MILL,0);
                }
                case 27 -> {
                    if (elapsed<4) return false;
                    expect(FIRE,STOP,OP,OP,OP,INTERRUPT,START,RECYCLE,RECYCLE,RECYCLE);
                    send(mc,MILL,2);
                    System.out.println("IC2_OPERATION_EOF_PASS duplicate=0 reactivated=1 newCycle=1");
                    remove(mc,MILL);
                    for (var s:calls) mc.getSoundManager().stop(s.voice);
                    calls.clear();
                    insert(mc,OVEN,"induction_furnace");
                }
                case 28 -> {
                    if (elapsed<12) return false;
                    expect();
                    induction(mc,0); // Last batch, no START received.
                }
                case 29 -> {
                    if (elapsed<4) return false;
                    expect(IN_STOP);
                    induction(mc,1);
                }
                case 30 -> {
                    if (calls.size()<3) return false;
                    expect(IN_STOP,IN_START,IN_LOOP);
                    induction(mc,1); // Seamless second batch or an older server's running update.
                }
                case 31 -> {
                    if (elapsed<8) return false;
                    expect(IN_STOP,IN_START,IN_LOOP);
                    commands(mc,"fill 7 119 7 9 119 9 stone","tp @a 8.5 120 8.5 180 0");
                }
                case 32 -> { if (!at(mc,120)) return false; }
                case 33 -> {
                    if (elapsed<8) return false;
                    expect(IN_STOP,IN_START,IN_LOOP);
                    commands(mc,NEAR);
                }
                case 34 -> { if (!at(mc,78)) return false; }
                case 35 -> {
                    if (elapsed<8) return false;
                    expect(IN_STOP,IN_START,IN_LOOP,IN_LOOP);
                    remove(mc,OVEN);
                }
                case 36 -> {
                    if (elapsed<4) return false;
                    insert(mc,OVEN,"induction_furnace");
                }
                case 37 -> {
                    if (elapsed<12) return false;
                    expect(IN_STOP,IN_START,IN_LOOP,IN_LOOP);
                    induction(mc,0);
                }
                case 38 -> {
                    if (elapsed<4) return false;
                    expect(IN_STOP,IN_START,IN_LOOP,IN_LOOP,IN_STOP);
                    commands(mc,"fill 29 77 7 31 77 9 stone","tp @a 30.5 78 8.5 180 0");
                }
                case 39 -> {
                    if (mc.player.position().distanceToSqr(30.5,78,8.5)>=.01) return false;
                    induction(mc,1); // X delta 21. Vanilla broadcasts to 64, IC2 accepts events only to 20.
                }
                case 40 -> {
                    if (elapsed<8) return false;
                    commands(mc,NEAR);
                }
                case 41 -> { if (!at(mc,78)) return false; }
                case 42 -> {
                    if (elapsed<80) return false;
                    expect(IN_STOP,IN_START,IN_LOOP,IN_LOOP,IN_STOP);
                    calls.clear();
                    induction(mc,1);
                }
                case 43 -> {
                    if (calls.size()<2) return false;
                    expect(IN_START,IN_LOOP);
                    induction(mc,0);
                    induction(mc,1); // No intervening client tick.
                }
                case 44 -> {
                    if (calls.size()<5) return false;
                    expect(IN_START,IN_LOOP,IN_STOP,IN_START,IN_LOOP);
                    stopped(1);
                    var before=mc.level.getBlockEntity(OVEN);
                    remove(mc,OVEN);
                    insert(mc,OVEN,"induction_furnace");
                    if (before==mc.level.getBlockEntity(OVEN)) throw new IllegalStateException("Same tile");
                }
                case 45 -> {
                    if (elapsed<12) return false;
                    stopped(4);
                    expect(IN_START,IN_LOOP,IN_STOP,IN_START,IN_LOOP);
                    System.out.println("IC2_INDUCTION_EDGES_PASS restart=1 replaced=1 inherited=0");
                    System.out.println("IC2_INDUCTION_PASS late=0 start=1 loops=2 stop=2 outside=0");
                    remove(mc,OVEN);
                    commands(mc,"tp @a 8.5 120 8.5 180 0");
                }
                case 46 -> {
                    if (!at(mc,120)) return false;
                    insert(mc,MASS,"mass_fabricator");
                    massStart=total; // First loading happens beyond the entire normal scan sphere.
                }
                case 47 -> {
                    if (elapsed<46) return false;
                    massCount(0);
                    commands(mc,NEAR);
                }
                case 48 -> { if (!at(mc,78)) return false; }
                case 49 -> {
                    if (elapsed<6) return false;
                    massCount(1);
                    if (solos.getFirst()<46 || solos.getFirst()>=80) throw new IllegalStateException("Late scrap "+solos);
                }
                case 50 -> {
                    if (total-massStart<85) return false;
                    massCount(2);
                    massPhase(1,82);
                    commands(mc,FAR); // Outside hearing but within scan range.
                }
                case 51 -> { if (!at(mc,100)) return false; }
                case 52 -> {
                    if (elapsed<5) return false;
                    massCount(2);
                    var extra=massExtra();
                    if (read(extra,"file")==null || !(boolean)read(extra,"culled"))
                        throw new IllegalStateException("Expected a culled scrap source");
                    ic2.port.audio.AudioContent.fabricatorScrap(mc.level,MASS,mc.level.getBlockState(MASS));
                    if (!(boolean)read(extra,"culled")) throw new IllegalStateException("Lost scrap cull priority");
                    commands(mc,NEAR);
                }
                case 53 -> { if (!at(mc,78)) return false; }
                case 54 -> {
                    if (elapsed<6) return false;
                    massCount(3);
                    if (solos.get(2)>=121) throw new IllegalStateException("Missed activation "+solos);
                }
                case 55 -> {
                    if (total-massStart<126) return false;
                    massCount(4);
                    massPhase(3,123);
                    if (scrapPhase(mc)!=40) return false;
                    massPower(mc,false);
                    massPower(mc,true);
                    if (scrapPhase(mc)!=0 || read(massExtra(),"file")!=null)
                        throw new IllegalStateException("Scrap chain survived a rapid restart");
                }
                case 56 -> {
                    if (elapsed==1) {
                        if (scrapPhase(mc)!=1) throw new IllegalStateException("Wrong restart phase "+scrapPhase(mc));
                        massPower(mc,false);
                    }
                    if (elapsed<46) return false;
                    massCount(4);
                    System.out.println("IC2_SCRAP_EDGES_PASS rapid=1 held=true");
                    massPower(mc,true);
                }
                case 57 -> {
                    if (elapsed<44) return false;
                    massCount(5);
                    massPhase(4,41);
                    System.out.println("IC2_SCRAP_PASS late=1 reactivate=1 repeat=41 reset=41 phases="+solos);
                    remove(mc,MASS);
                    insert(mc,OVEN,"matter_generator");
                    matterView(mc,2); // Initial chunk snapshot, no 117.
                }
                case 58 -> {
                    if (elapsed<8) return false;
                    matter(1,1);
                    matterEvent(mc,2); // Repeated heartbeat from an older server.
                }
                case 59 -> {
                    if (elapsed<4) return false;
                    matter(1,1);
                    commands(mc,"tp @a 8.5 120 8.5 180 0");
                }
                case 60 -> { if (!at(mc,120)) return false; }
                case 61 -> {
                    if (elapsed<8) return false;
                    commands(mc,NEAR);
                }
                case 62 -> { if (!at(mc,78)) return false; }
                case 63 -> {
                    if (elapsed<8) return false;
                    matter(2,2);
                    matterEvent(mc,1);
                }
                case 64 -> {
                    if (elapsed<4) return false;
                    matter(2,2);
                    amplifierStopped();
                    matterEvent(mc,2);
                }
                case 65 -> {
                    if (elapsed<4) return false;
                    matter(2,3);
                    remove(mc,OVEN);
                    insert(mc,OVEN,"matter_generator"); // Old server, no tag, no inherited amplifier.
                }
                case 66 -> {
                    if (elapsed<10) return false;
                    matter(3,3);
                    matterEvent(mc,2);
                }
                case 67 -> {
                    if (elapsed<4) return false;
                    matter(3,4);
                    matterView(mc,127); // Invalid snapshot cannot turn on amplification.
                }
                case 68 -> {
                    if (elapsed<6) return false;
                    matter(3,4);
                    amplifierStopped();
                    System.out.println("IC2_MATTER_SYNC_PASS initial=2 recovered=2 old=1 inherited=0");
                    remove(mc,OVEN);
                    insert(mc,OVEN,"nuclear_reactor");
                    reactorEvent(mc,120,1); // Placement marker alone must not start a voice.
                }
                case 69 -> {
                    if (elapsed<7) return false;
                    reactor(0,0,null);
                    reactorEvent(mc,115,1);
                }
                case 70 -> {
                    if (elapsed<4) return false;
                    reactor(1,1,"low");
                    commands(mc,"tp @a 8.5 126 8.5 180 0");
                }
                case 71 -> { if (!at(mc,126)) return false; }
                case 72 -> {
                    if (elapsed<4) return false;
                    reactorQuiet();
                    commands(mc,NEAR);
                }
                case 73 -> { if (!at(mc,78)) return false; }
                case 74 -> {
                    if (elapsed<3) return false;
                    reactor(2,2,"low");
                    reactorEvent(mc,115,2);
                }
                case 75 -> {
                    if (elapsed<4) return false;
                    reactor(2,3,"med");
                    commands(mc,"tp @a 8.5 158 8.5 180 0");
                }
                case 76 -> { if (!at(mc,158)) return false; }
                case 77 -> {
                    if (elapsed<27) return false;
                    reactorQuiet();
                    if (mc.level.getBlockEntity(OVEN).triggerEvent(120,4)) throw new IllegalStateException("Invalid band");
                }
                case 78 -> {
                    if (elapsed<5) return false;
                    reactor(2,3,"med");
                    commands(mc,NEAR);
                }
                case 79 -> { if (!at(mc,78)) return false; }
                case 80 -> {
                    if (elapsed<3) return false;
                    reactor(3,4,"med"); // Unchanged for longer than an old server's retention.
                    reactorEvent(mc,120,3);
                    reactorEvent(mc,120,3);
                }
                case 81 -> {
                    if (elapsed<4) return false;
                    reactor(3,5,"high");
                    reactorEvent(mc,120,0);
                }
                case 82 -> {
                    if (elapsed<4) return false;
                    reactorQuiet();
                    remove(mc,OVEN);
                    insert(mc,OVEN,"nuclear_reactor");
                }
                case 83 -> {
                    if (elapsed<7) return false;
                    reactor(3,5,null);
                    reactorEvent(mc,115,1);
                }
                case 84 -> {
                    if (elapsed<4) return false;
                    reactor(4,6,"low");
                    commands(mc,"tp @a 8.5 158 8.5 180 0");
                }
                case 85 -> { if (!at(mc,158)) return false; }
                case 86 -> {
                    if (elapsed<30) return false;
                    reactorQuiet();
                    commands(mc,NEAR);
                }
                case 87 -> { if (!at(mc,78)) return false; }
                case 88 -> {
                    if (elapsed<8) return false;
                    reactor(4,6,null);
                    reactorEvent(mc,115,2);
                }
                case 89 -> {
                    if (elapsed<4) return false;
                    reactor(5,7,"med");
                    remove(mc,OVEN);
                    insert(mc,OVEN,"nuclear_reactor");
                }
                case 90 -> {
                    if (elapsed<8) return false;
                    reactorQuiet();
                    reactor(5,7,null);
                    var cap=new net.minecraft.nbt.CompoundTag();
                    cap.putBoolean("ic2ReactorBands",true);
                    mc.level.getBlockEntity(OVEN).loadCustomOnly(net.minecraft.world.level.storage.TagValueInput.create(
                            net.minecraft.util.ProblemReporter.DISCARDING,mc.level.registryAccess(),cap));
                }
                case 91 -> {
                    if (elapsed<7) return false;
                    reactor(5,7,null); // A tag alone never starts a sound.
                    reactorEvent(mc,115,3);
                }
                case 92 -> {
                    if (elapsed<4) return false;
                    reactor(6,8,"high");
                    commands(mc,"tp @a 8.5 158 8.5 180 0");
                }
                case 93 -> { if (!at(mc,158)) return false; }
                case 94 -> {
                    if (elapsed<27) return false;
                    reactorQuiet();
                    commands(mc,NEAR);
                }
                case 95 -> { if (!at(mc,78)) return false; }
                case 96 -> {
                    if (elapsed<4) return false;
                    reactor(7,9,"high");
                    System.out.println("IC2_REACTOR_RETURN_PASS near=low far=high stale=0 replaced=0 fresh=1 tag=1");
                    cleanup(mc);
                    return true;
                }
                default -> throw new AssertionError(step);
            }
            System.out.println("IC2_MACHINE_STEP "+step+" ticks="+elapsed+" requests="+calls.size());
            step++;elapsed=0;
            return false;
        } catch (RuntimeException | Error problem) {
            cleanup(mc);
            throw problem;
        }
    }
}
