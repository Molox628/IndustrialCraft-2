package ic2.port.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;

/** GUI-only variants built from the active IC2 pack. Recomputed on resource reload. */
public final class InventoryIcons {
    private static final String CLASSIC = "ic2/classic";
    private static final String INVENTORY = "ic2/inventory";
    private static final PackType CLIENT = PackType.CLIENT_RESOURCES;
    private final List<PackResources> packs;
    private final Map<Identifier, byte[]> files = new HashMap<>();

    private InventoryIcons(List<PackResources> packs) {
        this.packs = packs;
    }

    private static boolean base(String pack) {
        return "ic2".equals(pack) || "mod/ic2".equals(pack);
    }

    private static String source(Identifier id, String prefix) {
        var path = id.withPath(prefix + id.getPath() + ".json");
        return Minecraft.getInstance().getResourceManager().getResource(path)
                .map(r -> r.sourcePackId()).orElse("");
    }

    private static boolean model(String pack) {
        return pack.isEmpty() || base(pack) || "ic2/foliage".equals(pack);
    }

    public static boolean owns(Identifier id) {
        String item = source(id, "items/");
        if (id.getNamespace().equals("minecraft")) return INVENTORY.equals(item);
        if (!base(item) && !INVENTORY.equals(item)) return false;
        if (id.getPath().equals("rubber_leaves") && !INVENTORY.equals(item)) return false;
        if (!model(source(id, "models/block/")) || !model(source(id, "models/item/"))) return false;
        // A pack can replace the geometry shared by several IDs without touching the children.
        if (id.getPath().startsWith("chargepad_"))
            return base(source(id.withPath("chargepad_base"), "models/block/"));
        if (id.getPath().equals("luminator_flat"))
            return base(source(id.withPath("luminator_shape_flat"), "models/block/"));
        if (id.getPath().endsWith("_storage_box"))
            return base(source(id.withPath("storage_box"), "models/item/"));
        return true;
    }

    public static void install(List<PackResources> packs) {
        int position = -1;
        boolean classic = false;
        for (int i = 0; i < packs.size(); i++) {
            String id = packs.get(i).packId();
            if (base(id) || id.equals("ic2/foliage")) position = i;
            if (id.equals(CLASSIC)) classic = true;
        }
        if (!classic || position < 0) return;
        var icons = new InventoryIcons(packs);
        try {
            icons.leaves();
            icons.copper("copper_ore");
            icons.copper("copper_block");
            icons.material("storage_box", "wooden_storage_box", "steel_storage_box");
            icons.material("pipe_side", "bronze_pipe_tiny", "bronze_pipe_small",
                    "bronze_pipe_medium", "bronze_pipe_large");
        } catch (IOException | RuntimeException e) {
            System.getLogger("ic2.resources").log(System.Logger.Level.WARNING, "Using default IC2 item models", e);
            return;
        }
        try {
            icons.water();
        } catch (IOException | RuntimeException e) {
            System.getLogger("ic2.resources").log(System.Logger.Level.WARNING, "Using default IC2 water tint", e);
        }
        if (!icons.files.isEmpty()) packs.add(position + 1, ClientMemoryPack.inventory(icons.files));
    }

    private PackResources provider(Identifier id) {
        for (var pack : packs.reversed()) if (pack.getResource(CLIENT, id) != null) return pack;
        return null;
    }

    private String owner(Identifier id) {
        var pack = provider(id);
        return pack == null ? "" : pack.packId();
    }

    private void leaves() throws IOException {
        var item = Identifier.parse("ic2:items/rubber_leaves.json");
        if (!base(owner(item)) || !"ic2/foliage".equals(owner(Identifier.parse("ic2:models/block/rubber_leaves.json")))
                || !base(owner(Identifier.parse("ic2:models/item/rubber_leaves.json")))) return;
        try (var stream = InventoryIcons.class.getResourceAsStream("/ic2/foliage-item.json")) {
            if (stream == null) throw new IOException("Missing foliage item");
            files.put(item, stream.readAllBytes());
        }
    }

    private void copper(String name) {
        var item = Identifier.withDefaultNamespace("items/" + name + ".json");
        if (!owner(item).equals("vanilla") || provider(Identifier.parse("ic2:models/item/" + name + ".json")) != null
                || !owner(Identifier.withDefaultNamespace("models/block/" + name + ".json")).equals("vanilla")
                || !owner(Identifier.withDefaultNamespace("textures/block/" + name + ".png")).equals(CLASSIC)) return;
        // The native block remains unchanged. Only the imported item needs Forge's left-hand transform.
        files.put(item, ("""
                {"model":{"type":"minecraft:model","model":"ic2:item/%s"}}
                """).formatted(name).getBytes(StandardCharsets.UTF_8));
        files.put(Identifier.parse("ic2:models/item/" + name + ".json"), ("""
                {"parent":"minecraft:block/%s","display":{"thirdperson_lefthand":{
                    "rotation":[75,-45,0],"translation":[0,2.5,0],"scale":[0.375,0.375,0.375]}}}
                """).formatted(name).getBytes(StandardCharsets.UTF_8));
    }

