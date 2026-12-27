package ic2.port.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import ic2.port.equipment.mixin.FlatLayerAccess;
import ic2.port.equipment.mixin.FlatModelAccess;
import ic2.port.equipment.mixin.FlatSpriteAccess;
import ic2.port.equipment.mixin.FlatStateAccess;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.cuboid.ItemTransform;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

/** Draw unmodified, flat IC2 sprites once, avoiding intermediate premultiplied RGBA8 rounding. */
public final class FlatIcons {
    private static final Matrix4f IDENTITY = new Matrix4f();
    private static final System.Logger LOG = System.getLogger("ic2.resources");
    private record Icon(Identifier id, ItemModel model, ItemQuads quads, TextureAtlasSprite sprite, int size, Span[] spans) {}
    private record Span(int x0, int y0, int x1, int y1) {}
    private static volatile Map<Item, Icon> icons = Map.of();

    public static void clear() { icons = Map.of(); }

    /** Only inspect the active pack stack and the already decoded image during model reload. */
    public static void prepare(ResourceManager rm, Map<Identifier, ItemModel> models) {
        clear();
        try {
            if (!vanilla(rm, "models/item/generated.json") || !itemAtlas(rm)) return;
            boolean handheld = vanilla(rm, "models/item/handheld.json");
            var result = new IdentityHashMap<Item, Icon>();
            for (var entry : models.entrySet()) {
                var id = entry.getKey();
                var model = entry.getValue();
                if (!id.getNamespace().equals("ic2") || model.getClass() != CuboidItemModelWrapper.class) continue;
                try {
                    var quads = ((FlatModelAccess) model).ic2$quads();
                    if (quads.isEmpty()) continue;
                    var sprite = quads.all().getFirst().materialInfo().sprite();
                    if (!sprite.transparency().hasTranslucent() || sprite.isAnimated()
                            || !sprite.atlasLocation().equals(TextureAtlas.LOCATION_ITEMS)
                            || !geometry(quads, sprite) || !original(rm, id, sprite.contents().name(), handheld)) continue;
                    Span[] spans = mask(sprite);
                    if (spans == null) continue;
                    BuiltInRegistries.ITEM.getOptional(id).ifPresent(item ->
                            result.put(item, new Icon(id, model, quads, sprite, sprite.contents().width(), spans)));
                } catch (IOException | RuntimeException ignored) {
                    // Unknown pack contents and custom models keep the ordinary item renderer.
                }
            }
            icons = Collections.unmodifiableMap(result);
            LOG.log(System.Logger.Level.DEBUG, "IC2 flat GUI models: {0}", icons.size());
        } catch (IOException | RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Keeping ordinary GUI item rendering", e);
        }
    }

    private static boolean vanilla(ResourceManager rm, String path) {
        var entries = rm.getResourceStack(Identifier.withDefaultNamespace(path));
        return entries.size() == 1 && entries.getFirst().sourcePackId().equals("vanilla");
    }

    private static boolean itemAtlas(ResourceManager rm) throws IOException {
        var entries = rm.getResourceStack(Identifier.withDefaultNamespace("atlases/items.json"));
        if (entries.isEmpty() || !entries.getFirst().sourcePackId().equals("vanilla")) return false;
        if (entries.size() == 1) return true;
        // Only NeoForge's built-in trim definitions may supplement the vanilla atlas.
        if (entries.size() != 2 || !entries.getLast().sourcePackId().equals("mod/neoforge")) return false;
        try (var reader = entries.getLast().openAsReader()) {
            return JsonParser.parseString("""
                    {"sources":[{"type":"neoforge:directory_paletted_permutations","palette_key":"minecraft:trim_base",
                                 "palettes":"trim","textures":"trims/items"}]}
                    """).equals(JsonParser.parseReader(reader));
        }
    }

