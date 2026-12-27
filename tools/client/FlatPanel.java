package ic2probe;

final class FlatPanel {
    static final int[] SLOTS={223,224,225,254,257,258,261,267,269,270,275,321,335,360,373,540,541};
    static final int[] OTHER={235,263,278,327,330,434,437};
    static final String[] PHASE={"base","reload","png","atlas","restored"};
    static int x(int i) { return 5+19*i; }
    static int y(int i) { return 5+21*i; }
    static String file(int phase) {return "flat-"+PHASE[phase]+".png";}
    static final int BG=0xff8b8b8b, MARK=0xff81e343;
}
