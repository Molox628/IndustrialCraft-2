package ic2.port.transport;

import ic2.port.energy.WireRenderer;
import ic2.port.materials.ConstructionWall;
import ic2.port.materials.WallEntity;
import java.util.ArrayList;
import java.util.function.Function;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/** Material is resolved once per event. No level, tile or atlas reference survives a reload. */
public final class BlockDebris {
    private static final Identifier PIPE_SIDE = Identifier.parse("ic2:block/pipe_side");

    private BlockDebris() {}

    private record Material(TextureAtlasSprite sprite, float red, float green, float blue) {}

    private static Material material(ClientLevel level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof TransportContent.Pipe pipe) {
            var atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
            return new Material(atlas.getSprite(PIPE_SIDE), (pipe.tint >> 16 & 255) / 255f,
                    (pipe.tint >> 8 & 255) / 255f, (pipe.tint & 255) / 255f);
        }
        var skin = WireRenderer.debrisState(level, pos, state);
        if (skin == state) {
            // The multipart model's shared particle is always the first colour.
            // Resolve the core selected for this specific cable, including pack overrides.
            var models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
            var parts = new ArrayList<BlockStateModelPart>();
            models.get(state).collectParts(RandomSource.create(0L), parts);
            if (!parts.isEmpty()) return new Material(parts.getFirst().particleMaterial().sprite(), .6f, .6f, .6f);
        }
        if (state.getBlock() instanceof ConstructionWall && state.hasBlockEntity() && level.isLoaded(pos)
                && level.getBlockEntity(pos) instanceof WallEntity wall && !wall.isRemoved()
                && wall.getBlockState() == state && !wall.skins().empty()) {
            var top = wall.skins().sides().get(Direction.UP);
            skin = top != null && top.valid() ? top.state() : state;
        }
        if (skin == null) return null;
        var models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        // Obscuration replaces the particle sprite, never the source block's biome tint.
        return new Material(models.getParticleMaterial(skin).sprite(), .6f, .6f, .6f);
    }

    private static final class Fragment extends TerrainParticle {
        Fragment(ClientLevel level, BlockPos pos, BlockState state, Material material,
                 double x, double y, double z, double dx, double dy, double dz) {
            super(level, x, y, z, dx, dy, dz, state, pos);
            setSprite(material.sprite());
            setColor(material.red(), material.green(), material.blue());
        }

        // TerrainParticle normally caches the layer of the original state in its constructor.
        @Override public Layer getLayer() { return Layer.bySprite(sprite); }
    }

    // NeoForge carries the exact support position. Fabric supplies just the block state.
    private static Function<BlockParticleOption, BlockPos> sourcePosition = ignored -> null;

    public static void sourcePosition(Function<BlockParticleOption, BlockPos> getter) {
        sourcePosition = getter;
    }

    private static boolean candidate(BlockState state) {
        return state.hasBlockEntity() && (state.getBlock() instanceof PipeBlock
                || state.getBlock() instanceof ConstructionWall);
    }

    private static boolean reportedFailure;

    private static void reportFailure(RuntimeException failure) {
        if (!reportedFailure) {
            reportedFailure=true;
            System.getLogger("ic2.particles").log(System.Logger.Level.WARNING,
                    "Unable to draw IC2 movement particles",failure);
        }
    }

    private static Material movementMaterial(ClientLevel level,BlockPos pos,BlockState state) {
        try {
            return material(level,pos,state);
        } catch (RuntimeException failure) {
            // A third-party model can be unavailable while a resource pack is changing.
            reportFailure(failure);
            return null;
        }
    }

    public static boolean sprint(ClientLevel level, Entity entity, ParticleOptions options,
                                 double x, double y, double z, double dx, double dy, double dz) {
        if (!(options instanceof BlockParticleOption block) || block.getType() != ParticleTypes.BLOCK
                || !candidate(block.getState())) return false;
        var pos = entity.getOnPosLegacy();
        if (!level.isLoaded(pos) || level.getBlockState(pos) != block.getState()) return false;
        var material = movementMaterial(level, pos, block.getState());
        if (material == null) return false;
        var mc = Minecraft.getInstance();
        if (mc.level != level || mc.player == null) return false;
        // The original run notification is sent only to players within 32 blocks of the runner.
        if (mc.player.distanceToSqr(entity) > 1024) return true;
        try {
            mc.particleEngine.add(new Fragment(level, pos, block.getState(), material, x, y, z, dx, dy, dz));
            return true;
        } catch (RuntimeException failure) {
            reportFailure(failure);
            return false;
        }
    }

    private static BlockPos support(ClientLevel level, ClientboundLevelParticlesPacket packet,
                                    BlockParticleOption block) {
        BlockPos supplied = sourcePosition.apply(block);
        if (supplied != null) return supplied;
        // The support can be a partial-height pipe. At an exact edge vanilla may clamp
        // the impact onto x+1 or z+1. Never guess between two identically shaped tiles.
        var base = BlockPos.containing(packet.x(), packet.y() - 1e-6, packet.z());
        BlockPos result = null;
        for (int x = packet.x() == base.getX() ? -1 : 0; x <= 0; x++) {
            for (int z = packet.z() == base.getZ() ? -1 : 0; z <= 0; z++) {
                var pos = base.offset(x, 0, z);
                if (!level.isLoaded(pos) || level.getBlockState(pos) != block.getState()) continue;
                if (result != null) return null;
                result = pos;
            }
        }
        return result;
    }

    public static boolean land(ClientLevel level, ClientboundLevelParticlesPacket packet) {
        // Only the vanilla LivingEntity.checkFallDamage burst. Do not hijack command
        // effects with different parameters, falling dust, hit or destroy effects.
        int n = packet.count();
        if (!(packet.particle() instanceof BlockParticleOption block) || block.getType() != ParticleTypes.BLOCK
                || !candidate(block.getState()) || packet.alwaysShow() || packet.overrideLimiter()
                || packet.randomizationType() != ClientboundLevelParticlesPacket.RandomizationType.DEFAULT
                || packet.xDist() != 0 || packet.yDist() != 0 || packet.zDist() != 0
                || packet.xMaxSpeed() != .15f || packet.yMaxSpeed() != .15f || packet.zMaxSpeed() != .15f
                || n != 375 && (n < 40 || n > 370 || n % 10 != 0)) return false;
        var mc = Minecraft.getInstance();
        if (level == null || level != mc.level || mc.player == null) return false;
        var pos = support(level, packet, block);
        if (pos == null || !level.isLoaded(pos) || level.getBlockState(pos) != block.getState()) return false;
        var material = movementMaterial(level, pos, block.getState());
        if (material == null) return false;
        var setting = mc.options.particles().get();
        var random = level.getRandom();
        if (setting == ParticleStatus.MINIMAL || setting == ParticleStatus.DECREASED && random.nextInt(3) == 0
                || mc.player.distanceToSqr(packet.x(), packet.y(), packet.z()) > 1024) return true;
        // The legacy float calculation rounds down one extra particle at four impact levels.
        // Only the visual burst is adjusted here. FallDustMixin handles fractional distances on the server.
        int count = switch (n) {
            case 170, 310, 320, 340 -> n - 1;
            default -> n;
        };
        for (int i = 0; i < count; i++) {
            try {
                double dx = random.nextGaussian() * .15;
                double dy = random.nextGaussian() * .15;
                double dz = random.nextGaussian() * .15;
                var fragment = new Fragment(level, pos, block.getState(), material,
                        packet.x(), packet.y(), packet.z(), dx, dy, dz);
                // 1.12 ParticleBlockDust overwrites the random motion of ParticleDigging.
                fragment.setParticleSpeed(dx, dy, dz);
                mc.particleEngine.add(fragment);
            } catch (RuntimeException failure) {
                reportFailure(failure);
                return i != 0; // Do not replay a partially drawn burst through vanilla.
            }
        }
        return true;
    }

    public static boolean destroy(ClientLevel level, BlockPos pos, BlockState state) {
        var material = material(level, pos, state);
        if (material == null) return false;
        var engine = Minecraft.getInstance().particleEngine;
        // A single 4 x 4 x 4 lattice even when the shape has multiple arms or plates.
        for (int i = 0; i < 64; i++) {
            double x = ((i >> 4) + .5) / 4;
            double y = ((i >> 2 & 3) + .5) / 4;
            double z = ((i & 3) + .5) / 4;
            engine.add(new Fragment(level, pos, state, material,
                    pos.getX() + x, pos.getY() + y, pos.getZ() + z, x - .5, y - .5, z - .5));
        }
        return true;
    }

    public static boolean hit(ClientLevel level, BlockPos pos, Direction side, BlockState state) {
        var material = material(level, pos, state);
        if (material == null) return false;
        var box = (state.getBlock() instanceof TransportContent.Pipe pipe
                ? pipe.hitShape(state, level, pos) : state.getShape(level, pos)).bounds();
        var random = level.getRandom();
        double x = pos.getX() + random.nextDouble() * (box.maxX - box.minX - .2) + .1 + box.minX;
        double y = pos.getY() + random.nextDouble() * (box.maxY - box.minY - .2) + .1 + box.minY;
        double z = pos.getZ() + random.nextDouble() * (box.maxZ - box.minZ - .2) + .1 + box.minZ;
        switch (side) {
            case DOWN -> y = pos.getY() + box.minY - .1;
            case UP -> y = pos.getY() + box.maxY + .1;
            case NORTH -> z = pos.getZ() + box.minZ - .1;
            case SOUTH -> z = pos.getZ() + box.maxZ + .1;
            case WEST -> x = pos.getX() + box.minX - .1;
            case EAST -> x = pos.getX() + box.maxX + .1;
        }
        var fragment = new Fragment(level, pos, state, material, x, y, z, 0, 0, 0);
        Minecraft.getInstance().particleEngine.add(fragment.setPower(.2f).scale(.6f));
        return true;
    }
}
