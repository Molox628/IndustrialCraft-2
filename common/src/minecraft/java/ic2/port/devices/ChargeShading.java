package ic2.port.devices;

import com.google.gson.JsonParser;
import ic2.port.equipment.mixin.ChargeModelAccess;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.renderer.block.model.BlockStateModelWrapper;
import net.minecraft.client.renderer.entity.TntRenderer;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.block.state.BlockState;

/** A private tinted copy of the stock charge cube. Never edit shared quads or the level lightmap. */
final class ChargeShading {
    private BlockModel source;
    private BlockModel shaded;

    static int channel(int raw, float ambient) {
        // Preserve the original float order before BufferBuilder truncated to an unsigned byte.
        float dark = 1 - raw / 15f;
        return (int)(255 * ((1 - dark) / (3 * dark + 1) * (1 - ambient) + ambient));
    }

    // 1.12.2 saturated the lit vertex after applying the albedo. Modern light.glsl clamps
    // the directional term first. Only the upward normal exceeded one for the original two lights.
    private static final float UP_LIGHT = .4f + 1.2f / (float)Math.sqrt(1 + .2f * .2f + .7f * .7f);

    boolean update(PrimedTnt charge, BlockModelRenderState output) {
        var world = charge.level();
        var pos = BlockPos.containing(charge.getX(), charge.getEyeY(), charge.getZ());
        if (!world.isLoaded(pos)) return false;
        int raw = world.getMaxLocalRawBrightness(pos);
        return raw < 15 && tint(charge.getBlockState(), output, channel(raw, world.dimensionType().ambientLight()));
    }

    boolean tint(BlockState block, BlockModelRenderState output, int value) {
        var mc = Minecraft.getInstance();
        var model = mc.getModelManager().getBlockModelSet().get(block);
        if (model != source) {
            shaded = copy(mc.getResourceManager(), model, block);
            source = model;
        }
        if (shaded == null) return false;
        output.clear();
        shaded.update(output, block, TntRenderer.BLOCK_DISPLAY_CONTEXT, 42L);
        output.tintLayers().add(0xff000000 | value * 0x010101);
        int top = Math.min(255, Math.round(value * UP_LIGHT));
        output.tintLayers().add(0xff000000 | top * 0x010101);
        return true;
    }

    private static boolean owned(ResourceManager packs, Identifier asset) {
        return packs.getResource(asset).filter(r -> "ic2".equals(r.sourcePackId()) || "mod/ic2".equals(r.sourcePackId())).isPresent();
    }

    // Check once per baked model. An atlas source can keep a sprite name but change its image.
    private static boolean stockPipeline(ResourceManager packs) {
        try {
            for (String file : List.of("include/light.glsl", "include/sample_lightmap.glsl",
                    "core/entity.vsh", "core/entity.fsh")) {
                var shader = Identifier.withDefaultNamespace("shaders/" + file);
                if (packs.getResource(shader).filter(r -> "vanilla".equals(r.sourcePackId())).isEmpty()) return false;
            }
            var entries = packs.getResourceStack(Identifier.withDefaultNamespace("atlases/blocks.json"));
            if (entries.isEmpty() || !entries.getFirst().sourcePackId().equals("vanilla")) return false;
            if (entries.size() == 1) return true;
            // As for GUI water, allow only NeoForge's built-in white sprite addition.
            if (entries.size() != 2 || !entries.getLast().sourcePackId().equals("mod/neoforge")) return false;
            try (var reader = entries.getLast().openAsReader()) {
                return JsonParser.parseString("""
                        {"sources":[{"type":"minecraft:single","resource":"neoforge:white"}]}
                        """).equals(JsonParser.parseReader(reader));
            }
        } catch (IOException | RuntimeException e) {
            System.getLogger("ic2.resources").log(System.Logger.Level.WARNING, "Using default charge lighting", e);
            return false;
        }
    }

    private static BlockModel copy(ResourceManager packs, BlockModel model, BlockState block) {
        if (model.getClass() != BlockStateModelWrapper.class || !(model instanceof ChargeModelAccess access)
                || access.ic2$chargeGeometry().getClass() != SingleVariant.class || !access.ic2$chargeTints().isEmpty()
                || block.emissiveRendering() || block.getLightEmission() != 0) return null;
        var id = BuiltInRegistries.BLOCK.getKey(block.getBlock());
        var name = id.getPath();
        if (!id.getNamespace().equals("ic2") || !(name.equals("itnt") || name.equals("nuke"))
                || !owned(packs, id.withPath("blockstates/" + name + ".json"))
                || !owned(packs, id.withPath("models/block/" + name + ".json")) || !stockPipeline(packs)) return null;
        for (String parent : List.of("cube_bottom_top", "cube", "block")) {
            var path = Identifier.withDefaultNamespace("models/block/" + parent + ".json");
            if (packs.getResource(path).filter(r -> "vanilla".equals(r.sourcePackId())).isEmpty()) return null;
        }
        var parts = new ArrayList<BlockStateModelPart>();
        access.ic2$chargeGeometry().collectParts(RandomSource.create(42L), parts);
        if (parts.size() != 1 || !(parts.getFirst() instanceof SimpleModelWrapper part)
                || !part.getQuads(null).isEmpty()) return null;
        var faces = new QuadCollection.Builder();
        for (var side : Direction.values()) {
            var quads = part.getQuads(side);
            if (quads.size() != 1) return null;
            var q = quads.getFirst();
            var m = q.materialInfo();
            String suffix = side == Direction.UP ? "_top" : side == Direction.DOWN ? "_bottom" : "_sides";
            var sprite = id.withPath("block/" + name + suffix);
            var image = sprite.withPath("textures/" + sprite.getPath() + ".png");
            if (q.direction() != side || m.isTinted() || m.flags() != 0 || m.lightEmission() != 0
                    || !sprite.equals(m.sprite().contents().name())
                    || packs.getResource(image).filter(r -> "ic2/classic".equals(r.sourcePackId())).isEmpty()
                    || packs.getResource(image.withPath(image.getPath() + ".mcmeta")).isPresent()) return null;
            faces.addCulledFace(side, tintQuad.apply(q));
        }
        var tinted = new SimpleModelWrapper(faces.build(), part.useAmbientOcclusion(), part.particleMaterial());
        return new BlockStateModelWrapper(new SingleVariant(tinted), List.of(), access.ic2$chargeTransform());
    }

    static java.util.function.UnaryOperator<BakedQuad> tintQuad = q -> {
        var m = q.materialInfo();
        var material = new BakedQuad.MaterialInfo(m.sprite(), m.layer(), m.itemRenderType(),
                m.itemGlintRenderType(), m.itemGlintSpecialRenderType(), q.direction() == Direction.UP ? 1 : 0,
                m.shadeDirectionOverride(), 0);
        return new BakedQuad(q.position0(), q.position1(), q.position2(), q.position3(),
                q.packedUV0(), q.packedUV1(), q.packedUV2(), q.packedUV3(), q.direction(), material);
    };
}
