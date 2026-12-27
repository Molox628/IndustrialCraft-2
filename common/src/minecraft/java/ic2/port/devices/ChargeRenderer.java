package ic2.port.devices;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.architectury.registry.client.level.entity.EntityRendererRegistry;
import ic2.port.equipment.mixin.ChargeRenderTypeFactory;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.TntRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.PrimedTnt;

public final class ChargeRenderer extends EntityRenderer<PrimedTnt, ChargeRenderer.State> {
    private static final Direction[] SIDES = Direction.values();
    private final BlockModelResolver models;
    private final ChargeShading shading = new ChargeShading();

    public static void setTintQuad(java.util.function.UnaryOperator<BakedQuad> copy) {
        ChargeShading.tintQuad = copy;
    }

    public static void register() {
        EntityRendererRegistry.<PrimedTnt>register(PrimedCharge.itnt, ChargeRenderer::new);
        EntityRendererRegistry.<PrimedTnt>register(PrimedCharge.nuke, ChargeRenderer::new);
    }

    private ChargeRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = .5f;
        models = context.getBlockModelResolver();
    }

    public static final class State extends EntityRenderState {
        public int fuse;
        public float fuseRemainingInTicks, requestedAlpha, flashAlpha;
        private final BlockModelRenderState model = new BlockModelRenderState();
        private final FlashCollector collector = flashFactory.get();
    }

    @Override public State createRenderState() { return new State(); }

    @Override public void extractRenderState(PrimedTnt entity, State state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.fuse = entity.getFuse();
        state.fuseRemainingInTicks = state.fuse - partialTick + 1;
        state.requestedAlpha = (1 - state.fuseRemainingInTicks / 100) * .8f;
        // RenderExplosiveBlock set a current GL colour, but the enabled ITEM colour array
        // supplied opaque white vertices via BufferBuilder.putColorRGB_F4.
        state.flashAlpha = state.fuse / 5 % 2 == 0 ? 1 : 0;
        if (state.flashAlpha > 0 || !shading.update(entity, state.model))
            models.update(state.model, entity.getBlockState(), TntRenderer.BLOCK_DISPLAY_CONTEXT);
    }

    @Override public void submit(State state, PoseStack pose, SubmitNodeCollector output, CameraRenderState camera) {
        pose.pushPose();
        try {
            pose.translate(0, .5f, 0);
            float scale = 1 + TntRenderer.getSwellAmount(state.fuseRemainingInTicks);
            pose.scale(scale, scale, scale);
            pose.translate(-.5f, -.5f, -.5f);
            state.model.submit(pose, output, state.lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
            if (state.flashAlpha > 0) state.collector.draw(state, pose, output);
        } finally {
            pose.popPose();
        }
        super.submit(state, pose, output, camera);
    }

    private static Supplier<FlashCollector> flashFactory = FlashCollector::new;

    public static void setFlashFactory(Supplier<FlashCollector> factory) {
        flashFactory = factory;
    }

    /** Ask for just the resolved block geometry. The pose already includes its model transform.
     * This collector never forwards an outline or invokes special renderers a second time. */
    public static class FlashCollector extends SubmitNodeStorage {
        private SubmitNodeCollector output;

        private void draw(State state, PoseStack pose, SubmitNodeCollector output) {
            this.output = output;
            try {
                state.model.submitOnlyOutline(pose, this, state.lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
            } finally {
                this.output = null;
            }
        }

        @Override public void submitBlockModel(PoseStack pose, RenderType type, List<BlockStateModelPart> parts,
                                               int[] tints, int light, int overlay, int outline) {
            flash(pose, parts, null);
        }

        protected final void flash(PoseStack pose, List<BlockStateModelPart> parts, CustomGeometryRenderer mesh) {
            var snapshot = List.copyOf(parts);
            if (snapshot.isEmpty() && mesh == null) return;
            output.submitCustomGeometry(pose, Flash.TYPE, (matrix, vertices) -> {
                for (var part : snapshot) {
                    for (var side : SIDES) white(matrix, vertices, part.getQuads(side));
                    white(matrix, vertices, part.getQuads(null));
                }
                if (mesh != null) mesh.render(matrix, vertices);
            });
        }
    }

    private static void white(PoseStack.Pose matrix, VertexConsumer vertices, List<BakedQuad> quads) {
        for (var quad : quads) for (int i = 0; i < BakedQuad.VERTEX_COUNT; i++)
            vertices.addVertex(matrix, quad.position(i)).setColor(0xffffffff);
    }

    private static final class Flash {
        // With opaque white vertices SRC_ALPHA,DST_ALPHA saturates to white.
        // Keep the draw in the solid phase, including when OIT is enabled.
        // Reverse Z in 26.4 reverses both terms of the old polygon offset (-3,-3).
        private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("ic2", "pipeline/charge_flash"))
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexShader("core/position_color")
                .withFragmentShader("core/position_color")
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true, 3, 3))
                .withCull(true)
                .build();
        private static final RenderType TYPE = ChargeRenderTypeFactory.ic2$chargeType("ic2_charge_flash",
                RenderSetup.nonOitBuilder(PIPELINE).createRenderSetup());
    }
}
