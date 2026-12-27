package ic2.port.audio;

import dev.architectury.registry.registries.DeferredRegister;
import ic2.port.config.ExperimentalConfig;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;

/** The common handler deliberately has no references to Minecraft client classes. */
public final class AudioContent {
    private static final int MACHINE_EVENT = 114, REACTOR_EVENT = 115, TELEPORT_EVENT = 116,
            INDUCTION_EVENT = 118;
    public static final int MATTER_EVENT = 117;
    public static final int REACTOR_BAND = 120;
    static Listener distantReactor;
    public interface MatterSource { int matterSound(); }
    public static final int TELEPORT_COOLDOWN = AudioPlan.COOLDOWN;
    interface Listener { void event(Level level, BlockPos pos, BlockState state, int data); }
    static Listener listener;
    static Runnable saberListener;
    static final float DEFAULT_RANGE = 16f * 1.2f;

    /** Local block entity tick only. No server packet or change to the amplifier state. */
    public static void fabricatorScrap(Level level, BlockPos pos, BlockState state) {
        if (level.isClientSide() && listener != null) listener.event(level, pos, state, 0);
    }

    static java.util.function.Consumer<net.minecraft.world.level.block.entity.BlockEntity> fabricatorStop;
    public static void fabricatorStopped(net.minecraft.world.level.block.entity.BlockEntity tile) {
        if (fabricatorStop != null) fabricatorStop.accept(tile);
    }

    public static void saberMining() {
        if (saberListener != null) saberListener.run();
    }

    public static void tapped(Player player, SoundEvent sound) {
        player.level().playSeededSound(player, player.getX(), player.getY(), player.getZ(),
                fixed(sound), SoundSource.PLAYERS, 1, 1, player.getRandom().nextLong());
    }

