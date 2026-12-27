package ic2.port.audio;

import ic2.port.energy.Cable;
import ic2.port.materials.WrenchItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** IC2 playOnce cues use OpenAL linear attenuation with an independent, fractional radius. */
public final class OneShot extends SimpleSoundInstance {
    private final float radius;

    private OneShot(SoundEvent event, Vec3 at, AudioPlan.Settings settings, RandomSource random) {
        // The original routes its own cues through the IC2 slider and game master.
        super(event, SoundSource.MASTER, settings.oneShot(), 1, random, at.x, at.y, at.z);
        radius = (float)settings.radius();
    }

    @Override public boolean resolveAndSelectSound(SoundManager manager) {
        if (!super.resolveAndSelectSound(manager)) return false;
        // Keep the selected variant and all pack settings. Only the radius belongs to
        // IC2.ini. Do not edit the sound shared by other instances or round 19.2 to 19.
        var file = getSound();
        sound = new Sound(file.getLocation(), file.getVolume(), file.getPitch(), file.getWeight(),
                file.getType(), file.shouldStream(), file.shouldPreload(), file.getAttenuationDistance()) {
            @Override public float getAttenuationDistance(float volume) { return radius; }
        };
        return true;
    }

    static OneShot play(SoundManager manager, String file, Vec3 at, AudioPlan.Settings settings) {
        return settings.enabled() ? submit(manager, file, at, settings) : null;
    }

    static OneShot furnace(SoundManager manager, String file, Vec3 at, AudioPlan.Settings settings, boolean start) {
        // The loop is chained to the end of the opening clip, even on a silent start.
        return start && settings.volume() == 0 ? submit(manager, file, at, settings) : play(manager, file, at, settings);
    }

    @Override public boolean canStartSilent() { return volume == 0; }

    private static OneShot submit(SoundManager manager, String file, Vec3 at, AudioPlan.Settings settings) {
        var shot = new OneShot(AudioContent.sound(file), at, settings, RandomSource.create());
        manager.play(shot);
        return shot;
    }

    // BlockTileEntity implemented IWrenchable even for tiles without a rotation action.
    // Keep this broader sound predicate separate from dismantling, drops and harvest speed.
    private static boolean wrenchable(BlockState state) {
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (!id.getNamespace().equals("ic2")) return false;
        return WrenchItem.targetable(state) || Cable.TYPES.containsKey(id.getPath()) || switch (id.getPath()) {
            case "barrel", "printed_wall", "crop_stick", "itnt", "nuke" -> true;
            default -> false;
        };
    }

    /** ItemToolWrenchNew silences every targeted hit, but only replaces survival breaks on IWrenchable. */
    public static boolean wrenchSound(ClientLevel level, BlockPos pos, boolean breaking) {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (client.level != level || player == null || player.isSpectator() || breaking && player.isCreative()
                || !WrenchItem.isPrecision(player.getMainHandItem()) || !MachineAudioClient.configured()) return false;
        if (!(player.pick(5, 1, false) instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || !pos.equals(hit.getBlockPos())) return false;
        if (!breaking) return true;
        if (!wrenchable(level.getBlockState(pos))) return false;
        play(client.getSoundManager(), "Tools/wrench.ogg", player.position(), MachineAudioClient.currentSettings());
        return true;
    }

    /** The break event runs before client prediction removes the targeted block. */
    public static boolean drillBreak(ClientLevel level, double x, double y, double z) {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (client.level != level || player == null || player.isCreative() || player.isSpectator()) return false;
        switch (BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString()) {
            case "ic2:drill", "ic2:diamond_drill", "ic2:iridium_drill" -> {}
            default -> { return false; }
        }
        BlockPos pos = BlockPos.containing(x, y, z);
        // The legacy event matched the block under the crosshair, including sounds
        // from other mods and positions away from the centre of its bounding box.
        if (!(player.pick(5, 1, false) instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || !pos.equals(hit.getBlockPos())) return false;
        var state = level.getBlockState(pos);
        if (state.isAir()) return false;
        var settings = MachineAudioClient.currentSettings();
        // The listener remains registered when its slider is muted. Swallow
        // the replaced break event even when no replacement voice can play.
        if (!MachineAudioClient.configured()) return false;
        play(client.getSoundManager(), AudioPlan.drill(state.getDestroySpeed(level, pos)),
                player.position(), settings);
        return true;
    }

    /** Only IC2's direct fixed-range events use this path. All registered sounds keep vanilla handling. */
    public static boolean receive(SoundManager manager, SoundEvent event, SoundSource source, double x, double y,
                                  double z, long seed) {
        if ((source != SoundSource.BLOCKS && source != SoundSource.PLAYERS)
                || !event.location().getNamespace().equals("ic2")
                || event.fixedRange().orElse(0f) != AudioContent.DEFAULT_RANGE
                || !AudioPlan.FILES.containsValue(event.location().getPath())) return false;
        var settings = MachineAudioClient.currentSettings();
        if (settings.enabled())
            manager.play(new OneShot(event, new Vec3(x, y, z), settings, RandomSource.create(seed)));
        return true;
    }
}
