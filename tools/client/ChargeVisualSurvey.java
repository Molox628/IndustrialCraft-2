package ic2probe;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer;
import net.minecraft.client.renderer.entity.TntRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.item.PrimedTnt;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Only client-side, untracked entities. Never tick them, send commands or spawn them into the level. */
final class ChargeVisualSurvey extends Screen {
    private static final float[] PARTIALS = {0, .25f, .5f, .75f, .999f};
    private static final boolean BASELINE = Boolean.getBoolean("ic2.chargeBaseline");
    private static final boolean SHADING = Boolean.getBoolean("ic2.chargeShading");
    private static final int[] LEVELS = {0,3,8,12,14,15};
    private static final int[] WORLD = {0,4,9,14,21,28,36,45,56,69,85,103,127,157,198,255};
    private static final int[] UP = {0,5,12,19,29,38,49,62,77,95,116,141,174,215,255,255};
    private static final int[] NETHER = {25,29,33,38,44,51,58,66,76,88,102,119,140,167,203,255};

    private static Object member(Object target,String name) throws Exception {
        var f=target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private void shading(Minecraft mc, PrimedTnt entity, String id, ByteBufferBuilder scratch) throws Exception {
        var dispatcher=mc.getEntityRenderDispatcher();
        var renderer=dispatcher.getRenderer(entity);
        var shading=member(renderer,"shading");
        var type=shading.getClass();
        var channel=type.getDeclaredMethod("channel",int.class,float.class);
        channel.setAccessible(true);
        var tint=type.getDeclaredMethod("tint",net.minecraft.world.level.block.state.BlockState.class,
                net.minecraft.client.renderer.block.BlockModelRenderState.class,int.class);
        tint.setAccessible(true);
        String nativeId=System.getProperty("ic2.chargeNative","");
        boolean stock=!nativeId.equals("all") && !id.equals(nativeId);
        if (Boolean.getBoolean("ic2.chargeAlias") && id.equals("ic2:itnt")) {
            var stack=mc.getResourceManager().getResourceStack(net.minecraft.resources.Identifier.withDefaultNamespace("atlases/blocks.json"));
            check(stack.stream().anyMatch(a->a.sourcePackId().contains("charge-alias")), "missing atlas control");
        }
        if (Boolean.getBoolean("ic2.chargeShader")) {
            var light=net.minecraft.resources.Identifier.withDefaultNamespace("shaders/include/sample_lightmap.glsl");
            check(mc.getResourceManager().getResourceOrThrow(light).sourcePackId().contains("charge-shader"),"missing shader control");
        }
        entity.setFuse(59);
        int level=mc.level.getMaxLocalRawBrightness(net.minecraft.core.BlockPos.containing(
                entity.getX(),entity.getEyeY(),entity.getZ()));
        var worldState=dispatcher.extractEntity(entity,0);
        var live=new Capture(scratch);
        dispatcher.getRenderer(worldState).submit(worldState,new PoseStack(),live.collector(),new CameraRenderState());
        check(live.models==1 && live.flashes==0 && live.light==worldState.lightCoords,"world light");
        if (stock) check(live.tint==(0xff000000|WORLD[level]*0x010101),"wrong world tint "+level+" "+live.tint);
        // Detached entity only, sampling an already loaded vertical column.
        if (Boolean.getBoolean("ic2.chargeDark")) {
            var origin=entity.position();
            int raw=-1;
            try {
                for (int y=mc.level.getMinY();y<mc.level.getMaxY();y++) {
                    var eye=net.minecraft.core.BlockPos.containing(origin.x,y+.5,origin.z);
                    if (!mc.level.isLoaded(eye)) continue;
                    int candidate=mc.level.getMaxLocalRawBrightness(eye);
                    if (candidate<0 || candidate>13) continue;
                    entity.setPos(origin.x,y+.5-entity.getEyeHeight(),origin.z);
                    entity.setOldPosAndRot();
                    var dark=dispatcher.extractEntity(entity,0);
                    var draw=new Capture(scratch);
                    dispatcher.getRenderer(dark).submit(dark,new PoseStack(),draw.collector(),new CameraRenderState());
                    check(draw.models==1 && draw.flashes==0 && draw.light==dark.lightCoords,"dark submit");
                    check(draw.tint==(stock ? 0xff000000|WORLD[candidate]*0x010101 : -1),"dark sides "+draw.tint);
                    check(draw.top==(stock ? 0xff000000|UP[candidate]*0x010101 : -1),"dark top "+draw.top);
                    raw=candidate;
                    break;
                }
            } finally {
                entity.setPos(origin);
                entity.setOldPosAndRot();
            }
            check(raw!=-1,"need an already loaded shaded column");
            System.out.println("IC2_CHARGE_DARK "+id+" raw="+raw+" stock="+stock);
        }
        for (int n=0;n<16;n++) {
            check((int)channel.invoke(null,n,0f)==WORLD[n],"overworld "+n);
            check((int)channel.invoke(null,n,.1f)==NETHER[n],"nether "+n);
            var state=dispatcher.extractEntity(entity,0);
            var model=member(state,"model");
            boolean applied=(boolean)tint.invoke(shading,entity.getBlockState(),model,WORLD[n]);
            check(applied==stock,"stock guard "+id+" "+n);
            var test=new Capture(scratch);
            dispatcher.getRenderer(state).submit(state,new PoseStack(),test.collector(),new CameraRenderState());
            check(test.models==1 && test.flashes==0 && test.light==state.lightCoords,"shade light");
            check(test.tint==(stock ? 0xff000000|WORLD[n]*0x010101 : -1),"shade tint "+n+" "+test.tint);
            check(test.top==(stock ? 0xff000000|UP[n]*0x010101 : -1),"top tint "+n+" "+test.top);
            if (Boolean.getBoolean("ic2.chargeScreens")) for (int selected:LEVELS) if (selected==n)
                for (int side=0;side<6;side++) shots.add(new Shot(id.substring(4)+"-"+side+"-"+n,state));
        }
        System.out.println("IC2_CHARGE_SHADE "+id+" raw="+level+" worldTint="+live.tint+" stock="+stock+" samples=32");
    }

    private record Shot(String name, EntityRenderState state) {}
    private final List<Shot> shots = new ArrayList<>();
    private int index, frames, ticks;
    private boolean done;
    private volatile boolean written;
    private boolean pending;

    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    private static void near(float actual, float expected, String what) {
        if (!(Math.abs(actual - expected) < 2e-6f))
            throw new AssertionError(what + " expected " + expected + ", got " + actual);
    }

    /** Fabric extends the collector at runtime. Observe its Mesh overload without linking Fabric on NeoForge. */
    private static final class Capture {
        private final ByteBufferBuilder scratch;
        int models, overlay, flashes, vertices, alpha, light, tint=-1, top=-1;
        float scale;
        Capture(ByteBufferBuilder scratch) {
            this.scratch = scratch;
        }

        SubmitNodeCollector collector() {
            return (SubmitNodeCollector)Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(),
                    new Class<?>[]{SubmitNodeCollector.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "order": return proxy;
                    case "submitBlockModel":
                        // Vanilla: pose, type, parts, tints, light, overlay, outline.
                        // Fabric: pose, type function, translucent, parts, mesh, tints, light, overlay, tint.
                        check(args.length == 7 || args.length == 9, "unknown block submit " + method);
                        var parts = (List<?>)args[args.length == 7 ? 2 : 3];
                        boolean mesh = args.length == 9 && args[4] != null;
                        check(mesh || parts != null && !parts.isEmpty(), "empty charge model");
                        if (SHADING && models==0) {
                            var colors=(int[])args[args.length-4];
                            if (colors.length>0) tint=colors[0];
                            if (colors.length>1) top=colors[1];
                            light=(int)args[args.length-3];
                        }
                        model((PoseStack)args[0], (int)args[args.length - 2]);
                        return null;
                    case "submitCustomGeometry":
                        flash((PoseStack)args[0], (RenderType)args[1], (CustomGeometryRenderer)args[2]);
                        return null;
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                    case "toString": return "ChargeCapture";
                    default: throw new AssertionError("unexpected charge submission " + method);
                }
            });
        }

