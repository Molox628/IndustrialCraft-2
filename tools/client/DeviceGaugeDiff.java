import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

/** Compare the same rectangular gauge on the two live clients, both using scale 2. */
public final class DeviceGaugeDiff {
    private record Area(String screen, String name, int x, int y, int width, int height) {
        BufferedImage read(Path root, int pct) throws Exception {
            var file = root.resolve(screen + "-gauge-" + pct + ".png");
            var image = ImageIO.read(file.toFile());
            int panelHeight = screen.equals("chunk_loader") ? 250 : 166;
            int left = (image.getWidth() / 2 - 176) / 2 * 2;
            int top = (image.getHeight() / 2 - panelHeight) / 2 * 2;
            return image.getSubimage(left + x*2, top + y*2, width*2, height*2);
        }
    }

    private static final List<Area> AREAS = List.of(
            new Area("electrolyzer", "water", 60, 36, 54, 23),
            new Area("electrolyzer", "bolt", 12, 44, 7, 13),
            new Area("magnetizer", "bolt", 11, 28, 7, 13),
            new Area("coke_kiln", "fuel", 71, 36, 13, 13),
            new Area("chunk_loader", "bolt", 12, 125, 7, 13));

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Expected 1.12.2 and 26.4 screenshot directories");
        int total = 0, differences = 0;
        System.out.println("machine\tgauge\tpct\ttotal\tdifferences\tmaxDelta");
        for (var area : AREAS) {
            for (int pct : new int[]{0,1,10,25,33,50,67,75,90,99,100}) {
                var old = area.read(Path.of(args[0]), pct);
                var actual = area.read(Path.of(args[1]), pct);
                int count = 0, max = 0;
                for (int y=0; y<old.getHeight(); y++) for (int x=0; x<old.getWidth(); x++) {
                    int a = old.getRGB(x,y), b = actual.getRGB(x,y);
                    if (((a^b)&0xffffff)!=0) {
                        count++;
                        for (int s=0; s<24; s+=8)
                            max = Math.max(max, Math.abs((a >> s & 255) - (b >> s & 255)));
                    }
                    total++;
                }
                differences += count;
                System.out.printf("%s\t%s\t%d\t%d\t%d\t%d%n", area.screen, area.name, pct,
                        old.getWidth()*old.getHeight(), count, max);
            }
        }
        if (differences!=0) throw new AssertionError(differences + "/" + total + " differing pixels");
        System.err.println("PASS DeviceGaugeDiff pixels=" + total);
    }
}
