package ic2probe;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import static ic2probe.FlatPanel.*;

/** Arguments are two disposable test profiles, not their parent directories. */
public final class FlatCompare {
    static int scale;
    static int changes,checked;
    static int rgb(BufferedImage image,int x,int y){return image.getRGB(x,y)&0xffffff;}
    static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static int error(int a,int b){
        int max=0;
        for(int s=0;s<24;s+=8)max=Math.max(max,Math.abs((a>>s&255)-(b>>s&255)));
        return max;
    }
    static void check(int a,int b,int tolerance,String test,int x,int y){
        if(error(a,b)>tolerance)throw new AssertionError(test+" pixel "+x+","+y+" "+Integer.toHexString(a)+" vs "+Integer.toHexString(b));
        ++checked;
    }
    static BufferedImage get(Path home,int phase)throws Exception{
        BufferedImage im=ImageIO.read(home.resolve("screenshots").resolve(file(phase)).toFile());
        require(im!=null && im.getWidth()>=scale*325 && im.getHeight()>=scale*162,"Invalid screenshot "+home);
        return im;
    }
    static List<String[]> routes(Path home,boolean stock)throws Exception{
        var log=home.getParent().resolve("client.log");
        if(!Files.exists(log))log=home.resolve("logs/latest.log");
        List<String[]> out=new ArrayList<>();
        int count=0;
        boolean pass=false;
        for(String line:Files.readAllLines(log)){
            require(!line.contains("IC2_CLIENT_FAIL flatIcons"),"Client failed "+log);
            if(line.contains("IC2_CLIENT_PASS flatIcons"))pass=true;
            if(line.contains("IC2_FLAT_CHECK ")) {
                require(line.contains("stock="+stock+" scale="+scale+" "),"Wrong run "+line);
                count++;
            }
            int pos=line.indexOf("IC2_FLAT_ROUTES ");
            if(pos<0)continue;
            String[] parts=line.substring(pos).trim().split(" ");
            require(parts.length==3 && parts[1].equals(PHASE[out.size()]),"Order "+log);
            String[] list=parts[2].split(",");
            require(list.length==628,"Truncated signatures "+log);
            out.add(list);
        }
        require(pass && out.size()==5 && count==5,"Incomplete run "+log);
        return out;
    }
    static int cell(BufferedImage im,int i,int j,int dx,int dy){
        return rgb(im,x(i)*scale+dx,y(j)*scale+dy);
    }
    static int compare(BufferedImage a, BufferedImage b, BufferedImage[] refs, int phase) {
        int different=0;
        final int side=16*scale;
        for(int i=0;i<SLOTS.length;i++){
            int id=SLOTS[i];
            boolean direct=phase!=3 && !(phase==2 && id==254) && (id<540||scale==2);
            for(int y=0;y<side;y++)for(int x=0;x<side;x++){
                int stock=cell(a,i,0,x,y),actual=cell(b,i,0,x,y);
                int ox=32+id%20*44+x*2/scale,oy=32+id%240/20*44+y*2/scale;
                int expected=direct?rgb(refs[id/240],ox,oy):stock;
                check(actual,expected,0,"original slot="+id,x,y);
                check(cell(a,i,1,x,y),stock,0,"stock custom model slot="+id,x,y);
                check(cell(b,i,1,x,y),stock,0,"custom model slot="+id,x,y);
                if(stock!=actual)different++;
                for(BufferedImage im:new BufferedImage[]{a,b}) {
                    int bare=cell(im,i,2,x,y);
                    int clipped=x>=3*scale&&x<14*scale&&y>=4*scale&&y<12*scale?bare:BG&0xffffff;
                    if(x>=scale&&x<15*scale&&y>=6*scale&&y<8*scale)clipped=MARK&0xffffff;
                    check(cell(im,i,3,x,y),clipped,0,"scissor slot="+id,x,y);
                    check(cell(im,i,4,x,y),bare,0,"translated slot="+id,x,y);
                }
                check(cell(a,i,2,x,y),cell(b,i,2,x,y),direct?1:0,"bare slot="+id,x,y);
            }
        }
        if(scale==2) {
            if(phase==0 || phase==1 || phase==4)require(different==424,"Unexpected base correction "+different);
            if(phase==3)require(different==0,"Atlas corrections "+different);
        }
        // Glint is time-dependent and checked through the submitted item model, outside RGB comparison.
        int countInk=0;
        for(int dy=0;dy<side;dy++)for(int dx=0;dx<side;dx++){
            for(int k=0;k<8;k++)if(k!=6){
                int actual=cell(b,k,5,dx,dy);
                if(k!=4)check(actual,cell(a,k,5,dx,dy),0,"foreign control="+k,dx,dy);
            }
            for(BufferedImage im:new BufferedImage[]{a,b}){
                check(cell(im,0,5,dx,dy),cell(im,1,5,dx,dy),0,"IC2 borrowing stick",dx,dy);
                check(cell(im,2,5,dx,dy),cell(im,3,5,dx,dy),0,"stick borrowing IC2",dx,dy);
            }
            int ink=cell(a,5,5,dx,dy);
            int raw=cell(a,3,5,dx,dy);
            if(ink!=raw)countInk++;
            check(cell(b,4,5,dx,dy),ink!=raw?ink:cell(b,3,0,dx,dy),0,"count 64",dx,dy);
        }
        require(countInk>0,"No stack count");
        for(int j=0;j<2;j++)for(int y=0;y<side;y++)for(int x=0;x<48*scale;x++){
            int px=(5+2*j*76)*scale+x,py=y(6)*scale+y;
            int duplicate=px+76*scale;
            int ref=rgb(a,px,py);
            check(rgb(a,duplicate,py),ref,0,"stock overlap",x,y);
            check(rgb(b,duplicate,py),ref,0,"fallback overlap",x,y);
            check(rgb(b,px,py),ref,phase==3?0:1,"adjacent icon / highlight",x,y);
        }
        return different;
    }
    private static boolean nativeMeter(int px,int py) {
        int col=px/scale, row=py/scale;
        for (int j=0;j<5;j++) for (int i=15;i<=16;i++)
            if (col>=x(i) && col<x(i)+16 && row>=y(j) && row<y(j)+16) return true;
        for (int i=0;i<4;i++) {
            int left=5+i*76+32;
            if (col>=left && col<left+16 && row>=y(6) && row<y(6)+16) return true;
        }
        return false;
    }