    private static JsonObject read(ResourceManager rm, Identifier path) throws IOException {
        var resource = rm.getResourceOrThrow(path);
        String owner = resource.sourcePackId();
        if (!owner.equals("ic2") && !owner.equals("mod/ic2")) return null;
        try (var reader = resource.openAsReader()) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static boolean original(ResourceManager rm, Identifier id, Identifier sprite, boolean handheld) throws IOException {
        if (!sprite.getNamespace().equals("ic2") || !sprite.getPath().startsWith("item/")) return false;
        var image = sprite.withPath("textures/" + sprite.getPath() + ".png");
        var metadata = image.withPath(image.getPath() + ".mcmeta");
        if (!rm.getResourceOrThrow(image).sourcePackId().equals("ic2/classic")
                || rm.listPacks().anyMatch(p -> p.getResource(PackType.CLIENT_RESOURCES, metadata) != null)) return false;
        var root = read(rm, id.withPath("items/" + id.getPath() + ".json"));
        if (root == null || !root.keySet().equals(Set.of("model"))) return false;
        var model = root.getAsJsonObject("model");
        if (!model.keySet().equals(Set.of("type", "model")) || !model.get("type").getAsString().equals("minecraft:model")
                || !model.get("model").getAsString().equals("ic2:item/" + id.getPath())) return false;
        var child = read(rm, id.withPath("models/item/" + id.getPath() + ".json"));
        if (child == null || !child.keySet().equals(Set.of("parent", "textures"))) return false;
        String parent = child.get("parent").getAsString();
        var textures = child.getAsJsonObject("textures");
        return (parent.equals("minecraft:item/generated") || handheld && parent.equals("minecraft:item/handheld"))
                && textures.keySet().equals(Set.of("layer0")) && textures.get("layer0").getAsString().equals(sprite.toString());
    }

    private static boolean geometry(ItemQuads quads, TextureAtlasSprite sprite) {
        int front = 0, back = 0;
        for (var q : quads.all()) {
            if (q.materialInfo().sprite() != sprite || q.materialInfo().lightEmission() != 0) return false;
            if (q.direction() == Direction.NORTH) back++;
            if (q.direction() != Direction.SOUTH) continue;
            if (++front != 1) return false;
            int corners = 0;
            for (int i = 0; i < 4; i++) {
                var p = q.position(i);
                int x = Math.round(p.x()), y = Math.round(p.y());
                if (x < 0 || x > 1 || y < 0 || y > 1 || Math.abs(p.x()-x) > 1e-5 || Math.abs(p.y()-y) > 1e-5)
                    return false;
                corners |= 1 << (x + 2*y);
                float u = (UVPair.unpackU(q.packedUV(i))-sprite.getU0())/(sprite.getU1()-sprite.getU0());
                float v = (UVPair.unpackV(q.packedUV(i))-sprite.getV0())/(sprite.getV1()-sprite.getV0());
                if (!(Math.abs(u-x) < .015 && Math.abs(v-(1-y)) < .015)) return false;
            }
            if (corners != 15) return false;
        }
        return front == 1 && back == 1;
    }

    /** Skip only alpha 1..25, matching the item cutout. Zero is discarded by TEXTURED itself. */
    private static Span[] mask(TextureAtlasSprite sprite) {
        int n = sprite.contents().width();
        if (n != sprite.contents().height() || n != 16 && n != 32) return null;
        var image = ((FlatSpriteAccess) sprite.contents()).ic2$originalImage();
        if (image.getWidth() != n || image.getHeight() != n) return null;
        boolean translucent = false;
        var result = new ArrayList<Span>();
        for (int y = 0; y < n; y++) {
            int from = 0;
            for (int x = 0; x <= n; x++) {
                int a = x == n ? -1 : image.getPixel(x,y) >>> 24;
                if (a == 0 || a >= 26) {
                    if (a > 0 && a < 255) translucent = true;
                    continue;
                }
                if (x > from) {
                    int i = result.size()-1;
                    while (i >= 0) {
                        var prev = result.get(i);
                        if (prev.y1 == y && prev.x0 == from && prev.x1 == x) {
                            result.set(i, new Span(from, prev.y0, x, y+1));
                            break;
                        }
                        --i;
                    }
                    if (i < 0) result.add(new Span(from, y, x, y+1));
                    if (result.size() > 32) return null;
                }
                from = x+1;
            }
        }
        return translucent ? result.toArray(Span[]::new) : null;
    }

    public static boolean draw(GuiGraphicsExtractor graphics, GuiItemRenderState item, ItemStack stack) {
        // Unrelated items only pay an identity lookup. Never trust a substituted ITEM_MODEL.
        var icon = icons.get(stack.getItem());
        if (icon == null || !icon.id.equals(stack.get(DataComponents.ITEM_MODEL))
                || stack.has(DataComponents.CUSTOM_MODEL_DATA) || stack.hasFoil()) return false;
        var state = item.itemStackRenderState();
        if (state.isEmpty() || state.isAnimated() || state.isOversizedInGui() || state.usesBlockLight()
                || !(state.getModelIdentity() instanceof List<?> key) || key.size() != 1 || key.getFirst() != icon.model)
            return false;
        var access = (FlatStateAccess) state;
        if (access.ic2$layerCount() != 1) return false;
        var layer = (FlatLayerAccess) access.ic2$layers()[0];
        if (layer.ic2$quads() != icon.quads || layer.ic2$renderer() != null || layer.ic2$tints() != null
                || layer.ic2$foil() != ItemStackRenderState.FoilType.NONE
                || layer.ic2$itemTransform() != ItemTransform.NO_TRANSFORM || !IDENTITY.equals(layer.ic2$localTransform()))
            return false;

        var pose = graphics.pose();
        int n = icon.size;
        if (!item.pose().equals(pose, 0) || pose.m00() != 1 || pose.m11() != 1 || pose.m10() != 0 || pose.m01() != 0
                || pose.m20() != Math.rint(pose.m20()) || pose.m21() != Math.rint(pose.m21())
                || Minecraft.getInstance().getWindow().getGuiScale()*16 % n != 0) return false;
        var sprite = icon.sprite;
        pose.pushMatrix();
        try {
            pose.translate(item.x(), item.y());
            pose.scale(16f/n);
            for (Span r : icon.spans) {
                graphics.blit(sprite.atlasLocation(), r.x0, r.y0, r.x1, r.y1,
                        sprite.getU((float)r.x0/n), sprite.getU((float)r.x1/n),
                        sprite.getV((float)r.y0/n), sprite.getV((float)r.y1/n));
            }
        } finally {
            pose.popMatrix();
        }
        return true;
    }

    private FlatIcons() {}
}