    private JsonObject definition(Identifier id) throws IOException {
        try (var stream = provider(id).getResource(CLIENT, id).get()) {
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    // Only the two water item models and their partial cell variant use this
    // sprite. Neither vanilla water nor the imported distilled water is replaced.
    private void water() throws IOException {
        var sprite = Identifier.parse("ic2:textures/block/fluid/water_still.png");
        var meta = sprite.withPath(s -> s + ".mcmeta");
        var layers = new HashMap<Identifier, byte[]>();
        waterModels(layers, "water_sheet", List.of("water_sheet"));
        waterModels(layers, "water_cell", List.of("water_cell", "partial_water_cell"));
        if (layers.isEmpty()) return;
        // A pack replacing only the new PNG owns its own timing as well. A
        // replacement for the old distilled mask keeps the original tinted model.
        if (provider(sprite) == null) {
            var source = Identifier.parse("ic2:textures/block/fluid/distilled_water_still.png");
            var sourceMeta = source.withPath(s -> s + ".mcmeta");
            if (!CLASSIC.equals(owner(source)) || !CLASSIC.equals(owner(sourceMeta))) return;
            // Read all companion masks from the same validated archive.
            var pack = provider(source);
            layers.put(sprite, WaterSprite.create(pack));
            if (provider(meta) == null) {
                try (var stream = pack.getResource(CLIENT, sourceMeta).get()) {
                    layers.put(meta, stream.readAllBytes());
                }
            }
        }
        files.putAll(layers);
    }

    private void waterModels(Map<Identifier, byte[]> layers, String name, List<String> items) throws IOException {
        var model = Identifier.parse("ic2:models/item/" + name + ".json");
        if (!base(owner(model))) return;
        for (String id : items) if (!base(owner(Identifier.parse("ic2:items/" + id + ".json")))) return;
        var geometry = definition(model);
        geometry.getAsJsonObject("textures").addProperty(name.equals("water_sheet") ? "layer0" : "fluid",
                "ic2:block/fluid/water_still");
        layers.put(model, geometry.toString().getBytes(StandardCharsets.UTF_8));
        for (String id : items) {
            var item = Identifier.parse("ic2:items/" + id + ".json");
            var selector = definition(item);
            var layer = selector.getAsJsonObject("model");
            if (layer.has("models")) layer = layer.getAsJsonArray("models").get(1).getAsJsonObject();
            layer.remove("tints");
            layers.put(item, selector.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private void material(String surface, String... names) throws IOException {
        var texture = Identifier.parse("ic2:textures/block/" + surface + ".png");
        var pack = provider(texture);
        if (pack == null || !CLASSIC.equals(pack.packId())) return;
        BufferedImage image;
        try (var stream = pack.getResource(CLIENT, texture).get()) {
            image = ImageIO.read(stream);
        }
        if (image == null || image.getWidth() != image.getHeight()) return;
        for (String name : names) {
            var item = Identifier.parse("ic2:items/" + name + ".json");
            if (!base(owner(item))) continue;
            var selector = definition(item);
            var gui = selector.getAsJsonObject("model").getAsJsonArray("cases").get(0)
                    .getAsJsonObject().getAsJsonObject("model");
            var model = Identifier.parse(gui.get("model").getAsString()).withPath(s -> "models/" + s + ".json");
            if (!base(owner(model))) continue;
            var geometry = definition(model);
            int tint = gui.getAsJsonArray("tints").get(1).getAsJsonObject().get("value").getAsInt();
            String top = "block/ic2_gui_" + surface + "_" + Integer.toHexString(tint);
            var sprite = Identifier.parse("ic2:textures/" + top + ".png");
            if (!files.containsKey(sprite)) files.put(sprite, shade(image, tint));
            geometry.getAsJsonObject("textures").addProperty("lit_top", "ic2:" + top);
            var face = geometry.getAsJsonArray("elements").get(0).getAsJsonObject()
                    .getAsJsonObject("faces").getAsJsonObject("up");
            face.addProperty("texture", "#lit_top");
            face.remove("tintindex");
            gui.addProperty("model", "ic2:item/ic2_gui_" + name);
            files.put(Identifier.parse("ic2:models/item/ic2_gui_" + name + ".json"),
                    geometry.toString().getBytes(StandardCharsets.UTF_8));
            files.put(item, selector.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    // Fixed-function lighting multiplied by tint before clamping. Quantizing the
    // tint first loses a channel on some texels, even with the correct normals.
    private static byte[] shade(BufferedImage image, int tint) throws IOException {
        var out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++)
            out.setRGB(x, y, InventoryLight.litTop(image.getRGB(x, y), tint));
        var png = new ByteArrayOutputStream();
        if (!ImageIO.write(out, "png", png)) throw new IOException("Missing PNG encoder");
        return png.toByteArray();
    }
}
