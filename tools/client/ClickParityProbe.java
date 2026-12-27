package ic2probe;
import net.minecraft.client.Minecraft;
import ic2.port.MachineMenu;
import ic2.port.devices.DeviceMenu;
import ic2.port.devices.DeviceLayout;
import static ic2probe.UXProbe.*;
final class ClickParityProbe {
    private static final String[] ids={"mfe","cesu","mfsu","batbox","chargepad_mfe","chargepad_mfsu","chargepad_batbox","chargepad_cesu","metal_former","canner","canner","energy_o_mat"};
    private static final int[] changes={-100000,-10000,-1000,-100,100000,10000,1000,100};
    private int index,step,delay,right,start,offer;
    private int price=500000;

    private void verify(String id,int left) {
        int before=0,afterRight=1,afterLeft=id.startsWith("chargepad_") ? 0 : 2;
        if(index==9) {
            before=afterLeft=2700;
            afterRight=3300;
        } else if(index==10) {
            afterRight=3;
            afterLeft=0;
        } else if(index==11) {
            before=price;
            afterRight=before+changes[offer];
            afterLeft=price=afterRight+changes[offer];
        }
        if(start!=before || right!=afterRight || left!=afterLeft)
            throw new IllegalStateException(id+" expected "+before+" -> "+afterRight+" -> "+afterLeft+
                    ", got "+start+" -> "+right+" -> "+left);
    }

    private int read(Minecraft mc) throws Exception {
        var raw=mc.player.containerMenu;
        if(raw instanceof DeviceMenu menu)return menu.value(DeviceLayout.Field.OFFER);
        if(raw instanceof MachineMenu menu)return menu.value(index==9?MachineMenu.INPUT_VOLUME:5);
        var field=net.minecraft.world.inventory.AbstractContainerMenu.class.getDeclaredField("dataSlots");
        field.setAccessible(true);
        var entries=(java.util.List<?>)field.get(raw);
        return ((net.minecraft.world.inventory.DataSlot)entries.get(2)).get();
    }
    boolean tick(Minecraft mc) throws Exception {
        if(delay-->0)return false;
        if(index==ids.length)return true;
        String id=ids[index];
        int x=index==8?75:index==9?88:index==10?85:index==11?118+(offer/4)*32:162;
        int y=index==8?63:index==9?70:index==10?86:index==11?21+(offer%4)*10:14;
        switch(step++){
            case 0 -> {
                commands(mc,"gamemode survival @a","clear @a","time set day","weather clear",
                   "fill 4 77 5 13 77 14 minecraft:stone","fill 4 78 5 13 84 14 minecraft:air",
                   "tp @a 8.5 78 11.5 180 20","gamerule minecraft:do_mob_spawning false");
                delay=30;
            }
            case 1 -> {
                String spec=id;
                if(id.equals("energy_o_mat"))spec+="{ic2Owner:\""+mc.player.getUUID()+"\",ic2Offer:500000}";
                if(id.equals("canner"))spec+="{ic2Mode:0,ic2InputFluid:\"minecraft:water\",ic2InputAmount:2700,ic2OutputFluid:\"ic2:coolant\",ic2OutputAmount:3300}";
                commands(mc,"setblock 8 78 8 air","setblock 8 78 8 ic2:"+spec);
                delay=9;
            }
            case 2 -> { open(mc,8);delay=10; }
            case 3 -> {
                start=read(mc);
                InteractionProbe.click(mc,x,y,1);
                delay=8;
            }
            case 4 -> {
                right=read(mc);
                InteractionProbe.click(mc,x,y,0);
                delay=8;
            }
            case 5 -> {
                int left=read(mc);
                System.out.println("IC2_DELTA_CLICK "+id+" "+x+" "+y+" "+start+" "+right+" "+left);
                verify(id,left);
                if(index==11 && ++offer<8){step=3;return false;}
                mc.player.closeContainer();delay=6;index++;step=1;
            }
        }
        return false;
    }
}
