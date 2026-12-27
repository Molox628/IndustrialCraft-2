package ic2.port.client;

import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;

/** IC2 used vanilla birch with its own tint. Only bind the old mask on rubber trees. */
final class RubberFoliage {
    private static final String MODEL = "/assets/ic2/models/block/rubber_leaves.json";
    private static final Identifier PROGRAMMER_ART = Identifier.withDefaultNamespace("resourcepacks/programmer_art.zip");
    private static final String BIRCH = "assets/minecraft/textures/block/birch_leaves.png";

    private RubberFoliage() {}

    static void discover(Minecraft mc, Consumer<Pack> output) {
        // Use the built-in pack without enabling it or changing other trees. The normal model
        // still inherits vanilla birch on distributions without the optional Programmer Art pack.
        var vanilla = mc.getVanillaPackResources();
        if (vanilla == null) return;
        var source = vanilla.fullResources().getResource(PackType.CLIENT_RESOURCES, PROGRAMMER_ART);
        if (source == null) return;
        try (var zip = new ZipInputStream(source.get())) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!BIRCH.equals(entry.getName())) continue;
                var image = ImageIO.read(zip);
                if (image == null || image.getWidth() != 16 || image.getHeight() != 16) return;
                output.accept(ClientMemoryPack.foliage(linearMask(image), model()));
                return;
            }
        } catch (IOException | RuntimeException error) {
            System.getLogger("ic2.resources").log(System.Logger.Level.WARNING, "Using current birch leaves", error);
        }
    }

    private static byte[] model() throws IOException {
        try (var stream = RubberFoliage.class.getResourceAsStream(MODEL)) {
            if (stream == null) throw new IOException("Missing rubber leaf model");
            var model = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var textures = new com.google.gson.JsonObject();
            textures.addProperty("all", "ic2:block/rubber_leaves");
            model.add("textures", textures);
            return model.toString().getBytes(StandardCharsets.UTF_8);
        }
    }

    // Reading the raw grayscale channel avoids the lossy gray -> sRGB -> gray
    // conversion in BufferedImage.getRGB. The optional pack also exists in RGB form.
    private static byte[] linearMask(BufferedImage source) throws IOException {
        var mask = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        var raster = source.getRaster();
        boolean gray = source.getColorModel().getColorSpace().getType() == java.awt.color.ColorSpace.TYPE_GRAY
                && raster.getSampleModel().getSampleSize(0) == 8 && !source.isAlphaPremultiplied();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int argb = source.getRGB(x, y);
            int value = gray ? raster.getSample(x, y, 0) : argb & 255;
            mask.setRGB(x, y, (argb & 0xff000000) | value * 0x010101);
        }
        var png = new ByteArrayOutputStream();
        if (!ImageIO.write(mask, "png", png)) throw new IOException("Missing PNG encoder");
        return png.toByteArray();
    }
}
