package ic2probe;

import ic2.port.devices.DeviceMenu;
import java.awt.image.BufferedImage;
import java.util.BitSet;
import java.nio.file.Files;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import static ic2.port.devices.DeviceLayout.Field.*;
import static ic2probe.UXProbe.*;

/** With ic2.guiSurvey and ic2.loaderMap in the disposable IC2Review world only. */
final class LoaderMapProbe {
    // Relative GUI coordinates, mouse button, and the bit toggled on the server (-1 means no change).
    private static final int[][] CLICKS={
            {25,17,0,-1}, {26,16,0,-1}, {26,17,1,-1}, {90,81,0,-1},
            {26,17,0,0}, {41,32,0,0}, {169,160,0,80}, {170,160,0,-1},
            {169,161,0,-1}, {153,144,0,70}, {169,160,0,80}, {153,144,0,70}, {106,81,0,41}
    };
    private static final BlockPos SAMPLE=new BlockPos(21,92,4);
    private final BitSet expected=new BitSet();
    private int step, delay, wait;
    private long started;

    private static int pixel(Minecraft mc,String name,int x,int y) throws Exception {
        BufferedImage image=ImageIO.read(mc.gameDirectory.toPath().resolve("screenshots/"+name+".png").toFile());
        int scale=mc.getWindow().getGuiScale();
        int left=(mc.getWindow().getGuiScaledWidth()-176)/2,top=(mc.getWindow().getGuiScaledHeight()-250)/2;
        return image.getRGB((left+x)*scale,(top+y)*scale)&0xffffff;
    }


    // Test the same terrain through the actual screenshot before and after the selection tint changes.
    private static final String[] SURFACES={"generator","nuclear_reactor","copper_cable","wall",
            "reinforced_stone","iron_scaffold","wooden_storage_box","basalt","iron_fence","reactor_vessel"};
    private static final int[] COLORS={0xa7a7a7,0xa7a7a7,0xc7c7c7,0x707070,
            0x707070,0x8f7748,0x8f7748,0x707070,0xa7a7a7,0x707070};
    private static void surfaces(Minecraft mc,String name,int tint) throws Exception {
        for (int i=0;i<SURFACES.length;i++) {
            int color=pixel(mc,name,105+i,88);
            for (int shift:new int[]{0,8,16}) {
                int expected=((COLORS[i]>>shift&255)*207+(tint>>shift&255)*48+127)/255;
                if (Math.abs((color>>shift&255)-expected)>1)
                    throw new AssertionError(name+" "+SURFACES[i]+" actual="+Integer.toHexString(color)+" channel="+shift+" wanted="+expected);
            }
        }
    }

    private static final String WIRE="ic2:copper_cable";
    private static final String[][] STACKS={
            {"glass",WIRE}, {WIRE,"glass"}, {"air",WIRE}, {"air",WIRE+"{ic2Foam:1}"},
            {"air",WIRE+"{ic2Foam:2}"}, {"oak_leaves[persistent=true]",WIRE,"glass"},
            {"ic2:reinforced_glass",WIRE}, {"glass","glass",WIRE}, {WIRE,"glass",WIRE},
            {"glass","water",WIRE,"glass"}, {"glass","glass",WIRE},
            {"glass","ic2:foam"}, {"glass","ic2:reinforced_foam"}, {"glass","glass"},
            {"glass","ic2:coolant",WIRE}, {"glass","glass"}};
    private static final int[] HEIGHT_RGB={0,0xc7c7c7,0x707070,0x707070,0xc7c7c7,0xc7c7c7,0,0,0xc7c7c7,0xc7c7c7,
            0,0,0,0,0,0};
    private static final int[] UPPER_RGB={0x707070,0,0xc7c7c7,0xc7c7c7,0,0,0x707070};
    private static void stacks(Minecraft mc,String name,int tint) throws Exception {
        for (int i=0;i<STACKS.length+UPPER_RGB.length;i++) {
            int color=pixel(mc,name,105+i%16,i<16?90:92);
            int raw=i<16?HEIGHT_RGB[i]:UPPER_RGB[i-16];
            for (int shift:new int[]{0,8,16}) {
                int expected=((raw>>shift&255)*207+(tint>>shift&255)*48+127)/255;
                if (Math.abs((color>>shift&255)-expected)>1)
                    throw new AssertionError(name+" column "+i+" got="+Integer.toHexString(color)+" channel="+shift+" wanted="+expected);
            }
        }
    }

