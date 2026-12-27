package ic2.port.audio;

import dev.architectury.event.events.client.ClientPlayerEvent;
import dev.architectury.event.events.client.ClientTickEvent;
import dev.architectury.platform.Platform;
import ic2.port.config.AudioVolumeFile;
import ic2.port.config.ExperimentalConfig;
import ic2.port.energy.WireEntity;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;

/** Client-only sources. Track loaded block entities by position, without retaining removed tiles. */
public final class MachineAudioClient {
    private final Map<BlockPos, Site> sites = new HashMap<>();
    private final Queue<Channel> audible = new PriorityQueue<>(Channel::comparePriority);
    private static MachineAudioClient instance;
    private AudioPlan.Settings settings = AudioContent.settings();
    private final boolean configured = ExperimentalConfig.flag("audio/enabled", true) && settings.sourceCount() > 6;
    private boolean saveWarning;
    private final EquipmentAudio equipment = new EquipmentAudio();
    private ClientLevel level;
    private int ticks;

    public static void register() {
        ic2.port.devices.ChargepadParticle.register();
        var client = new MachineAudioClient();
        instance = client;
        AudioContent.listener = client::event;
        AudioContent.distantReactor = client::distantReactor;
        AudioContent.fabricatorStop = tile -> {
            var site = client.sites.get(tile.getBlockPos());
            if (site != null && site.owner != null && site.owner.refersTo(tile))
                site.stop(Minecraft.getInstance().getSoundManager());
        };
        AudioContent.saberListener = () -> {
            var mc = Minecraft.getInstance();
            if (mc.isSameThread() && mc.player != null && client.configured)
                client.equipment.saberMining(mc.player, mc.getSoundManager(), client.settings);
        };
        ClientTickEvent.CLIENT_POST.register(client::tick);
        ClientPlayerEvent.CLIENT_PLAYER_QUIT.register(player -> client.clear(Minecraft.getInstance().getSoundManager()));
    }

    static AudioPlan.Settings currentSettings() {
        return instance == null ? AudioContent.settings() : instance.settings;
    }

    static boolean configured() {
        return instance != null && instance.configured;
    }

    public static OptionInstance<Float> volumeOption() {
        if (!configured()) return null;
        return VolumeSlider.create((float)instance.settings.volume(), instance::changeVolume);
    }

    private void changeVolume(float volume) {
        settings = new AudioPlan.Settings(configured, volume, settings.fadeDistance(), settings.sourceCount());
        try {
            AudioVolumeFile.save(Platform.getConfigFolder(), volume);
            saveWarning = false;
        } catch (IOException | SecurityException error) {
            if (!saveWarning) System.getLogger("ic2.audio").log(System.Logger.Level.WARNING,
                    "IC2 volume changed for this session only", error);
            saveWarning = true;
        }
    }

    private void clear(SoundManager manager) {
        sites.values().forEach(site -> site.stop(manager));
        sites.clear();
        equipment.reset(manager);
        audible.clear();
        level = null;
        ticks = 0;
    }