    public static void main(String[] args)throws Exception{
        ImageIO.setUseCache(false);
        Path stock=Path.of(args[0]),candidate=Path.of(args[1]),reference=Path.of(args[3]);
        scale=Integer.parseInt(args[2]);
        require(scale>=1 && scale<=3,"Scale");
        var expected=routes(stock,true);
        var actual=routes(candidate,false);
        var refs=new BufferedImage[3];
        for(int j=0;j<3;j++)refs[j]=ImageIO.read(reference.resolve("icons-"+j+".png").toFile());
        BufferedImage base=get(candidate,0);
        BufferedImage control=get(stock,0);
        for(int p=0;p<PHASE.length;p++){
            int mods=0;
            for(int i=0;i<628;i++) {
                String vanilla=expected.get(p)[i],now=actual.get(p)[i];
                if(now.equals(vanilla))continue;
                require((Arrays.binarySearch(SLOTS,i)>=0 || Arrays.binarySearch(OTHER,i)>=0)
                        && vanilla.equals("1:1:0") && now.matches("0:0:[1-9][0-9]*")
                        && p!=3 && !(p==2&&i==254) && (i<540||scale==2),
                        "foreign or special route changed "+PHASE[p]+" slot="+i+" "+vanilla+" => "+now);
                ++mods;
            }
            var b=get(candidate,p);
            var stockFrame=get(stock,p);
            int changed=compare(stockFrame,b,refs,p);
            if(p==2)require(cell(b,3,0,0,0)!=cell(base,3,0,0,0),"PNG had no effect");
            if(p==1||p==4) {
                require(Arrays.equals(actual.get(0),actual.get(p)),"Model reset "+p);
                for(int y=0;y<162*scale;y++)for(int x=0;x<325*scale;x++) {
                    if(y>=y(5)*scale&&y<(y(5)+16)*scale&&x>=x(6)*scale&&x<(x(6)+16)*scale) continue;
                    // At odd scales the 32px wind meter keeps the native path. Its atlas samples
                    // can move on reload. Require an identical change on the unmodified client.
                    int now=rgb(b,x,y), original=rgb(base,x,y);
                    if (scale%2!=0 && now!=original && nativeMeter(x,y)) {
                        check(original,rgb(control,x,y),0,"native meter before reload",x,y);
                        check(now,rgb(stockFrame,x,y),0,"native meter after reload",x,y);
                    } else check(now,original,0,"after reload",x,y);
                }
            }
            System.out.printf("PASS %s scale=%d routes=628 changedRoutes=%d corrected=%d%n",PHASE[p],scale,mods,changed);
        }
        System.out.println("PASS checked="+checked);
    }
}
