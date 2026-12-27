package ic2probe;

import ic2.port.client.DeviceScreen;
import ic2.port.devices.DeviceLayout.Field;
import ic2.port.devices.DeviceMenu;
import ic2.port.logic.MachineCanner;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import static ic2.port.devices.DeviceLayout.Field.*;

/** Synthetic data slots in the currently open client menu, measured through the actual DeviceScreen. */
final class DeviceGaugeSurvey {
    private static final List<String> errors=new ArrayList<>();
    private static int phases,hits,sprites;
    private static void set(DeviceMenu menu,Field field,int n) {
        menu.setData(field.ordinal()*2,n & 65535);
        menu.setData(field.ordinal()*2+1,n >>> 16);
        if (menu.value(field)!=n) throw new IllegalStateException("Data slot "+field+" "+menu.value(field)+" != "+n);
    }

    private record Draw(int width,float x,float y,float end,float u0,float u1,float v0,float v1) {}
    private static final class Capture extends GuiGraphicsExtractor {
        final List<List<String>> hints=new ArrayList<>();
        final List<Draw> draws=new ArrayList<>();
        Capture(Minecraft mc,int x,int y) {super(mc,new GuiRenderState(),x,y);}
        @Override public void setTooltipForNextFrame(Component value,int x,int y) {
            hints.add(List.of(value.getString()));
        }
        @Override public void setComponentTooltipForNextFrame(Font font,List<Component> lines,int x,int y) {
            hints.add(lines.stream().map(Component::getString).toList());
        }
        @Override public void blit(Identifier path,int x,int y,int width,int height,float u0,float u1,float v0,float v1) {
            if (path.toString().equals("ic2:textures/gui/common.png") && (width==54 || width==13 || width==7)) {
                var m=pose();
                draws.add(new Draw(width,m.m20()+x*m.m00(),m.m21()+y*m.m11(),m.m21()+(y+height)*m.m11(),
                        u0*256,u1*256,v0*256,v1*256));
            }
            super.blit(path,x,y,width,height,u0,u1,v0,v1);
        }
    }

    private final Minecraft mc;
    private final DeviceScreen screen;
    private final String label;
    private final int left,top;
    private DeviceGaugeSurvey(Minecraft mc,DeviceScreen screen,String id,int percent) throws Exception {
        this.mc=mc; this.screen=screen;
        label=id+" "+percent;
        left=GuiSurvey.size(screen,"leftPos");top=GuiSurvey.size(screen,"topPos");
        int height=id.equals("chunk_loader")?250:166;
        if (mc.getWindow().getGuiScale()!=2 || GuiSurvey.size(screen,"imageWidth")!=176
                || GuiSurvey.size(screen,"imageHeight")!=height) throw new IllegalStateException(label+" expected 176x"+height+" @2x");
        System.out.println("IC2_DEVICE_FRAME "+label+" left="+left+" top="+top);
    }
    private void error(String msg) {
        errors.add(label+" "+msg);
        System.out.println("IC2_DEVICE_MISMATCH "+label+" "+msg);
    }
    private Capture hover(int x,int y,String... lines) {
        Capture g=new Capture(mc,left+x,top+y);
        screen.extractBackground(g);
        var expected=lines.length==0 ? List.of() : List.of(List.of(lines));
        if (!expected.equals(g.hints)) error("hover "+x+","+y+" expected="+expected+" actual="+g.hints);
        if (!g.hints.isEmpty()) System.out.println("IC2_DEVICE_TOOLTIP "+label+" "+x+" "+y+" "+g.hints);
        hits++;
        return g;
    }
    private void bounds(int x,int y,int w,int h,String... lines) {
        hover(x,y,lines);hover(x+w,y+h,lines);
        hover(x-1,y);hover(x,y-1);hover(x+w+1,y+h);hover(x+w,y+h+1);
    }
    private static boolean near(float x,double y) {return Math.abs(x-y)<.0001;}
    private void gauge(Capture capture,int x,int y,int w,int h,int u,int v,boolean up,double fraction) {
        var list=capture.draws.stream().filter(d->d.width==w).toList();
        double filled=h*fraction, offset=up?h-filled:0;
        sprites++;
        if (list.size()!=(fraction>0 ? 1:0)) {error("draw count w="+w+" actual="+list);return;}
        if (list.isEmpty()) return;
        var d=list.getFirst();
        if (!near(d.x,left+x) || !near(d.y,top+y+offset) || !near(d.end,top+y+offset+filled)
                || !near(d.u0,u) || !near(d.u1,u+w) || !near(d.v0,v+offset) || !near(d.v1,v+offset+filled))
            error("clipping w="+w+" offset="+offset+" filled="+filled+" actual="+d);
        System.out.println("IC2_DEVICE_DRAW "+label+" "+d);
    }
    private static int capacity(String id) {
        return switch (id) {
            case "chunk_loader" -> 2500;
            case "magnetizer" -> 100;
            case "electrolyzer" -> 32000;
            default -> 0;
        };
    }

