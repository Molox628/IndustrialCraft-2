package ic2.port.client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.AbstractPackMetadataResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackCompatibility;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.world.flag.FeatureFlagSet;

/** Small client-only overlays. No changes to the game assets or the imported ZIP. */
final class ClientMemoryPack extends AbstractPackMetadataResources implements PackResources, Pack.ResourcesSupplier {
    private final Set<Identifier> sprites;
    private final IoSupplier<InputStream> icon;
    private final Map<Identifier, IoSupplier<InputStream>> resources = new HashMap<>();

    private ClientMemoryPack(PackLocationInfo location, Set<Identifier> sprites, byte[] bytes, Map<String, byte[]> files) {
        super(location);
        this.sprites = sprites;
        icon = () -> new ByteArrayInputStream(bytes);
        files.forEach((path, payload) -> resources.put(Identifier.fromNamespaceAndPath("ic2", path),
                () -> new ByteArrayInputStream(payload)));
    }

    static PackResources inventory(Map<Identifier, byte[]> files) {
        var location = new PackLocationInfo("ic2/inventory", Component.literal("IC²"), PackSource.BUILT_IN, Optional.empty());
        var pack = new ClientMemoryPack(location, Set.of(), new byte[0], Map.of());
        files.forEach((id, bytes) -> pack.resources.put(id, () -> new ByteArrayInputStream(bytes)));
        return pack;
    }

    static Pack pending(Set<Identifier> sprites, Map<String, byte[]> labels) throws IOException {
        var title = Component.translatable("ic2.setup.title");
        var location = new PackLocationInfo("ic2/pending", title, PackSource.BUILT_IN, Optional.empty());
        try (var stream = ClientMemoryPack.class.getResourceAsStream("/ic2/pending.png")) {
            if (stream == null) throw new IOException("Missing IC2 placeholder");
            return new Pack(location, new ClientMemoryPack(location, sprites, stream.readAllBytes(), labels),
                    new Pack.Metadata(title, PackCompatibility.COMPATIBLE, FeatureFlagSet.of(), List.of()),
                    new PackSelectionConfig(true, Pack.Position.BOTTOM, true));
        }
    }

    static Pack foliage(byte[] leaf, byte[] model) {
        var title = Component.translatable("block.ic2.rubber_leaves");
        var location = new PackLocationInfo("ic2/foliage", title, PackSource.BUILT_IN, Optional.empty());
        var sprite = Identifier.fromNamespaceAndPath("ic2", "textures/block/rubber_leaves.png");
        return new Pack(location, new ClientMemoryPack(location, Set.of(sprite), leaf,
                Map.of("models/block/rubber_leaves.json", model)),
                new Pack.Metadata(title, PackCompatibility.COMPATIBLE, FeatureFlagSet.of(), List.of()),
                new PackSelectionConfig(true, Pack.Position.BOTTOM, true));
    }

    @Override public IoSupplier<InputStream> getResource(PackType type, Identifier name) {
        if (type != PackType.CLIENT_RESOURCES) return null;
        return sprites.contains(name) ? icon : resources.get(name);
    }

    @Override public void listResources(PackType type, String namespace, String prefix, ResourceOutput output) {
        if (type != PackType.CLIENT_RESOURCES) return;
        resources.forEach((id, data) -> {
            if (id.getNamespace().equals(namespace) && id.getPath().startsWith(prefix)) output.accept(id, data);
        });
        for (var id : sprites) if (id.getNamespace().equals(namespace) && id.getPath().startsWith(prefix)) output.accept(id, icon);
    }

    @Override public Set<String> getNamespaces(PackType type) {
        if (type != PackType.CLIENT_RESOURCES) return Set.of();
        return resources.keySet().stream().anyMatch(id -> id.getNamespace().equals("minecraft"))
                ? Set.of("ic2", "minecraft") : Set.of("ic2");
    }
    @Override public IoSupplier<InputStream> getRootResource(String... path) { return null; }
    @Override public PackResources openMetadata(PackLocationInfo location) { return this; }
    @Override public Stream<PackResources> openResources(PackLocationInfo location, Pack.Metadata metadata) {
        return Stream.of(this);
    }
    @Override public void close() {}
}
