import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Check live GUI water without assuming that two unrelated clients start on the same tick. */
final class TankGaugeDiff {
    private static BufferedImage read(String jar, String name) throws Exception {
        try (ZipFile zip=new ZipFile(jar); var in=zip.getInputStream(zip.getEntry(name))) {
            return ImageIO.read(in);
        }
    }

    private record Region(String machine, int x, int y, int w, int h, boolean tank) {
        int pixel(BufferedImage common, BufferedImage water, int frame, int level, int dx, int dy) {
            int u=dx/2, v=dy/2;
            if (!tank) return water.getRGB(u,16*frame+v);
            if (level==0) return common.getRGB(74+u,104+v);
            int gauge=common.getRGB(42+u,104+v);
            if ((gauge>>>24)==255) return gauge;
            if ((gauge>>>24)!=0) throw new IllegalArgumentException("Expected opaque gauge markings");
            // A pixel centre exactly on the upper edge was excluded in the reference captures.
            if ((2*dy+1)*100<=4*h*(100-level)) return common.getRGB(10+u,104+v);
            return water.getRGB(u,16*frame+(v+1)%16);
        }

        int[] sample(Path folder,int level) throws Exception {
            var shot=ImageIO.read(folder.resolve(machine+"-gauge-"+level+".png").toFile());
            int left=(shot.getWidth()/2-176)/2*2, top=(shot.getHeight()/2-166)/2*2;
            return shot.getRGB(left+2*x,top+2*y,2*w,2*h,null,0,2*w);
        }
    }

    private static void packs(BufferedImage water,Path folder) throws Exception {
        for (String phase:new String[]{"base","reload","png","atlas","restored"}) {
            var shot=ImageIO.read(folder.resolve("flat-"+phase+".png").toFile());
            int[] gui=shot.getRGB(664,16,32,32,null,0,32);
            int[] vanilla=shot.getRGB(720,16,32,32,null,0,32);
            int differences=0;
            for (int i=0;i<gui.length;i++) if (((gui[i]^vanilla[i])&0xffffff)!=0) differences++;
            boolean override=phase.equals("png") || phase.equals("atlas");
            if ((differences==0)!=override) throw new AssertionError(phase+" vanilla differences "+differences);
            int match=-1;
            for (int frame=0;frame<32;frame++) {
                int i=0;
                while (i<gui.length && ((gui[i]^water.getRGB(i%32/2,frame*16+i/64))&0xffffff)==0) i++;
                if (i==gui.length) match=frame;
            }
            if ((match>=0)==override) throw new AssertionError(phase+" legacy water match "+match);
            if (phase.equals("png")) {
                if (java.util.Arrays.stream(gui).distinct().count()!=1 || (gui[0]&0xffffff)==0x8b8b8b)
                    throw new AssertionError("Solid replacement was not drawn");
            } else if (java.util.Arrays.stream(vanilla).distinct().count()<2)
                throw new AssertionError(phase+" control did not animate");
            System.out.printf("PASS water %s vanillaDifferences=%d referenceFrame=%d%n",phase,differences,match);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length!=3) throw new IllegalArgumentException("Expected 1.12.2 client JAR, IC2 JAR and screenshot directory");
        var water=read(args[0],"assets/minecraft/textures/blocks/water_still.png");
        if (args[1].equals("--packs")) {packs(water,Path.of(args[2]));return;}
        var common=read(args[1],"assets/ic2/textures/gui/common.png");
        if (water.getWidth()!=16 || water.getHeight()!=512) throw new AssertionError("Wrong reference sprite");
        int total=0, errors=0;
        System.out.println("machine\tpercent\tframe\tpixels\tdifferent");
        for (var region:new Region[]{new Region("electrolyzer",79,17,16,16,false),
                                    new Region("ore_washing_plant",64,24,12,47,true)}) {
            for (int level:new int[]{0,1,10,25,33,50,67,75,90,99,100}) {
                int[] actual=region.sample(Path.of(args[2]),level);
                int best=-1, differences=Integer.MAX_VALUE;
                for (int frame=0;frame<32;frame++) {
                    int diff=0;
                    for (int i=0;i<actual.length;i++) {
                        int expected=region.pixel(common,water,frame,level,i%(2*region.w),i/(2*region.w));
                        if (((expected^actual[i])&0xffffff)!=0) diff++;
                    }
                    if (diff<differences) {
                        best=frame;
                        differences=diff;
                    }
                }
                System.out.printf("%s\t%d\t%d\t%d\t%d%n",region.machine,level,best,actual.length,differences);
                total+=actual.length;
                errors+=differences;
            }
        }
        if (errors>0) throw new AssertionError(errors+" out of "+total+" pixels differ");
        System.err.println("PASS TankGaugeDiff pixels="+total);
    }
}
