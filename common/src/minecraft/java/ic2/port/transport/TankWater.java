package ic2.port.transport;

import com.google.gson.JsonParser;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/** Only IC2 GUI slots and tanks use this sprite without alpha blending.
 * Water in the world and item models retains its own material and transparency. */
public final class TankWater {
    private static final Identifier SPRITE = Identifier.parse("ic2:block/fluid/water_still");
    private static volatile boolean enabled;

    private TankWater() {}

    public static void clear() { enabled = false; }

    /** Check provenance once per resource reload, before allowing the opaque GUI pipeline. */
    public static void prepare(ResourceManager resources) {
        clear();
        try {
            enabled = original(resources, SPRITE, "ic2/inventory")
                    && original(resources, Identifier.withDefaultNamespace("block/water_still"), "vanilla")
                    && originalAtlas(resources);
        } catch (IOException | RuntimeException e) {
            System.getLogger("ic2.resources").log(System.Logger.Level.WARNING, "Using default GUI water", e);
        }
    }

    private static boolean original(ResourceManager resources, Identifier sprite, String owner) {
        var image = sprite.withPath(path -> "textures/" + path + ".png");
        var metadata = image.withPath(path -> path + ".mcmeta");
        return resources.getResource(image).filter(r -> owner.equals(r.sourcePackId())).isPresent()
                && resources.getResource(metadata).filter(r -> owner.equals(r.sourcePackId())).isPresent();
    }

    private static boolean originalAtlas(ResourceManager resources) throws IOException {
        var entries = resources.getResourceStack(Identifier.withDefaultNamespace("atlases/blocks.json"));
        if (entries.isEmpty() || !entries.getFirst().sourcePackId().equals("vanilla")) return false;
        if (entries.size() == 1) return true;
        // NeoForge adds its white sprite to this atlas.
        if (entries.size() != 2 || !entries.getLast().sourcePackId().equals("mod/neoforge")) return false;
        try (var reader = entries.getLast().openAsReader()) {
            return JsonParser.parseString("""
                    {"sources":[{"type":"minecraft:single","resource":"neoforge:white"}]}
                    """).equals(JsonParser.parseReader(reader));
        }
    }

    static TextureAtlasSprite sprite() {
        if (!enabled) return null;
        var atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
        var sprite = atlas.getSprite(SPRITE);
        return sprite != atlas.missingSprite() && sprite.contents().name().equals(SPRITE)
                && sprite.contents().width() == 16 && sprite.contents().height() == 16
                && sprite.isAnimated() ? sprite : null;
    }
}
