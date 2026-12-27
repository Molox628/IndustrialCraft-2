package ic2.port.client;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;

/** The original item animation uses the same wave mask as several fluids in the imported IC2 pack. */
final class WaterSprite {
    private WaterSprite() {}

    static byte[] create(PackResources pack) throws IOException {
        var distilled = read(pack, "distilled_water");
        var hot = read(pack, "hot_water");
        var biomass = read(pack, "biomass");
        var creosote = read(pack, "creosote");
        var result = new BufferedImage(16, 512, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < result.getHeight(); y++) for (int x = 0; x < result.getWidth(); x++) {
            result.setRGB(x, y, WaterPalette.water(distilled.getRGB(x, y), hot.getRGB(x, y),
                    biomass.getRGB(x, y), creosote.getRGB(x, y)));
        }
        var png = new ByteArrayOutputStream();
        if (!ImageIO.write(result, "png", png)) throw new IOException("Missing PNG encoder");
        return png.toByteArray();
    }

    private static BufferedImage read(PackResources pack, String fluid) throws IOException {
        var path = Identifier.parse("ic2:textures/block/fluid/" + fluid + "_still.png");
        var file = pack.getResource(PackType.CLIENT_RESOURCES, path);
        if (file == null) throw new IOException("Missing strip " + path);
        try (var stream = file.get()) {
            var image = ImageIO.read(stream);
            if (image == null || image.getWidth() != 16 || image.getHeight() != 512)
                throw new IOException("Unexpected strip " + path);
            return image;
        }
    }
}