    // Only the exact values from the eleven fixtures, all within four significant figures.
    private static String si(int eu) {
        return eu<1000 ? eu+" " : java.math.BigDecimal.valueOf(eu,3).stripTrailingZeros().toPlainString()+" k";
    }
    // Keep the probe loadable on installations without JEI. Exercise its actual area search:
    // Rect2i.contains and the handler disagree about the right and bottom edges.
    private void recipe(int x,int y,int width,int height,String category) throws ReflectiveOperationException {
        var runtime=Class.forName("mezz.jei.common.Internal").getMethod("getJeiRuntime").invoke(null);
        var helper=Class.forName("mezz.jei.api.runtime.IJeiRuntime").getMethod("getScreenHelper").invoke(runtime);
        var query=Class.forName("mezz.jei.api.runtime.IScreenHelper").getMethod("getGuiClickableArea",
                net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class,double.class,double.class);
        var area=Class.forName("mezz.jei.api.gui.handlers.IGuiClickableArea");
        Object button=null;
        int inside=0;
        for (int dx=-1;dx<=width;dx++) for (int dy=-1;dy<=height;dy++) {
            var results=(java.util.stream.Stream<?>)query.invoke(helper,screen,x+dx+0.5,y+dy+0.5);
            List<?> entries=results.toList();
            int expected=dx>=0 && dx<width && dy>=0 && dy<height ? 1 : 0;
            if (entries.size()!=expected) {
                error("JEI "+(x+dx)+","+(y+dy)+" expected="+expected+" got="+entries.size());
            } else if (expected==1) {
                button=entries.getFirst();
                inside++;
            }
        }
        if (button==null) throw new IllegalStateException(label+" missing JEI area");
        var rect=(net.minecraft.client.renderer.Rect2i)area.getMethod("getArea").invoke(button);
        if (rect.getX()!=x || rect.getY()!=y || rect.getWidth()!=width || rect.getHeight()!=height)
            error("JEI geometry "+rect);
        if (!Boolean.TRUE.equals(area.getMethod("isTooltipEnabled").invoke(button))) error("Missing JEI tooltip");
        var tooltips=new ArrayList<String>();
        var builder=Class.forName("mezz.jei.api.gui.builder.ITooltipBuilder");
        Object tip=java.lang.reflect.Proxy.newProxyInstance(builder.getClassLoader(),new Class<?>[]{builder},
                (proxy,method,args)->{
                    if (method.getName().equals("add") && args[0] instanceof net.minecraft.network.chat.FormattedText text)
                        tooltips.add(text.getString(100));
                    else throw new AssertionError(method);
                    return null;
                });
        area.getMethod("getTooltip",builder).invoke(button,tip);
        if (!tooltips.equals(List.of("Recipes"))) error("JEI tooltip "+tooltips);
        var routes=new ArrayList<String>();
        var uid=Class.forName("mezz.jei.api.recipe.types.IRecipeType").getMethod("getUid");
        var recipes=Class.forName("mezz.jei.api.runtime.IRecipesGui");
        Object gui=java.lang.reflect.Proxy.newProxyInstance(recipes.getClassLoader(),new Class<?>[]{recipes},
                (proxy,method,args)->{
                    if (!method.getName().equals("showTypes")) throw new AssertionError(method);
                    for (Object type:(List<?>)args[0]) routes.add(uid.invoke(type).toString());
                    return null;
                });
        area.getMethod("onClick",Class.forName("mezz.jei.api.recipe.IFocusFactory"),recipes).invoke(button,null,gui);
        if (!routes.equals(List.of(category))) error("JEI click "+routes);
        if (errors.isEmpty()) System.out.println("IC2_DEVICE_JEI_PASS "+label+" area="+inside+" tooltip="+tooltips+" routes="+routes);
    }

