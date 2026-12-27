package ic2probe;

import ic2.port.IndustrialTab;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import static ic2probe.FlatPanel.*;

/** Test-only. Exercise the installed item renderer. Never implement a substitute direct path here. */
final class FlatIconSurvey extends Screen {
    private static final String PNG="file/flat-png.zip",ATLAS="file/flat-atlas.zip";
    private final List<ItemStack> catalog;
    private final List<ItemStack> samples=new ArrayList<>(), vanilla=new ArrayList<>(), controls=new ArrayList<>();
    private final Path output;
    private final boolean stock=Boolean.getBoolean("ic2.flatStock");
    private int phase,frames,ticks;
    private volatile boolean written;
    private boolean captured;
    private CompletableFuture<Void> reload;
    private String error;
    private static void require(boolean ok,String message) {
        if(!ok) throw new IllegalStateException(message);
    }

    FlatIconSurvey(Minecraft mc) {
        super(Component.literal("IC2 GUI route survey"));
        output=mc.gameDirectory.toPath().resolve("screenshots");
        for(int p=0;p<PHASE.length;p++) require(!Files.exists(output.resolve(file(p))),"Existing output "+file(p));
        var repo=mc.getResourcePackRepository();
        require(repo.getAvailableIds().containsAll(List.of(PNG,ATLAS)),"Missing test packs "+repo.getAvailableIds());
        require(!repo.getSelectedIds().contains(PNG) && !repo.getSelectedIds().contains(ATLAS),"Packs already active");
        CreativeModeTabs.tryRebuildTabContents(mc.level.enabledFeatures(),true,mc.level.registryAccess());
        catalog=BuiltInRegistries.CREATIVE_MODE_TAB.getOptional(IndustrialTab.ID).orElseThrow().getDisplayItems().stream().toList();
        require(catalog.size()==628,"Catalog size "+catalog.size());
        for(int id:SLOTS) {
            var a=catalog.get(id).copy();
            samples.add(a);
            var b=a.copy();
            b.set(DataComponents.CUSTOM_MODEL_DATA,CustomModelData.EMPTY);
            vanilla.add(b);
        }
        var lapis=catalog.get(254).copy();
        require(BuiltInRegistries.ITEM.getKey(lapis.getItem()).equals(Identifier.parse("ic2:lapis_dust")),"Wrong samples");
        var stick=new ItemStack(Items.STICK);
        var borrowed=stick.copy();
        borrowed.set(DataComponents.ITEM_MODEL,Identifier.parse("ic2:lapis_dust"));
        var foreign=lapis.copy();
        foreign.set(DataComponents.ITEM_MODEL,Identifier.withDefaultNamespace("stick"));
        var shiny=lapis.copy();
        shiny.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE,true);
        var count=lapis.copyWithCount(64);
        var countStock=vanilla.get(3).copyWithCount(64);
        controls.addAll(List.of(stick,foreign,borrowed,vanilla.get(3),count,countStock,shiny,new ItemStack(Items.DIAMOND)));
    }

    @Override public boolean isPauseScreen() { return false; }

    private record Route(int items,int identities,int blits) {
        boolean direct() { return items==0 && identities==0 && blits>0; }
        boolean regular() { return items==1 && identities==1 && blits==0; }
        public String toString(){ return items+":"+identities+":"+blits; }
    }
    private Route route(ItemStack stack,boolean fractional) {
        var state=new GuiRenderState();
        var g=new GuiGraphicsExtractor(minecraft,state,0,0);
        if(fractional) g.pose().translate(.5f,0);
        g.item(stack,8,8);
        int[] counts=new int[2];
        state.forEachItem(i->counts[0]++);
        state.forEachElement(e->counts[1]++,GuiRenderState.TraverseRange.ALL);
        return new Route(counts[0],state.getItemModelIdentities().size(),counts[1]);
    }

    private void verify() {
        int scale=minecraft.getWindow().getGuiScale();
        require(scale>=1 && scale<=3,"Scale "+scale);
        var selected=minecraft.getResourcePackRepository().getSelectedIds();
        require(selected.contains(PNG)==(phase==2) && selected.contains(ATLAS)==(phase==3),"Wrong packs "+selected);
        var rm=minecraft.getResourceManager();
        var owner=rm.getResource(Identifier.parse("ic2:textures/item/lapis_dust.png")).orElseThrow().sourcePackId();
        require(owner.equals(phase==2?PNG:"ic2/classic"),"PNG owner "+owner);
        boolean atlas=rm.getResourceStack(Identifier.withDefaultNamespace("atlases/items.json")).stream()
                .anyMatch(res->res.sourcePackId().equals(ATLAS));
        require(atlas==(phase==3),"Atlas pack not applied");
        int direct=0;
        var signature=new StringBuilder();
        for(int i=0;i<catalog.size();i++) {
            var route=route(catalog.get(i),false);
            if(i!=0)signature.append(',');
            signature.append(route);
            boolean eligible=!stock && phase!=3 && !(phase==2 && i==254) && (i<540 || scale%2==0);
            if(Arrays.binarySearch(SLOTS,i)>=0) {
                require(eligible?route.direct():route.regular(),"slot="+i+" got="+route+" direct="+eligible);
            }
            if(route.direct()){
                direct++;
                require(eligible && (Arrays.binarySearch(SLOTS,i)>=0 || Arrays.binarySearch(OTHER,i)>=0),
                    "Unexpected direct slot "+i);
            }
        }
        for(int i=0;i<controls.size();i++) {
            var route=route(controls.get(i),false);
            boolean expected=i==4 && !stock && phase!=2 && phase!=3;
            require(expected?route.direct():route.regular(),"control="+i+" got="+route);
        }
        require(route(samples.get(3),true).regular(),"Fractional translation");
        System.out.println("IC2_FLAT_ROUTES "+PHASE[phase]+" "+signature);
        System.out.println("IC2_FLAT_CHECK "+PHASE[phase]+" stock="+stock+" scale="+scale+" direct="+direct+" owner="+owner);
    }

    private void draw(GuiGraphicsExtractor g,ItemStack stack,int col,int row) {
        g.item(stack,x(col),y(row));
        g.itemDecorations(font,stack,x(col),y(row));
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        if(reload!=null || minecraft.gui.overlay()!=null || error!=null) return;
        try {
            require(width>=325 && height>=162,"Small window "+width+"x"+height);
            if(frames==0)verify();
            g.fill(0,0,325,162,BG);
            for(int i=0;i<samples.size();i++){
                var stack=samples.get(i);
                draw(g,stack,i,0);
                draw(g,vanilla.get(i),i,1);
                g.item(stack,x(i),y(2));
                g.enableScissor(x(i)+3,y(3)+4,x(i)+14,y(3)+12);
                try {g.item(stack,x(i),y(3));}
                finally {g.disableScissor();}
                g.fill(x(i)+1,y(3)+6,x(i)+15,y(3)+8,MARK);
                g.pose().pushMatrix();
                try {
                    g.pose().translate(2,1);
                    g.item(stack,x(i)-2,y(4)-1);
                } finally { g.pose().popMatrix(); }
            }
            for(int i=0;i<controls.size();i++)draw(g,controls.get(i),i,5);
            // Controlled intersections with a vanilla neighbour in both draw orders.
            for(int j=0;j<2;j++)for(int k=0;k<2;k++){
                var current=k==0?samples:vanilla;
                int a=5+(2*j+k)*76,b=y(6);
                if(j==0)g.item(controls.get(7),a+7,b);
                g.item(current.get(11),a,b);
                if(j==1)g.item(controls.get(7),a+7,b);
                g.item(current.get(15),a+32,b);
                g.itemDecorations(font,current.get(15),a+32,b);
                g.fill(a+32,b+2,a+48,b+6,0x80ffffff);
            }
            if (Boolean.getBoolean("ic2.flatWater")) {
                require(width>=384 && minecraft.getWindow().getGuiScale()==2,"Water check requires scale 2");
                // Pair the IC2 GUI slot with an unmodified, tinted vanilla water control.
                g.fill(328,0,384,32,BG);
                ic2.port.client.MachineTank.drawFluid(g,332,8,16,16,"minecraft:water");
                var atlas=minecraft.getAtlasManager().getAtlasOrThrow(net.minecraft.data.AtlasIds.BLOCKS);
                var sprite=atlas.getSprite(Identifier.withDefaultNamespace("block/water_still"));
                require(sprite!=atlas.missingSprite(),"Missing vanilla water");
                int uv=1<<24;
                g.blit(net.minecraft.client.gui.GuiPipeline.TEXTURED,sprite.atlasLocation(),360,8,
                        sprite.getU0()*uv,sprite.getV0()*uv,16,16,Math.round((sprite.getU1()-sprite.getU0())*uv),
                        Math.round((sprite.getV1()-sprite.getV0())*uv),uv,uv,0xff3f76e4);
            }
            ++frames;
        }catch(Throwable failure){error=failure.toString();failure.printStackTrace();}
    }

    boolean advance(Minecraft mc) {
        require(error==null,error);
        require(++ticks<2400,"Timeout "+phase);
        if(reload!=null) {
            if(!reload.isDone() || mc.gui.overlay()!=null)return false;
            reload.join();
            reload=null;
            require(mc.gui.screen()==this,"Screen lost during reload");
            return false;
        }
        require(mc.gui.screen()==this,"Screen replaced");
        if(frames>=6 && !captured) {
            captured=true;
            Screenshot.grab(mc.gameDirectory,file(phase),mc.gameRenderer.mainRenderTarget(),1,
                text->{System.out.println("IC2_FLAT_CAPTURE "+text.getString());written=true;});
        }
        if(!written)return false;
        require(Files.isRegularFile(output.resolve(file(phase))),"Missing capture");
        if(++phase==PHASE.length)return true;
        var repo=mc.getResourcePackRepository();
        if(phase==2)require(repo.addPack(PNG),"Select PNG");
        if(phase==3)require(repo.removePack(PNG)&&repo.addPack(ATLAS),"Switch atlas");
        if(phase==4)require(repo.removePack(ATLAS),"Restore atlas");
        frames=0;captured=false;written=false;
        // The F3+T keyboard handler calls the same method. Do not write options or send input.
        reload=mc.reloadResourcePacks();
        return false;
    }
}
