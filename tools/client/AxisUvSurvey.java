package ic2probe;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Quadrant;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.cuboid.CuboidFace;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Check the installed baked models and the registered renderer, without changing any blocks. */
final class AxisUvSurvey {
    private static final String GRADIENT="file/axis-gradient.zip", AUTHOR="file/axis-author.zip", LOCK="file/axis-lock.zip";
    private static final String[] PHASE={"base","reload","gradient","author","lock","restored"};
    private static final List<String> CABLES=List.of("copper","insulated_copper","tin","insulated_tin",
            "gold","insulated_gold","double_insulated_gold","iron","insulated_iron","double_insulated_iron",
            "triple_insulated_iron","glass","splitter","detector");
    private static final Direction[] SIDES=Direction.values();
    private final boolean stock=Boolean.getBoolean("ic2.axisStock");
    private int phase,ticks,states,quads,vertices,mismatch,author,covers,coverErrors;
    private CompletableFuture<Void> reload;
    private Object lastSprite, sprite;
    private List<String> original;
    private String firstError;

    private static void require(boolean ok,String message) {
        if (!ok) throw new IllegalStateException(message);
    }
    private static boolean close(float a,float b) { return Math.abs(a-b)<.00025f; }
    private static float u(BakedQuad q,int i) {
        var s=q.materialInfo().sprite();
        return (UVPair.unpackU(q.packedUV(i))-s.getU0())/(s.getU1()-s.getU0());
    }
    private static float v(BakedQuad q,int i) {
        var s=q.materialInfo().sprite();
        return (UVPair.unpackV(q.packedUV(i))-s.getV0())/(s.getV1()-s.getV0());
    }

    private static Identifier cableSprite(String key,BlockState state) {
        String name=key.substring(key.lastIndexOf('_')+1);
        String slot=name+"_cable";
        if (name.equals("detector") || name.equals("splitter")) {
            if (state.getValue(BlockStateProperties.LIT)) slot+="_active";
        } else {
            if (!name.equals("glass")) slot+="_"+(key.startsWith("triple_")?3:key.startsWith("double_")?2:key.startsWith("insulated_")?1:0);
            for (var prop:state.getProperties())
                if (prop.getName().equals("color")) slot+="_"+state.getValue(prop);
        }
        return Identifier.parse("ic2:block/energy/"+slot);
    }

    private static boolean boundary(BakedQuad q) {
        for (int i=0;i<4;i++) {
            var p=q.position(i);
            if (close(p.x(),0)||close(p.y(),0)||close(p.z(),0)||close(p.x(),1)||close(p.y(),1)||close(p.z(),1)) return true;
        }
        return false;
    }

    // The north arm of axis-author.zip has a custom cross section and one control per face.
    private void checkAuthor(BakedQuad q) {
        Direction d=q.direction();
        var uv=switch(d) {
            case NORTH -> new CuboidFace.UVs(1,2,3,4);
            case WEST -> new CuboidFace.UVs(5,6,7,8);
            case EAST -> new CuboidFace.UVs(10,4,16,12);
            case UP -> new CuboidFace.UVs(5,0,11,6);
            case DOWN -> new CuboidFace.UVs(13,14,9,10);
            default -> throw new IllegalStateException("Unexpected author face "+d);
        };
        var rotation=d==Direction.NORTH?Quadrant.R90:d==Direction.EAST?Quadrant.R270:Quadrant.R0;
        var a=new Vector3f(5,4,0).div(16);
        var b=new Vector3f(11,12,6).div(16);
        for (int i=0;i<4;i++) {
            var point=FaceInfo.fromFacing(d).getVertexInfo(i).select(a,b);
            require(point.distance(q.position(i))<.0001f,"Author shape "+d+" "+i);
            require(close(u(q,i),CuboidFace.getU(uv,rotation,i)) && close(v(q,i),CuboidFace.getV(uv,rotation,i)),
                    "Author UV "+d+" "+i+" got "+u(q,i)+","+v(q,i));
            author++;
        }
    }

