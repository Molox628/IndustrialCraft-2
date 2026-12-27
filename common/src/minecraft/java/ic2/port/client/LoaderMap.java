package ic2.port.client;

import ic2.port.devices.DeviceMenu;
import ic2.port.devices.LoaderGrid;
import ic2.port.energy.WireEntity;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import static ic2.port.devices.DeviceLayout.Field.*;
import static ic2.port.devices.LoaderGrid.*;

/** The chunk loader map uses only terrain already known to this client. Coalesce same-color map pixels. */
final class LoaderMap {
    private final BlockPos.MutableBlockPos pos=new BlockPos.MutableBlockPos();
    private static final int MAX_VERTICAL_STEPS=262_144;
    private final DeviceMenu menu;
    private int extraSteps;
    LoaderMap(DeviceMenu menu) { this.menu=menu; }

    int selected() {
        return Integer.bitCount(menu.value(MAP0))+Integer.bitCount(menu.value(MAP1))+Integer.bitCount(menu.value(MAP2));
    }
    private boolean selected(int i) {
        return LoaderGrid.bit(i,menu.value(i<32 ? MAP0 : i<64 ? MAP1 : MAP2));
    }

    // The old GUI looked one block above the last light blocker and stepped down only for air.
    private boolean blocksSky(LevelChunk chunk,BlockState state) {
        if (state.hasBlockEntity() && chunk.getBlockEntities().get(pos) instanceof WireEntity wire
                && !wire.isRemoved() && wire.getBlockState()==state)
            return wire.hardened();
        int light=state.getLightDampening();
        if (state.isAir()) return false;
        if (light>1) return !state.is(Blocks.PISTON) && !state.is(Blocks.STICKY_PISTON) && !state.is(Blocks.SNOW);
        var id=BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (id.getNamespace().equals("minecraft")) {
            // Preserve the modern rule for waterlogging. Vanilla lava had zero light opacity.
            if (!state.getFluidState().isEmpty()) return !state.is(Blocks.LAVA) && light>0;
            return switch (id.getPath()) {
                case "dirt_path","farmland","oak_stairs","birch_stairs","jungle_stairs","spruce_stairs",
                        "dark_oak_stairs","acacia_stairs","brick_stairs","sandstone_stairs","red_sandstone_stairs",
                        "stone_brick_stairs","cobblestone_stairs","nether_brick_stairs","quartz_stairs","purpur_stairs",
                        "oak_slab","spruce_slab","birch_slab","jungle_slab","acacia_slab","dark_oak_slab",
                        "smooth_stone_slab","sandstone_slab","petrified_oak_slab","cobblestone_slab","brick_slab",
                        "stone_brick_slab","nether_brick_slab","quartz_slab","red_sandstone_slab","purpur_slab" -> true;
                case "beacon","chorus_flower","chorus_plant","end_gateway","slime_block","spawner",
                        "white_shulker_box","orange_shulker_box","magenta_shulker_box","light_blue_shulker_box",
                        "yellow_shulker_box","lime_shulker_box","pink_shulker_box","gray_shulker_box",
                        "light_gray_shulker_box","cyan_shulker_box","purple_shulker_box","blue_shulker_box",
                        "brown_shulker_box","green_shulker_box","red_shulker_box","black_shulker_box" -> false;
                default -> light>0;
            };
        }
        if (!id.getNamespace().equals("ic2") || light==0) return light>0;
        if (state.getBlock() instanceof LiquidBlock || id.getPath().endsWith("_cable")) return false;
        return switch (id.getPath()) {
            case "reinforced_glass","foam","reinforced_foam" -> false;
            default -> true;
        };
    }