    private void verify(DeviceMenu menu,String id,int pct) throws ReflectiveOperationException {
        if (pct==50 && Boolean.getBoolean("ic2.deviceJei")) {
            if (id.equals("electrolyzer")) recipe(39,36,97,24,"ic2:electrolyzer");
            if (id.equals("coke_kiln")) recipe(71,35,17,17,"minecraft:smelting");
        }
        phases++;
        var capture=hover(-5,-5);
        int capacity=capacity(id), stored=capacity*pct/100;
        if (capacity>0) {
            int x=id.equals("magnetizer")?11:12;
            int y=id.equals("magnetizer")?28:id.equals("chunk_loader")?125:44;
            gauge(capture,x,y,7,13,116,65,true,pct/100.);
            bounds(x,y,7,13,si(stored)+"/"+si(capacity)+" EU");
            if (id.equals("electrolyzer") && pct==50) {
                try {
                    set(menu,EU,10045);
                    hover(x,y,"10.04 k/32 k EU");
                } finally {set(menu,EU,stored);}
            }
        }
        if (id.equals("coke_kiln")) {
            gauge(capture,71,36,13,13,112,80,true,(float)(18*pct)/1800);
            hover(77,42);
        }
        if (id.equals("electrolyzer")) {
            gauge(capture,60,36,54,23,1,232,false,pct/100.);
            hover(86,47);
            bounds(78,16,18,18,"Water","Amount: 1000 mB","Type: Liquid");
            bounds(57,61,18,18,"Hydrogen","Amount: 26 mB","Output Tank: Down");
            bounds(99,61,18,18,"Oxygen","Amount: 13 mB","Output Tank: Up");
            hover(45,70);hover(87,70);hover(129,70);
            if (pct==50) {
                int fluid=menu.value(INPUT_FLUID);
                try {
                    set(menu,INPUT,0);set(menu,INPUT_FLUID,0);
                    bounds(78,16,18,18,"No Fluid","Amount: 0 mB","Type: Not Available");
                    hover(66,70);hover(108,70);
                    gauge(hover(86,47),60,36,54,23,1,232,false,0);
                } finally {set(menu,INPUT,1000);set(menu,INPUT_FLUID,fluid);}
            }
        }
        if (id.equals("coke_kiln_grate")) {
            if (pct==0) bounds(79,35,18,18,"No Fluid","Amount: 0 mB","Type: Not Available");
            else bounds(79,35,18,18,"Creosote","Amount: "+(pct*10)+" mB","Type: Liquid");
        }
    }

    static void frame(Minecraft mc,String id,int pct,boolean measure) {
        if (!(mc.gui.screen() instanceof DeviceScreen screen) || !(mc.player.containerMenu instanceof DeviceMenu menu)
                || !menu.layout.name().equals(id)) throw new IllegalStateException("Not a device "+id);
        var window=mc.getWindow();
        mc.mouseHandler.onMove(window.handle(),5,5,0,0);
        set(menu,CAPACITY,capacity(id));set(menu,EU,capacity(id)*pct/100);
        boolean kiln=id.equals("coke_kiln"), grate=id.equals("coke_kiln_grate");
        set(menu,DURATION,kiln?1800:200);set(menu,PROGRESS,(kiln?18:2)*pct);
        set(menu,INPUT,grate?pct*10:1000);
        set(menu,INPUT_FLUID,grate && pct==0 ? 0 : MachineCanner.fluidCode(grate?"ic2:creosote":"minecraft:water"));
        if (measure) try {new DeviceGaugeSurvey(mc,screen,id,pct).verify(menu,id,pct);}
        catch (Exception problem) {throw new IllegalStateException("Measuring "+id,problem);}
    }
    static void finish(int targets) {
        if (phases!=11*targets || !errors.isEmpty()) throw new IllegalStateException(
                "Device gauges phases="+phases+" errors="+errors.size()+" "+errors.stream().limit(4).toList());
        System.out.println("IC2_DEVICE_GAUGES_PASS phases="+phases+" hover="+hits+" sprites="+sprites);
    }
}