    boolean tick(Minecraft mc) throws Exception {
        if (delay-->0) return false;
        var shots=mc.gameDirectory.toPath().resolve("screenshots");
        if (step==0) {
            for (String name:new String[]{"chunk_loader","toggle","stone","grass"})
                if (Files.exists(shots.resolve(name+".png"))) throw new AssertionError("Existing map capture "+name);
            commands(mc,"gamemode survival @a","clear @a","time set day","weather clear",
                    "fill 4 77 5 13 77 14 minecraft:stone","fill 4 78 5 13 84 14 minecraft:air",
                    "tp @a 8.5 78 11.5 180 20","gamerule minecraft:do_mob_spawning false",
                    "fill -32 92 -32 47 92 47 minecraft:grass_block","setblock 8 78 8 ic2:chunk_loader");
            for (int i=0;i<SURFACES.length;i++)
                commands(mc,"setblock "+(16+i)+" 93 8 ic2:"+SURFACES[i]);
            commands(mc,"gamerule minecraft:random_tick_speed 0",
                    "fill 16 92 10 31 92 10 stone","fill 24 94 9 26 94 11 glass","fill 29 94 9 31 94 11 glass",
                    "fill 16 92 12 18 92 12 stone","setblock 16 122 12 "+WIRE,
                    "fill 17 93 12 17 121 12 ic2:reinforced_glass","setblock 17 122 12 "+WIRE,
                    "setblock 18 95 12 "+WIRE+"{ic2Foam:2}","setblock 18 122 12 glass",
                    "fill 19 92 12 22 92 12 stone","setblock 19 93 12 oak_slab","setblock 19 94 12 "+WIRE,
                    "setblock 20 93 12 cobblestone_stairs","setblock 20 94 12 glass",
                    "setblock 21 93 12 glass","setblock 21 94 12 slime_block","setblock 22 94 12 piston");
            for (int i=0;i<STACKS.length;i++)
                for (int j=0;j<STACKS[i].length;j++)
                    if (!"air".equals(STACKS[i][j]))
                        commands(mc,"setblock "+(16+i)+" "+(93+j)+" 10 "+STACKS[i][j]);
            expected.set(40);
            delay=40;
        } else if (step==1) {
            for (int i=0;i<STACKS.length;i++) {
                StringBuilder light=new StringBuilder();
                for (int j=0;j<STACKS[i].length;j++) {
                    var p=new BlockPos(16+i,93+j,10);
                    var state=mc.level.getBlockState(p);
                    String wanted=STACKS[i][j].split("[{\\[]",2)[0];
                    if (!state.is(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                            net.minecraft.resources.Identifier.parse(wanted)))) throw new AssertionError(p+" "+state+" wanted "+wanted);
                    light.append(state.getLightDampening()).append(',');
                }
                System.out.println("IC2_HEIGHT column="+i+" dampening="+light);
            }
            for (int i=0;i<3;i++) {
                if (mc.level.getBlockState(new BlockPos(16+i,122,12)).isAir()) throw new AssertionError("Missing tower "+i);
            }
            var tops=new net.minecraft.world.level.block.Block[]{
                    Blocks.OAK_SLAB,Blocks.COBBLESTONE_STAIRS,Blocks.SLIME_BLOCK,Blocks.PISTON};
            for (int i=0;i<tops.length;i++) {
                var p=new BlockPos(19+i,i<2?93:94,12);
                if (!mc.level.getBlockState(p).is(tops[i])) throw new AssertionError("Missing "+tops[i]+" at "+p);
            }
            open(mc,8);
            delay=30;
        } else {
            var menu=(DeviceMenu)mc.player.containerMenu;
            var bits=BitSet.valueOf(new long[]{Integer.toUnsignedLong(menu.value(MAP0)) | (long)menu.value(MAP1)<<32,
                    Integer.toUnsignedLong(menu.value(MAP2))});
            if (!bits.equals(expected)) throw new AssertionError(step+" expected "+expected+" got "+bits);
            int i=step-3;
            if (i<0) {
                screenshot(mc,"chunk_loader");
                delay=8;
            } else if (i<CLICKS.length) {
                int[] click=CLICKS[i];
                InteractionProbe.click(mc,click[0],click[1],click[2],false);
                if (click[3]>=0) expected.flip(click[3]);
                delay=8;
            } else switch (i-CLICKS.length) {
                case 0 -> { screenshot(mc,"toggle"); delay=6; }
                case 1 -> {
                    started=mc.level.getGameTime();
                    commands(mc,"setblock 21 92 4 minecraft:stone");
                    delay=4;
                }
                case 2 -> {
                    if (!mc.level.getBlockState(SAMPLE).is(Blocks.STONE)) throw new AssertionError("Stone not received");
                    screenshot(mc,"stone");
                    delay=2;
                }
                case 3 -> { commands(mc,"setblock 21 92 4 minecraft:grass_block"); delay=4; }
                case 4 -> {
                    long ticks=mc.level.getGameTime()-started;
                    if (ticks>=20 || !mc.level.getBlockState(SAMPLE).is(Blocks.GRASS_BLOCK))
                        throw new AssertionError("Grass not restored within one second, ticks="+ticks);
                    System.out.println("IC2_MAP clicks="+CLICKS.length+" selection="+bits+" terrain ticks="+ticks);
                    screenshot(mc,"grass");
                    delay=15;
                }
                default -> {
                    if (!Files.isRegularFile(shots.resolve("grass.png")) && ++wait<100) return false;
                    stacks(mc,"chunk_loader",0xff0000);
                    stacks(mc,"toggle",0x00ff00);
                    System.out.println("IC2_HEIGHT_PASS stacks="+STACKS.length+" towers=3 tints=2 vanilla=4");
                    surfaces(mc,"chunk_loader",0xff0000);
                    surfaces(mc,"toggle",0x00ff00);
                    System.out.println("IC2_SURFACE_PASS columns="+SURFACES.length+" tints=2");
                    int red=pixel(mc,"chunk_loader",110,84),green=pixel(mc,"toggle",110,84);
                    int stone=pixel(mc,"stone",110,84),grass=pixel(mc,"grass",110,84);
                    System.out.printf("IC2_MAP red=%06x green=%06x stone=%06x grass=%06x%n",red,green,stone,grass);
                    if (red==green || green!=pixel(mc,"chunk_loader",94,84) || stone==green || grass!=green
                            || pixel(mc,"stone",111,84)!=green) throw new AssertionError("Stale terrain or incorrect tint");
                    return true;
                }
            }
        }
        step++;
        return false;
    }
}
