package ic2.port.audio;

import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;

/** Each local effect keeps its own provider and honours particle pack overrides independently. */
public enum MachineSprites {
    DUST, SMOKE;

    private volatile boolean enabled;
    private volatile Frames cached;

    public boolean active(SpriteSet sprites) {
        return sprites != null && sprites == cached;
    }

    public static void clear() {
        for (var effect : values()) {
            effect.enabled = false;
            effect.cached = null;
        }
    }

    public static void prepare(ResourceManager resources) {
        clear();
        if (!vanilla(resources, "atlases/particles.json")) return;
        for (int i = 0; i < 8; i++) {
            var path = "textures/particle/generic_" + i + ".png";
            if (!vanilla(resources, path) || resources.getResource(Identifier.withDefaultNamespace(path + ".mcmeta")).isPresent())
                return;
        }
        DUST.enabled = vanilla(resources, "particles/dust.json");
        SMOKE.enabled = vanilla(resources, "particles/smoke.json");
    }

    private static boolean vanilla(ResourceManager resources, String path) {
        var stack = resources.getResourceStack(Identifier.withDefaultNamespace(path));
        return stack.size() == 1 && stack.getFirst().sourcePackId().equals("vanilla");
    }

    public SpriteSet wrap(SpriteSet sprites) {
        if (!enabled) return sprites;
        var current = cached;
        if (current != null && current.source == sprites) return current;
        if (sprites.size() != 8) return sprites;
        for (int i = 0; i < 8; i++)
            if (!sprites.get(i, 7).contents().name().equals(Identifier.withDefaultNamespace("generic_" + (7 - i))))
                return sprites;
        var result = new Frames(this, sprites);
        cached = result;
        return result;
    }

    private record Frames(MachineSprites effect, SpriteSet source) implements SpriteSet {
        @Override public TextureAtlasSprite get(int age, int lifetime) {
            if (!effect.active(this)) return source.get(age, lifetime);
            // Initial UV was tile 0. Tile -1 at the expiry boundary has no modern sprite.
            return source.get(age == 0 ? 7 : Math.min(7, age * 8 / lifetime), 7);
        }

        @Override public TextureAtlasSprite first() { return source.first(); }
        @Override public int size() { return source.size(); }
        @Override public TextureAtlasSprite get(RandomSource random) { return source.get(random); }
    }
}