    private void checkQuad(String name,BlockState state,BakedQuad q,Identifier expected,int mask) {
        var s=q.materialInfo().sprite();
        if (!expected.equals(s.contents().name()))
            throw new IllegalStateException("Sprite "+s.contents().name()+" instead of "+expected+" for "+state);
        if (name.equals("copper")) {
            if (sprite==null) {
                sprite=s;
                int width=(phase==2||phase==3)?32:16;
                require(s!=lastSprite && s.contents().width()==width && s.contents().height()==width,"Stale copper sprite "+phase);
            }
            if (phase==3 && boundary(q)) {
                if (mask==(1<<Direction.NORTH.ordinal())) checkAuthor(q);
                return;
            }
        }
        Direction d=q.direction();
        for (int i=0;i<4;i++) {
            var p=q.position(i);
            float eu=d.getStepX()==0?p.x():p.z();
            float ev=d.getStepY()==0?p.y():p.z();
            if (!close(u(q,i),eu)||!close(v(q,i),ev)) {
                mismatch++;
                if (firstError==null) firstError=state+" "+d+" "+i+" "+u(q,i)+","+v(q,i)+" expected "+eu+","+ev;
            }
            vertices++;
        }
    }

    private void models(Minecraft mc,String name,boolean pipe) {
        var block=BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:"+name+(pipe?"":"_cable"))).orElseThrow();
        var models=mc.getModelManager().getBlockStateModelSet();
        var parts=new ArrayList<BlockStateModelPart>();
        var all=new ArrayList<BakedQuad>();
        var random=RandomSource.create(1L);
        Identifier end=pipe?Identifier.parse("ic2:block/pipe_"+name.substring(name.lastIndexOf('_')+1)):null;
        Identifier wall=Identifier.parse("ic2:block/pipe_side");
        long seen=0;
        for (var state:block.getStateDefinition().getPossibleStates()) {
            int mask=0;
            for (var d:SIDES) if (state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(d))) mask|=1<<d.ordinal();
            seen|=1L<<mask;
            int links=Integer.bitCount(mask);
            var model=models.get(state);
            if (model==models.missingModel()) throw new IllegalStateException("Missing model "+state);
            parts.clear();
            all.clear();
            model.collectParts(random,parts);
            for (var part:parts) {
                all.addAll(part.getQuads(null));
                for (var side:SIDES) all.addAll(part.getQuads(side));
            }
            if (all.size()!=6+links*(pipe?4:5)) throw new IllegalStateException("Face count "+state+" "+all.size());
            var cable=pipe?null:cableSprite(name,state);
            for (var q:all) {
                var d=q.direction();
                boolean cap=links==0 || (mask & 1<<d.ordinal())!=0 && onEnd(q,d)
                        || links==1 && (mask & 1<<d.getOpposite().ordinal())!=0 && !boundary(q);
                checkQuad(name,state,q,pipe?(cap?end:wall):cable,mask);
            }
            states++;
            quads+=all.size();
        }
        require(seen==-1L,"Incomplete connection masks "+name);
    }
    private static boolean onEnd(BakedQuad q,Direction d) {
        var p=q.position(0);
        float value=d.getStepX()!=0?p.x():d.getStepY()!=0?p.y():p.z();
        return close(value,d.getAxisDirection()==Direction.AxisDirection.POSITIVE?1:0);
    }

    private void cover(Minecraft mc,String name,int tint) throws Exception {
        var block=BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:"+name)).orElseThrow();
        var tile=((EntityBlock)block).newBlockEntity(mc.player.blockPosition(),block.defaultBlockState());
        tile.setLevel(mc.level);
        var field=tile.getClass().getDeclaredField("coverMask");
        field.setAccessible(true);
        var renderer=mc.getBlockEntityRenderDispatcher().getRenderer(tile);
        require(renderer!=null,"Missing renderer "+name);
        var state=renderer.createRenderState();
        var pose=new PoseStack();
        final class Capture {
            int points;
            float u,v;
            Vector3f p=new Vector3f();
            Direction side;
            VertexConsumer out=(VertexConsumer)Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{
                switch (method.getName()) {
                    case "addVertex" -> {
                        p.set((float)args[1],(float)args[2],(float)args[3]);
                        ((PoseStack.Pose)args[0]).pose().transformPosition(p);
                        p.sub(side.getStepX()*.0001f,side.getStepY()*.0001f,side.getStepZ()*.0001f);
                        checkBounds(p.x,side.getStepX());
                        checkBounds(p.y,side.getStepY());
                        checkBounds(p.z,side.getStepZ());
                    }
                    case "setUv" -> {u=(float)args[0]; v=(float)args[1];}
                    case "setNormal" -> {
                        var n=new Vector3f((float)args[1],(float)args[2],(float)args[3]);
                        ((PoseStack.Pose)args[0]).pose().transformDirection(n);
                        if (!close(u,Math.abs(n.x)>.5f?p.z:p.x) || !close(v,Math.abs(n.y)>.5f?p.z:p.y)) coverErrors++;
                        points++;
                    }
                    case "setColor" -> require((int)args[0]==tint,"Wrong pipe tint");
                    case "setLight" -> require((int)args[0]==state.lightCoords,"Wrong pipe light");
                    case "setOverlay" -> {}
                    default -> throw new IllegalStateException(method.toString());
                }
                return proxy;
            });
            SubmitNodeCollector output=(SubmitNodeCollector)Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{SubmitNodeCollector.class},(proxy,method,args)->{
                require(method.getName().equals("submitCustomGeometry"),method.toString());
                var geometry=(SubmitNodeCollector.CustomGeometryRenderer)args[2];
                geometry.render(((PoseStack)args[0]).last(),out);
                return null;
            });
        }
        var capture=new Capture();
        for (int mask=0;mask<64;mask++) {
            field.setInt(tile,mask);
            renderer.extractRenderState(tile,state,0,mc.player.position(),null);
            require(renderer.shouldRender(tile,mc.player.position())==(mask!=0),"Wrong cover visibility "+mask);
            capture.points=0;
            // Each set bit submits one independent plate in direction order.
            int[] pending={mask};
            var submit=(SubmitNodeCollector)Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{SubmitNodeCollector.class},(proxy,method,args)->{
                require(pending[0]!=0,"Unexpected extra cover");
                capture.side=SIDES[Integer.numberOfTrailingZeros(pending[0])];
                pending[0]&=pending[0]-1;
                return method.invoke(capture.output,args);
            });
            renderer.submit(state,pose,submit,null);
            require(pending[0]==0 && capture.points==24*Integer.bitCount(mask),"Wrong cover vertex count "+mask);
            covers+=capture.points;
        }
    }

    private static void checkBounds(float a,int step) {
        if (!close(a,step>0?.9f:0) && !close(a,step<0?.1f:1))
            throw new IllegalStateException("Cover coordinate "+a+" on "+step);
    }

    private static ArrayList<BakedQuad> locked(Minecraft mc,BlockState state) {
        var set=mc.getModelManager().getBlockStateModelSet();
        var model=set.get(state);
        require(model!=set.missingModel(),"Missing lock model "+state);
        var parts=new ArrayList<BlockStateModelPart>();
        model.collectParts(RandomSource.create(1L),parts);
        var result=new ArrayList<BakedQuad>();
        for (var part:parts) {
            result.addAll(part.getQuads(null));
            for (var side:SIDES) result.addAll(part.getQuads(side));
        }
        require(result.size()==11,"Wrong lock geometry "+state+" "+result.size());
        return result;
    }

    private static boolean sameFace(BakedQuad a,BakedQuad b) {
        if (a.direction()!=b.direction() || a.materialInfo().sprite()!=b.materialInfo().sprite()) return false;
        for (int i=0;i<4;i++) {
            boolean found=false;
            for (int j=0;j<4;j++) if (a.position(i).distance(b.position(j))<.0001f) {
                if (!close(u(a,i),u(b,j)) || !close(v(a,i),v(b,j))) return false;
                found=true;
                break;
            }
            if (!found) return false;
        }
        return true;
    }

    // The test pack maps the 64 connection masks to XYZ quarter turns. Copper uses the
    // installed models, tin uses plain #wire geometry and the same copper texture.
    private void lock(Minecraft mc) {
        var target=BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:copper_cable")).orElseThrow();
        var control=BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:tin_cable")).orElseThrow();
        int matched=0;
        for (var state:target.getStateDefinition().getPossibleStates()) {
            var reference=control.defaultBlockState().setValue(BlockStateProperties.LIT,state.getValue(BlockStateProperties.LIT));
            int mask=0;
            for (var side:SIDES) {
                var property=PipeBlock.PROPERTY_BY_DIRECTION.get(side);
                reference=reference.setValue(property,state.getValue(property));
                if (state.getValue(property)) mask|=1<<side.ordinal();
            }
            var other=locked(mc,reference);
            for (var quad:locked(mc,state)) {
                if (!quad.materialInfo().sprite().contents().name().equals(Identifier.parse("ic2:block/energy/copper_cable_0")))
                    throw new IllegalStateException("Lock pack not applied on "+state);
                int i=0;
                while (i<other.size() && !sameFace(quad,other.get(i))) i++;
                if (i==other.size()) throw new IllegalStateException("uvlock mask="+mask+" axis="+quad.direction()+" "+state);
                other.remove(i);
                matched+=4;
            }
        }
        require(matched==5632,"Incomplete lock matrix "+matched);
        System.out.println("IC2_AXIS_UV lock states=128 quads=1408 vertices="+matched+" covers=0 mismatch=0 coverMismatch=0 author=0 stock="+stock);
    }

    private void verify(Minecraft mc) throws Exception {
        states=quads=vertices=mismatch=author=covers=coverErrors=0;
        firstError=null;
        lastSprite=sprite;
        sprite=null;
        for (var cable:CABLES) models(mc,cable,false);
        for (var metal:List.of("bronze","steel")) for (var size:List.of("tiny","small","medium","large")) {
            String name=metal+"_pipe_"+size;
            models(mc,name,true);
            cover(mc,name,metal.equals("bronze")?0xffae5111:0xff808080);
        }
        System.out.println("IC2_AXIS_UV "+PHASE[phase]+" states="+states+" quads="+quads+" vertices="+vertices
                +" covers="+covers+" mismatch="+mismatch+" coverMismatch="+coverErrors+" author="+author+" stock="+stock);
        require(states==17664 && quads==369408 && covers==36864,"Incomplete coverage");
        require(author==(phase==3?40:0),"Unexpected author vertices "+author);
        require(stock?mismatch>10000 && coverErrors>0:mismatch==0 && coverErrors==0,"UV mismatch "+firstError);
    }

    boolean advance(Minecraft mc) throws Exception {
        require(++ticks<2400,"UV reload timeout");
        var repo=mc.getResourcePackRepository();
        if (original==null) {
            original=List.copyOf(repo.getSelectedIds());
            require(repo.getAvailableIds().containsAll(List.of(GRADIENT,AUTHOR,LOCK)),"Missing axis packs");
            require(!original.contains(GRADIENT) && !original.contains(AUTHOR) && !original.contains(LOCK),"Start with inactive axis packs");
        }
        if (reload!=null) {
            if (!reload.isDone() || mc.gui.overlay()!=null) return false;
            reload.join();
            reload=null;
            return false;
        }
        require(repo.getSelectedIds().contains(GRADIENT)==(phase==2) && repo.getSelectedIds().contains(AUTHOR)==(phase==3)
                && repo.getSelectedIds().contains(LOCK)==(phase==4),
                "Wrong active packs "+repo.getSelectedIds());
        if (phase==4) lock(mc);
        else verify(mc);
        if (++phase==PHASE.length) {
            require(List.copyOf(repo.getSelectedIds()).equals(original),"Initial pack order changed");
            return true;
        }
        if (phase==2) require(repo.addPack(GRADIENT),"Cannot apply gradient");
        if (phase==3) require(repo.removePack(GRADIENT)&&repo.addPack(AUTHOR),"Cannot apply author pack");
        if (phase==4) require(repo.removePack(AUTHOR)&&repo.addPack(LOCK),"Cannot apply UV lock pack");
        if (phase==5) require(repo.removePack(LOCK),"Cannot restore packs");
        // Same reload entry point as F3+T. No settings are persisted.
        reload=mc.reloadResourcePacks();
        return false;
    }
}