    public static void register() {
        var registry = DeferredRegister.create("ic2", Registries.SOUND_EVENT);
        for (String name : AudioPlan.FILES.values()) {
            if (name.equals("treetap")) continue; // Registered by RubberContent.
            registry.register(name, () -> SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("ic2", name)));
        }
        registry.register();
    }

    /** Resolve a case-sensitive IC² sound path such as Machines/MaceratorOp.ogg. */
    public static SoundEvent sound(String original) {
        String key = Objects.requireNonNull(AudioPlan.FILES.get(original), original);
        return BuiltInRegistries.SOUND_EVENT.getOptional(Identifier.fromNamespaceAndPath("ic2", key)).orElseThrow();
    }

    // Direct vanilla sound holders retain their range when sent across the network.
    // Registered variable-range events used by /playsound and other mods are unaffected.
    private static Holder<SoundEvent> fixed(SoundEvent event) {
        return Holder.direct(SoundEvent.createFixedRangeEvent(event.location(), DEFAULT_RANGE));
    }

    public static ClientboundSoundPacket clip(Vec3 at, SoundSource source, String original) {
        return new ClientboundSoundPacket(fixed(sound(original)), source, at.x, at.y, at.z,
                1, 1, java.util.concurrent.ThreadLocalRandom.current().nextLong());
    }

    /** Local tool cues belong to the successful user, even on a dedicated server. */
    public static void hand(Player player, String original) {
        local(player, player.position(), original);
    }

    public static void local(Player player, Vec3 at, String original) {
        if (player instanceof ServerPlayer server && server.connection != null)
            server.connection.send(clip(at, SoundSource.PLAYERS, original));
    }

    /** PlatformClient.playSoundSp used the host's own location even for a LAN guest. */
    public static void manualEating(Level level) {
        hostEating(level, null);
    }

    /** The helmet ran on the wearer's client and also on an integrated host. */
    public static void helmetEating(Player wearer) {
        eatingCue(wearer);
        hostEating(wearer.level(), wearer);
    }

    private static void hostEating(Level level, Player alreadyNotified) {
        if (!(level instanceof ServerLevel world)) return;
        var server = world.getServer();
        if (server.isDedicatedServer()) return;
        var host = server.getSingleplayerProfile();
        if (host == null) return;
        var listener = server.getPlayerList().getPlayer(host.id());
        if (listener != null && listener != alreadyNotified) eatingCue(listener);
    }

    private static void eatingCue(Player listener) {
        try {
            hand(listener, "Tools/eat.ogg");
        } catch (RuntimeException error) {
            System.getLogger("ic2.audio").log(System.Logger.Level.WARNING, "Could not play eating sound", error);
        }
    }

    public static void play(Level level, BlockPos pos, String original) {
        if (level instanceof ServerLevel server)
            broadcast(server, Vec3.atCenterOf(pos), SoundSource.BLOCKS, original);
    }

    private static void broadcast(ServerLevel level, Vec3 at, SoundSource source, String original) {
        var packet = clip(at, source, original);
        var chunk = ChunkPos.containing(BlockPos.containing(at));
        for (var player : level.getChunkSource().chunkMap.getPlayers(chunk, false)) {
            if (player.connection != null && AudioPlan.eventInRange(at.x - player.getX(), at.z - player.getZ()))
                player.connection.send(packet);
        }
    }

    static AudioPlan.Settings settings() {
        return new AudioPlan.Settings(ExperimentalConfig.flag("audio/enabled", true),
                ExperimentalConfig.number("audio/volume", 1), ExperimentalConfig.number("audio/fadeDistance", 16),
                (int)ExperimentalConfig.number("audio/maxSourceCount", 32));
    }

    public static void laser(ServerPlayer player, int mode) {
        broadcast(player.level(), player.position(), SoundSource.PLAYERS, AudioPlan.laser(mode));
    }

    public static void process(Level level, BlockPos pos, BlockState state, String name,
                               int before, int after, boolean running) {
        if (level.isClientSide()) return;
        int event = AudioPlan.event(name, state.getValue(LIT), before, after, running);
        if (event >= 0) level.blockEvent(pos, state.getBlock(), MACHINE_EVENT, event);
        // A one-tick overclocked recipe can start and finish in the same tick.
        if (event == AudioPlan.START && after == 0)
            level.blockEvent(pos, state.getBlock(), MACHINE_EVENT, AudioPlan.FINISHED);
    }

    public static void reactor(Level level, BlockPos pos, BlockState state, float rawEuPerTick, int heat) {
        if (rawEuPerTick > 0 || heat >= 1000 || state.getValue(LIT))
            level.blockEvent(pos, state.getBlock(), REACTOR_EVENT, AudioPlan.reactorData(rawEuPerTick, heat));
    }

    /** Only the successful, paid transfer emits a flash. Never send link coordinates. */
    public static void teleported(Level level, BlockPos source, BlockPos target, BlockState state) {
        level.blockEvent(source, state.getBlock(), TELEPORT_EVENT, AudioPlan.FLASH);
        level.blockEvent(target, state.getBlock(), TELEPORT_EVENT, AudioPlan.FLASH | TELEPORT_COOLDOWN);
    }

    public static void cooling(Level level, BlockPos pos, BlockState state, int remaining) {
        level.blockEvent(pos, state.getBlock(), TELEPORT_EVENT, remaining);
    }

    /** The legacy amplifier is sampled before the recipe consumes or replenishes scrap. */
    public static int matter(Level level, BlockPos pos, BlockState state, int previous, boolean paused, int eu, int scrap) {
        int next = AudioPlan.matterState(paused, eu, scrap);
        if (previous != next) {
            level.blockEvent(pos, state.getBlock(), MATTER_EVENT, next);
        } else if (next != 0 && (level.getGameTime() + pos.asLong()) % 20 == 0 && level instanceof ServerLevel server) {
            // Previous clients recover the amplifier only from 117. Preserve the vanilla near radius,
            // without queuing a state change that would also reach distant chunk watchers.
            ClientboundBlockEventPacket refresh = null;
            for (var player : server.players()) {
                if (player.connection == null || player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) >= 64 * 64) continue;
                if (refresh == null) refresh = new ClientboundBlockEventPacket(pos, state.getBlock(), MATTER_EVENT, next);
                player.connection.send(refresh);
            }
        }
        return next;
    }

    /** A placement has no chunk tag. Relay its first 115 band once, even a hot silent
     * replacement, then only changes beyond vanilla's strict 115 radius. */
    public static int reactorBand(Level level, BlockPos pos, BlockState state, int id, int data, int previous) {
        if (id != REACTOR_EVENT || !(level instanceof ServerLevel server)) return previous;
        int next = data & 3;
        if (previous != next) {
            ClientboundBlockEventPacket packet = null;
            for (var player : server.getChunkSource().chunkMap.getPlayers(ChunkPos.containing(pos), false)) {
                if (player.connection == null || previous >= 0
                        && player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) < 64 * 64) continue;
                if (packet == null) packet = new ClientboundBlockEventPacket(pos, state.getBlock(), REACTOR_BAND, next);
                player.connection.send(packet);
            }
        }
        return next;
    }

    public static void induction(Level level, BlockPos pos, BlockState state, boolean start) {
        level.blockEvent(pos, state.getBlock(), INDUCTION_EVENT, start ? 1 : 0);
    }

    public static boolean receive(Level level, BlockPos pos, BlockState state, int id, int data) {
        if (level == null || data < 0) return false;
        var key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (!key.getNamespace().equals("ic2")) return false;
        if (id == REACTOR_BAND) {
            if (!level.isClientSide() || !key.getPath().equals("nuclear_reactor") || data > 3) return false;
            if (distantReactor != null) distantReactor.event(level, pos, state, data);
            return true;
        }
        boolean valid = switch (id) {
            case REACTOR_EVENT -> key.getPath().equals("nuclear_reactor") && data <= 255;
            case TELEPORT_EVENT -> key.getPath().equals("teleporter") && AudioPlan.teleportSignal(data);
            case INDUCTION_EVENT -> key.getPath().equals("induction_furnace") && data <= 1;
            case MATTER_EVENT -> key.getPath().equals("matter_generator") && data <= 2;
            case MACHINE_EVENT -> data <= 3 && (AudioPlan.operation(key.getPath()) != null
                    || key.getPath().equals("electric_furnace"));
            default -> false;
        };
        if (!valid) return false;
        if ((id == MACHINE_EVENT || id == INDUCTION_EVENT || id == MATTER_EVENT) && level instanceof ServerLevel server) {
            // Vanilla dispatches from the integer block position with a strict 64-block radius.
            // Matter state belongs to every watcher. Standard machine cues use the horizontal gate.
            for (var player : server.getChunkSource().chunkMap.getPlayers(ChunkPos.containing(pos), false)) {
                if (player.connection != null && player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) >= 64 * 64
                        && (id == MATTER_EVENT || AudioPlan.eventInRange(
                                pos.getX() + .5 - player.getX(), pos.getZ() + .5 - player.getZ())))
                    player.connection.send(new ClientboundBlockEventPacket(pos, state.getBlock(), id, data));
            }
        }
        if (level.isClientSide() && listener != null) listener.event(level, pos, state, data);
        return true;
    }

    private AudioContent() {}
}