    private void distantReactor(Level world, BlockPos pos, BlockState state, int band) {
        if (world != level || world != Minecraft.getInstance().level) return;
        var site = sites.get(pos);
        // No synthetic start on chunk load. Only correct a previous 115 for this exact reactor.
        if (site == null || !site.observed115) return;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || !site.matches(state, chunk.getBlockEntities().get(pos))) return;
        site.band = band;
        site.bandUpdates = true;
    }

    private void event(Level world, BlockPos pos, BlockState state, int code) {
        var client = Minecraft.getInstance();
        if (world != client.level || client.player == null) return;
        if (level != world) {
            clear(client.getSoundManager());
            level = client.level;
        }
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        var tile = chunk == null ? null : chunk.getBlockEntities().get(pos);
        var site = observe(pos, state, tile, client.getSoundManager());
        if (site == null) return;
        switch (site.name) {
            case "nuclear_reactor" -> {
                site.signal = code;
                site.observed115 = true;
                site.bandUpdates = tile instanceof ic2.port.reactor.ReactorEntity reactor && reactor.hasBandUpdates();
                site.band = code & 3;
                site.last115 = ticks;
                site.outside115 = false;
            }
            case "matter_generator" -> site.signal = code;
            case "mass_fabricator" -> {
                if (configured) {
                    // Legacy stop/play keeps the priority penalty of an already culled source.
                    boolean held = site.extra.file != null && site.extra.culled;
                    site.extra.set(client.getSoundManager(), AudioPlan.SCRAP, false);
                    site.extra.culled = held;
                }
            }
            case "induction_furnace" -> {
                if (configured && site.inEventRange(client.player.position()))
                    site.induction(client.getSoundManager(), settings, AudioPlan.inductionEvent(code));
            }
            case "teleporter" -> {
                site.signal = code & ~AudioPlan.FLASH;
                if ((code & AudioPlan.FLASH) != 0) {
                    MachineParticles.teleport(level, pos, false, 20);
                    if (code == AudioPlan.FLASH && settings.enabled() && site.inEventRange(client.player.position())) {
                        // 2.8.222 plays once for the tile and once for its AudioPosition,
                        // both centred on the sending pad.
                        for (int i = 0; i < 2; i++)
                            OneShot.play(client.getSoundManager(), AudioPlan.TELE_USE,
                                    Vec3.atCenterOf(pos), settings);
                    }
                }
            }
            default -> {
                // In 2.8.222 the server sends standard machine events within 20 blocks horizontally.
                if (site.inEventRange(client.player.position())) {
                    // A finish and a new start can arrive between two client ticks.
                    if (site.operation != null && (code == AudioPlan.FINISHED || code == AudioPlan.INTERRUPTED))
                        site.main.set(client.getSoundManager(), null, false);
                    site.event = AudioPlan.mergeEvent(site.name, site.event, code);
                }
            }
        }
    }

    private Site observe(BlockPos pos, BlockState state, BlockEntity tile, SoundManager manager) {
        var existing = sites.get(pos);
        if (existing != null && existing.matches(state, tile)) return existing;
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (!id.getNamespace().equals("ic2") || !AudioPlan.observed(id.getPath())) return null;
        if (existing != null) existing.stop(manager);
        var site = new Site(pos.immutable(), state.getBlock(), id.getPath(), tile);
        sites.put(site.pos, site);
        return site;
    }

    private void tick(Minecraft client) {
        var manager = client.getSoundManager();
        if (client.level != level || client.player == null) clear(manager);
        if (client.level == null || client.player == null || client.isPaused()) return;
        level = client.level;
        Vec3 listener = client.player.position();
        double range = Math.max(32, Math.min(configured ? settings.radius() : 0, client.options.getEffectiveRenderDistance() * 16.0));
        // Standard machines also send exact server events. The bounded scan recovers loops
        // on chunk load and covers other machines whose active state is synchronized by LIT.
        if (ticks++ % 5 == 0) {
            for (int x = Mth.floor(listener.x - range) >> 4; x <= Mth.floor(listener.x + range) >> 4; x++)
                for (int z = Mth.floor(listener.z - range) >> 4; z <= Mth.floor(listener.z + range) >> 4; z++) {
                    var chunk = level.getChunkSource().getChunkNow(x, z);
                    if (chunk == null) continue;
                    for (var tile : chunk.getBlockEntities().values()) {
                        if (tile.isRemoved() || !tile.getBlockState().hasProperty(LIT)
                                || !tile.getBlockPos().closerToCenterThan(listener, range)) continue;
                        observe(tile.getBlockPos(), tile.getBlockState(), tile, manager);
                    }
                }
        }

        audible.clear();
        for (var it = sites.values().iterator(); it.hasNext();) {
            Site site = it.next();
            BlockPos pos = site.pos;
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            var tile = chunk == null ? null : chunk.getBlockEntities().get(pos);
            if (site.band >= 0 && !site.bandUpdates) {
                // Older servers only broadcast 115. After leaving its radius never replay an
                // unconfirmed band indefinitely. Allow one reactor period plus packet jitter.
                if (listener.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) >= 64 * 64) site.outside115 = true;
                if (site.outside115 && ticks - site.last115 > 25) site.band = -1;
            }
            boolean outside = !pos.closerToCenterThan(listener, range);
            if (tile == null || tile.isRemoved() || !site.matches(tile.getBlockState(), tile)
                    || outside && !(configured && (site.observed115 || site.trackingEvent()))) {
                site.stop(manager);
                it.remove();
                continue;
            }
            if (outside && site.observed115) {
                // Keep only audio while the tile is loaded. Drop the thermal bits exactly as
                // the normal scan would, and skip all distant occlusion and particle work.
                site.signal = 0;
                site.main.cull(manager);
                site.extra.cull(manager);
                continue;
            }
            BlockState state = tile.getBlockState();
            boolean active = state.getValue(LIT);
            // The local scan may recreate a site long after the last amplifier notification.
            if (tile instanceof AudioContent.MatterSource source) site.signal = source.matterSound();
            if (active && pos.closerToCenterThan(listener, 32)) MachineParticles.tick(level, pos, state, site.name, site.signal);
            // Keep tracking starts and stops while the IC2 slider is at zero.
            if (configured) {
                site.update(manager, active, settings);
                if (site.main.file != null || site.extra.file != null) {
                    float gain = gain(listener, Vec3.atCenterOf(pos));
                    site.main.queue(gain, settings, audible, manager, listener);
                    site.extra.queue(gain, settings, audible, manager, listener);
                }
            }
        }
        if (configured)
            equipment.tick(client.player, manager, settings, gain(listener, listener), audible);
        int index = 0;
        while (!audible.isEmpty()) {
            Channel channel = audible.remove();
            if (++index <= settings.sourceCount()) channel.play(manager, ticks);
            else channel.cull(manager);
        }
    }

    private static final ResourceKey<Block> FOAM = key("foam"), REINFORCED_FOAM = key("reinforced_foam"),
            MINING_PIPE = key("mining_pipe");

    private static ResourceKey<Block> key(String name) {
        return ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("ic2", name));
    }

    // Legacy isNormalCube also consulted material properties and custom IC2 shapes.
    // These are exceptions to the modern rendering predicate, not changes to collision or light.
    private static float transmission(BlockState state, LevelChunk chunk, BlockPos pos) {
        if (state.isAir()) return 1f;
        Block block = state.getBlock();
        if (block == Blocks.BARRIER || block == Blocks.SPAWNER || block == Blocks.SLIME_BLOCK) return .6f;
        if (block == Blocks.GLOWSTONE || block == Blocks.SEA_LANTERN || block == Blocks.TNT
                || block == Blocks.REDSTONE_BLOCK || block == Blocks.OBSERVER || block == Blocks.PISTON
                || block == Blocks.STICKY_PISTON || block == Blocks.SNOW) return .8f;
        if (state.isSolidRender() || state.is(FOAM) || state.is(REINFORCED_FOAM)
                || state.is(MINING_PIPE) && state.getValue(BlockStateProperties.TIP)) return .6f;
        // Look only at existing tiles. A sound ray must never materialize a pending block entity.
        if (block instanceof PipeBlock && state.hasBlockEntity()
                && chunk.getBlockEntities().get(pos) instanceof WireEntity wire && !wire.isRemoved()
                && wire.getBlockState() == state && wire.isFoamed()) return .6f;
        return .8f;
    }

    /** IC2 attenuation includes the intervening blocks, so native distance attenuation is disabled. */
    private float gain(Vec3 listener, Vec3 source) {
        float x = (float) listener.x, y = (float) listener.y, z = (float) listener.z;
        float dx = (float) source.x - x, dy = (float) source.y - y, dz = (float) source.z - z;
        float distance = Math.max(1, (float)Math.sqrt(dx * dx + dy * dy + dz * dz));
        float gain = (float)settings.gain(distance);
        if (gain > .1) {
            var sample = new BlockPos.MutableBlockPos();
            // The original advances by a unit vector in single precision, including
            // the block occupied by the player. A sample may land in the same block twice.
            dx /= distance;
            dy /= distance;
            dz /= distance;
            for (int i = 0; i < distance; i++, x += dx, y += dy, z += dz) {
                sample.set(x, y, z);
                var chunk = level.getChunkSource().getChunkNow(sample.getX() >> 4, sample.getZ() >> 4);
                if (chunk == null) return 0;
                BlockState state = chunk.getBlockState(sample);
                gain *= transmission(state, chunk, sample);
            }
        }
        return gain;
    }

    private static final class Site {
        final BlockPos pos;
        final Block block;
        final String name, loop, start, end, operation;
        final Channel main, extra;
        OneShot transition;
        boolean previous;
        int event = -1, signal;
        int band = -1, last115;
        boolean observed115, outside115, bandUpdates;

        // A replacement block at the same position must not inherit the original source.
        final java.lang.ref.WeakReference<BlockEntity> owner;

        Site(BlockPos pos, Block block, String name, BlockEntity tile) {
            owner = name.equals("nuclear_reactor") || name.equals("induction_furnace") || name.equals("mass_fabricator") || name.equals("matter_generator")
                    ? new java.lang.ref.WeakReference<>(tile) : null;
            this.pos = pos;
            this.block = block;
            this.name = name;
            loop = AudioPlan.loop(name);
            start = AudioPlan.furnace(name, "Start");
            end = AudioPlan.furnace(name, "Stop");
            operation = AudioPlan.operation(name);
            main = new Channel(pos, operation != null);
            // The scrap solo is finite but remains a logical source after culling and EOF.
            extra = new Channel(pos, name.equals("mass_fabricator"));
        }
        void stop(SoundManager manager) {
            if (transition != null) manager.stop(transition);
            transition = null;
            main.set(manager, null, false);
            extra.set(manager, null, false);
        }
        boolean matches(BlockState state, BlockEntity tile) {
            return block == state.getBlock() && (owner == null || owner.refersTo(tile));
        }
        boolean inEventRange(Vec3 listener) {
            return AudioPlan.eventInRange(pos.getX() + .5 - listener.x, pos.getZ() + .5 - listener.z);
        }

        // Keep a received START while this tile is loaded, including above or below the scan sphere.
        // Simply loading an already lit machine must never fabricate the missing event.
        boolean trackingEvent() {
            return event >= 0 || operation != null && main.file != null
                    || start != null && previous || extra.operation && extra.file != null;
        }

        void induction(SoundManager manager, AudioPlan.Settings settings, int incoming) {
            // Apply each edge immediately. STOP then START may arrive in the same client tick.
            boolean running = incoming == AudioPlan.START;
            if (!running || !previous) transition(manager, settings, running, !running);
            previous = running;
            // Keep a start until the next tick even if its LIT update is still in flight.
            event = running ? AudioPlan.START : -1;
        }

        void transition(SoundManager manager, AudioPlan.Settings settings, boolean active, boolean stop) {
            if (transition != null) manager.stop(transition);
            main.set(manager, null, false);
            transition = active || stop
                    ? OneShot.furnace(manager, active ? start : end, Vec3.atCenterOf(pos), settings, active)
                    : null;
        }

        void update(SoundManager manager, boolean active, AudioPlan.Settings settings) {
            main.poll(manager);
            extra.poll(manager);
            if (name.equals("nuclear_reactor")) {
                String geiger = active && band >= 0 ? AudioPlan.geiger(band) : null;
                if (!java.util.Objects.equals(extra.file, geiger)) extra.set(manager, geiger, true);
                active = geiger != null;
            }
            if (start != null) {
                active = AudioPlan.furnaceRunning(event, previous, active);
                boolean stop = event == AudioPlan.INTERRUPTED || event == AudioPlan.IDLE;
                if (active != previous || stop) {
                    transition(manager, settings, active, stop);
                } else if (active && main.file == null && (transition == null || !manager.isActive(transition))) {
                    transition = null;
                    main.set(manager, loop, true);
                }
            } else if (operation != null) {
                if (event == AudioPlan.START) {
                    if (main.file == null) main.set(manager, operation, false);
                } else if (event == AudioPlan.INTERRUPTED) {
                    OneShot.play(manager, AudioPlan.INTERRUPT, Vec3.atCenterOf(pos), settings);
                } else if (!active && main.file != null) main.set(manager, null, false);
            } else if (loop != null) {
                if (active && main.file == null) main.set(manager, loop, true);
                if (!active && previous) main.set(manager, null, false);
                if (name.equals("matter_generator") && (active && signal == 2) != (extra.file != null))
                    extra.set(manager, active && signal == 2 ? AudioPlan.SCRAP : null, true);
                if (!active && extra.operation && extra.file != null) extra.set(manager, null, false);
            }
            previous = active;
            event = -1;
        }
    }

    static final class Channel {
        final BlockPos pos;
        final boolean operation;
        String file;
        boolean repeat;
        float volume, lastGain;
        boolean culled, ended;
        Voice voice;
        int retry;

        /** Equipment moves with the player's feet, independently of camera position. */
        Channel() { this(null, false); }
        Channel(BlockPos pos, boolean operation) {
            this.pos = pos;
            this.operation = operation;
        }
        void set(SoundManager manager, String file, boolean repeat) {
            cull(manager);
            this.file = file;
            this.repeat = repeat;
            culled = false;
            lastGain = 0;
            retry = 0;
        }
        void poll(SoundManager manager) {
            if (voice != null && !manager.isActive(voice)) {
                voice = null;
                // Finite operations remain logical sources until the server stops them.
                // Reaching EOF alone must neither replay a clip nor erase it before a later cull.
                if (operation) ended = true;
                else if (!repeat) file = null;
            }
        }
        void queue(float gain, AudioPlan.Settings settings, Queue<Channel> queue, SoundManager manager, Vec3 listener) {
            if (file == null) return;
            if (AudioPlan.gainChanged(lastGain, gain)) volume = settings.output(gain);
            lastGain = gain;
            // Keep the playhead of in-range voices even when muted. A short
            // operation can also start muted and become audible partway through.
            // Idle loops without an existing voice can wait until unmute.
            boolean silent = settings.volume() == 0 && (voice != null || !repeat && !culled)
                    && (pos == null || pos.closerToCenterThan(listener, settings.radius()));
            if (gain > 0 || silent) queue.add(this);
            else cull(manager);
        }
        int comparePriority(Channel other) {
            if (lastGain == 0 && other.lastGain == 0)
                return Boolean.compare(voice == null, other.voice == null);
            return AudioPlan.compareSources(lastGain, culled, other.lastGain);
        }
        void play(SoundManager manager, int ticks) {
            culled = false;
            if (voice != null) { voice.gain(volume); return; }
            if (ended || ticks < retry) return;
            voice = new Voice(pos, file, repeat, volume);
            if (manager.play(voice) == SoundEngine.PlayResult.NOT_STARTED) {
                voice = null;
                if (!repeat) file = null;
                retry = ticks + 20;
            }
        }
        void cull(SoundManager manager) {
            culled = true;
            if (voice != null) { voice.end(); manager.stop(voice); voice = null; }
            ended = false;
            if (!repeat && !operation) file = null;
        }
    }

    private static final class Voice extends AbstractTickableSoundInstance {
        private final boolean equipment;
        Voice(BlockPos pos, String file, boolean repeat, float gain) {
            super(AudioContent.sound(file), SoundSource.MASTER, RandomSource.create());
            equipment = pos == null;
            if (equipment) followPlayer();
            else {
                x = pos.getX() + .5;
                y = pos.getY() + .5;
                z = pos.getZ() + .5;
            }
            looping = repeat;
            volume = gain;
            attenuation = Attenuation.NONE;
        }
        @Override public boolean canStartSilent() { return !looping && volume == 0; }
        void gain(float gain) { volume = gain; }
        void end() { stop(); }
        private void followPlayer() {
            var player = Minecraft.getInstance().player;
            if (player == null) { stop(); return; }
            x = player.getX();
            y = player.getY();
            z = player.getZ();
        }
        @Override public void tick() { if (equipment) followPlayer(); }
    }

    private MachineAudioClient() {}
}