        private void model(PoseStack pose, int overlay) {
            var size = pose.last().pose().getScale(new Vector3f());
            near(size.y, size.x, "Y scale");
            near(size.z, size.x, "Z scale");
            if (models++ > 0) {
                near(size.x, scale, "layer scale");
                check(overlay == this.overlay, "mixed overlays");
            }
            this.overlay = overlay;
            scale = size.x;
        }

        private void flash(PoseStack pose, RenderType type, CustomGeometryRenderer draw) {
            check(models > 0 && ++flashes == 1, "duplicate flash or missing base");
            var format = type.format();
            var out = new BufferBuilder(scratch, type.primitiveTopology(), format);
            draw.render(pose.last(), out);
            try (var mesh = out.buildOrThrow()) {
                var bytes = mesh.vertexBuffer();
                int color = format.getElement("Color").offset();
                vertices = mesh.drawState().vertexCount();
                // Both stock charges are unit cubes. Every corner belongs to three faces.
                check(vertices == 24, "expected six charge faces, got " + vertices + " vertices");
                int[] corners = new int[8];
                int position = format.getElement("Position").offset();
                bytes.order(java.nio.ByteOrder.nativeOrder());
                for (int v = 0; v < vertices; v++) {
                    int point = position + v * format.getVertexSize();
                    int corner = 0;
                    for (int axis = 0; axis < 3; axis++) {
                        float delta = bytes.getFloat(point + axis * 4) - (axis == 1 ? .5f : 0);
                        near(Math.abs(delta), scale * .5f, "flash corner");
                        if (delta > 0) corner |= 1 << axis;
                    }
                    corners[corner]++;
                    int offset = color + v * format.getVertexSize();
                    for (int c = 0; c < 3; c++)
                        check(bytes.get(offset + c) == (byte)255, "non-white flash vertex");
                    int a = bytes.get(offset + 3) & 255;
                    if (v == 0) alpha = a;
                    check(a == alpha, "mixed flash alpha");
                }
                for (int n : corners) check(n == 3, "missing or repeated flash corner");
            }
        }
    }

    private static PrimedTnt detached(Minecraft mc, String id) {
        var key = Identifier.parse(id);
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(key).orElseThrow();
        var entity = (PrimedTnt)type.create(mc.level, EntitySpawnReason.LOAD);
        check(entity != null && entity.getType() == type, "missing " + id);
        // Untracked entities have no assigned ID. Renderer diagnostics may still request one.
        entity.setId(Integer.MAX_VALUE - BuiltInRegistries.ENTITY_TYPE.getId(type));
        check(mc.level.getEntity(entity.getId()) == null, "tracked charge");
        entity.setPos(mc.player.position());
        entity.setOldPosAndRot();
        check(BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()).equals(key), "block " + id);
        return entity;
    }

    ChargeVisualSurvey(Minecraft mc) throws Exception {
        super(Component.literal("IC2 charge renderer"));
        var rows = new ArrayList<String>();
        rows.add("entity\tfuse\tpartial\tremaining\trequested\teffective\tscale\toverlay\tvertices\talpha8");
        try (var scratch = new ByteBufferBuilder(8192)) {
            var vanilla = detached(mc, "minecraft:tnt");
            check(mc.getEntityRenderDispatcher().getRenderer(vanilla) instanceof TntRenderer, "vanilla renderer");
            for (int fuse : new int[]{5, 4, 0}) inspect(mc, vanilla, fuse, .5f, true, scratch);
            for (String id : List.of("ic2:itnt", "ic2:nuke")) {
                var entity = detached(mc, id);
                int initial = id.equals("ic2:itnt") ? 60 : 300;
                check(entity.getFuse() == initial, "initial fuse " + id);
                for (int f = initial; f >= 0; f--) {
                    for (float partial : PARTIALS) {
                        try {
                            rows.add(id + "\t" + inspect(mc, entity, f, partial, BASELINE, scratch));
                        } catch (Throwable problem) {
                            throw new AssertionError(id + " fuse=" + f + " partial=" + partial, problem);
                        }
                    }
                }
                if (SHADING) shading(mc,entity,id,scratch);
                check(mc.level.getEntity(entity.getId()) == null && entity.tickCount == 0, "charge ticked");
            }
        }
        check(rows.size() == 1811, "sample count");
        Files.write(Path.of("charge-visual.tsv"), rows);
        System.out.println("IC2_CHARGE_VISUAL samples=" + (rows.size()-1) + " baseline=" + BASELINE);
        if (Boolean.getBoolean("ic2.chargeScreens")) {
            check(shots.size() == (SHADING ? 72 : 48) && mc.getWindow().getGuiScale() == 2, "expected 48 shots at scale 2");
            mc.gui.setScreen(this);
        }
        else done = true;
    }

    private String inspect(Minecraft mc, PrimedTnt entity, int f, float p, boolean vanilla,
                           ByteBufferBuilder scratch) throws Exception {
        entity.setFuse(f);
        var dispatcher = mc.getEntityRenderDispatcher();
        var state = dispatcher.extractEntity(entity, p);
        check(state.entityType == entity.getType(), "render state identity");
        var cls = state.getClass();
        float remaining = cls.getField("fuseRemainingInTicks").getFloat(state);
        float time = f - p + 1;
        near(remaining, time, "remaining");
        float requested = Float.NaN, effective = Float.NaN;
        if (!vanilla) {
            check(cls.getField("fuse").getInt(state) == f, "integer fuse");
            requested = cls.getField("requestedAlpha").getFloat(state);
            effective = cls.getField("flashAlpha").getFloat(state);
            near(requested, (1 - time / 100) * .8f, "requested GL alpha");
            near(effective, f % 10 < 5 ? 1 : 0, "effective vertex alpha");
        }
        var capture = new Capture(scratch);
        var pose = new PoseStack();
        dispatcher.getRenderer(state).submit(state, pose, capture.collector(), new CameraRenderState());
        check(pose.isEmpty() && pose.last().pose().equals(new org.joml.Matrix4f()), "pose not restored");
        check(capture.models > 0, "no block model submitted");
        double swell = Math.clamp(1.0 - time / 10.0, 0.0, 1.0);
        near(capture.scale, (float)(1 + .3 * Math.pow(swell, 4)), "model scale");
        int overlay = vanilla && ((int)(time / 5) & 1) == 0
                ? OverlayTexture.pack(OverlayTexture.u(1), 10) : OverlayTexture.NO_OVERLAY;
        check(capture.overlay == overlay, "base overlay " + capture.overlay);
        check(capture.flashes == (!vanilla && effective > 0 ? 1 : 0), "flash count " + capture.flashes);
        if (!vanilla) check(capture.alpha == Math.round(effective * 255), "alpha byte " + capture.alpha);
        check(entity.getFuse() == f, "renderer changed fuse");
        if (!SHADING && entity.getType() != net.minecraft.world.entity.EntityTypes.TNT && (p == 0 || p == .5f)) {
            switch (f) {
                case 300, 299, 100, 99, 95, 94, 60, 59, 20, 19, 10, 9, 5, 4, 0 ->
                        shots.add(new Shot(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath()
                                + "-" + f + "-" + p, state));
            }
        }
        return f + "\t" + p + "\t" + remaining + "\t" + requested + "\t" + effective + "\t" + capture.scale
                + "\t" + capture.overlay + "\t" + capture.vertices + "\t" + capture.alpha;
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics) {
        var shot = shots.get(index);
        graphics.fill(0, 0, width, height, SHADING ? 0xff2040bf : 0xff000000);
        // Same 256 px viewport and 128 px base cube as the 1.12.2 orthographic probe.
        if (SHADING) {
            var rotation=new Quaternionf().rotationZ((float)Math.PI);
            int side=index%6;
            if (side<4) rotation.rotateY(side*(float)(Math.PI/2));
            else rotation.rotateX((side==4?1:-1)*(float)(Math.PI/2));
            graphics.entity(shot.state(),64,rotation.transform(new Vector3f(0,-.5f,0)),rotation,null,0,0,128,128);
        } else graphics.entity(shot.state(), 64, new Vector3f(0, .5f, 0),
                new Quaternionf().rotationZ((float)Math.PI), null, 0, 0, 128, 128);
        frames++;
    }

    boolean advance(Minecraft mc) {
        if (done) return true;
        check(mc.gui.screen() == this && ++ticks < 1500, "capture interrupted");
        if (frames < 5) return false;
        String file = "charge-visual-" + shots.get(index).name() + ".png";
        var path = mc.gameDirectory.toPath().resolve("screenshots").resolve(file);
        if (!pending) {
            check(!Files.exists(path), "existing " + file);
            pending = true;
            written = false;
            Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, result -> written = true);
            return false;
        }
        if (!written) return false;
        check(Files.isRegularFile(path), "missing " + file);
        frames = 0;
        pending = false;
        if (++index < shots.size()) return false;
        mc.gui.setScreen(null);
        return true;
    }
}