    private BlockState surface(LevelChunk chunk,int x,int z) {
        int y=chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x,z);
        pos.set(x,y,z);
        BlockState top=chunk.getBlockState(pos);
        if (top.isAir() || blocksSky(chunk,top)) return top;
        int bottom=chunk.getMinY();
        // Bound per-frame work even with a tall transparent tower in every column.
        while (y>bottom && extraSteps>0) {
            extraSteps--;
            pos.setY(--y);
            BlockState under=chunk.getBlockState(pos);
            if (blocksSky(chunk,under)) return aboveOrFloor(chunk,y);
            if (under.isAir() && chunk.getSection(chunk.getSectionIndex(y)).hasOnlyAir())
                y=Math.max(bottom,y & ~15);
        }
        // Only pathological screens exhaust the shared budget. Prefer the sky boundary
        // when available, otherwise retain the modern top block.
        if (y==bottom) {
            pos.setY(bottom);
            return chunk.getBlockState(pos);
        }
        int sky=chunk.getSkyLightSources().getLowestSourceY(x&15,z&15);
        if (sky>bottom && sky<=y) return aboveOrFloor(chunk,sky-1);
        pos.setY(chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x,z));
        return top;
    }

    private BlockState aboveOrFloor(LevelChunk chunk,int y) {
        pos.setY(y+1);
        BlockState above=chunk.getBlockState(pos);
        if (!above.isAir()) return above;
        pos.setY(y);
        return chunk.getBlockState(pos);
    }

    // A height or surface block can change between two renders of the same tick.
    // Emit horizontal runs directly so the frame needs no per-pixel or per-run objects here.
    private void terrain(GuiGraphicsExtractor g,ClientLevel level,int centerX,int centerZ,int left,int top) {
        extraSteps=MAX_VERTICAL_STEPS;
        for (int dz=-RANGE; dz<=RANGE; dz++) for (int dx=-RANGE; dx<=RANGE; dx++) {
            int chunkX=centerX+dx,chunkZ=centerZ+dz;
            var chunk=level.getChunk(chunkX,chunkZ,ChunkStatus.FULL,false);
            if (!(chunk instanceof LevelChunk full)) continue;
            int x0=left+(dx+RANGE)*CELL, y0=top+(dz+RANGE)*CELL;
            for (int z=0; z<CELL; z++) {
                int first=0, previous=0;
                for (int x=0; x<=CELL; x++) {
                    int color=0;
                    if (x<CELL) {
                        int worldX=(chunkX<<4)+x,worldZ=(chunkZ<<4)+z;
                        var state=surface(full,worldX,worldZ);
                        color=state.getMapColor(level,pos).col|0xff000000;
                    }
                    if (color==previous) continue;
                    if (x>first && previous!=0xff000000)
                        g.fill(x0+first,y0+z,x0+x,y0+z+1,previous);
                    first=x;
                    previous=color;
                }
            }
        }
    }

    void draw(GuiGraphicsExtractor g,ClientLevel level,int left,int top) {
        if (level==null) return;
        int centerX=menu.value(CHUNK_X),centerZ=menu.value(CHUNK_Z);
        int x=left+LEFT,y=top+TOP;
        g.fill(x,y,x+CELL*SIZE,y+CELL*SIZE,0xff000000);
        terrain(g,level,centerX,centerZ,x,y);
        for (int i=0; i<SIZE*SIZE; i++) {
            int x0=x+i%SIZE*CELL,y0=y+i/SIZE*CELL;
            g.fill(x0,y0,x0+CELL,y0+CELL,selected(i) ? 0x3000ff00 : 0x30ff0000);
        }
        // Leave the terrain unobscured. The counter reports the center and total running cost.
        int mouseX=g.mouseX()-left,mouseY=g.mouseY()-top;
        if (mouseX>=8 && mouseX<LEFT && mouseY>=TOP && mouseY<TOP+18) {
            String cost=java.math.BigDecimal.valueOf(menu.value(PRICE),3).stripTrailingZeros().toPlainString();
            g.setTooltipForNextFrame(Component.translatable("gui.ic2.device.chunk",
                    centerX,centerZ,cost),g.mouseX(),g.mouseY());
        }
    }
}
