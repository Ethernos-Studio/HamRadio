package radio.audio;

import java.util.*;

/** Analog scan profiles (milliseconds), including the MMSSTV 1.13A mode table. */
public final class SstvModes {
    public enum Layout { MARTIN,SCOTTIE,RGB,PD,ROBOT,GRAY,MR,AVT }
    public record Mode(String name,int vis,int width,int rows,int vertical,Layout layout,double sync,double porch,double scan,double gap) {
        public int height(){return rows*vertical;}
        public int step(){return layout==Layout.PD?2:1;}
        public boolean narrow(){return vis>=0x10000;}
        public boolean wideVis(){return vis>=0x100&&!narrow();}
        public int syncHz(){return narrow()?1900:1200;}
        public int black(){return narrow()?2044:1500;}
        public int span(){return narrow()?256:800;}
        public String identifier(){return (narrow()?"N-VIS ":wideVis()?"VIS-16 ":"VIS ")+Integer.toHexString(vis&0xffff).toUpperCase(java.util.Locale.ROOT);}

    }
    private static Mode m(String name,int v,int w,int r,int height,Layout l,double sync,double porch,double scan,double gap){return new Mode(name,v,w,r,height,l,sync,porch,scan,gap);}
    public static final List<Mode> MODES=List.of(
        m("Martin M1",44,320,256,1,Layout.MARTIN,4.862,.572,146.432,.572),m("Martin M2",40,320,256,1,Layout.MARTIN,4.862,.572,73.216,.572),
        m("Martin M3",36,320,128,2,Layout.MARTIN,4.862,.572,146.432,.572),m("Martin M4",32,320,128,2,Layout.MARTIN,4.862,.572,73.216,.572),
        m("Scottie S1",60,320,256,1,Layout.SCOTTIE,9,1.5,138.24,1.5),m("Scottie S2",56,320,256,1,Layout.SCOTTIE,9,1.5,88.064,1.5),m("Scottie DX",76,320,256,1,Layout.SCOTTIE,9,1.5,345.6,1.5),
        m("Robot 8 B/W",2,160,120,1,Layout.GRAY,6,2,58.89709,0),m("Robot 12 B/W",6,160,120,1,Layout.GRAY,6,2,92,0),m("Robot 24 B/W",10,320,240,1,Layout.GRAY,7,0,93,0),
        m("Robot 24",4,160,120,1,Layout.ROBOT,6,2,92,4),m("Robot 36",8,320,240,1,Layout.ROBOT,9,3,88,6),m("Robot 72",12,320,240,1,Layout.ROBOT,9,3,138,6),
        m("Wraase SC2-120",63,320,256,1,Layout.RGB,5.52248,.5,156.5,0),m("Wraase SC2-180",55,320,256,1,Layout.RGB,5.5437,.5,235,0),
        pd(50,93,320,256,.286),pd(90,99,320,256,.532),pd(120,95,640,496,.190),pd(160,98,512,400,.382),pd(180,96,640,496,.286),pd(240,97,640,496,.382),pd(290,94,800,616,.286),
        pas(3,113,4800),pas(5,114,3200),pas(7,115,2400),
        m("AVT 90",0x44,320,240,1,Layout.AVT,0,0,125,0),
        m("Wraase SC2-60",0x3b,320,256,1,Layout.RGB,5.5006,.5,78.128,0),
        mp("MP73",0x2523,140),mp("MP115",0x2923,223),mp("MP140",0x2a23,270),mp("MP175",0x2c23,340),
        mr("MR73",0x4523,320,256,138),mr("MR90",0x4623,320,256,171),mr("MR115",0x4923,320,256,220),mr("MR140",0x4a23,320,256,269),mr("MR175",0x4c23,320,256,337),
        mr("ML180",0x8523,640,496,176.5),mr("ML240",0x8623,640,496,236.5),mr("ML280",0x8923,640,496,277.5),mr("ML320",0x8a23,640,496,317.5),
        mp("MP73-N",0x10002,140),mp("MP110-N",0x10004,212),mp("MP140-N",0x10005,270),
        narrowRgb("MC110-N",0x10014,140),narrowRgb("MC140-N",0x10015,180),narrowRgb("MC180-N",0x10016,232));
    private static Mode mp(String name,int v,double time){return m(name,v,320,256,1,Layout.PD,9,1,time,0);}
    private static Mode mr(String name,int v,int w,int rows,double time){return m(name,v,w,rows,1,Layout.MR,9,1,time,.1);}
    private static Mode narrowRgb(String name,int v,double time){return m(name,v,320,256,1,Layout.RGB,8,.5,time,0);}
    private static Mode pd(int n,int v,int w,int h,double pixel){return m("PD"+n,v,w,h,1,Layout.PD,20,2.08,w*pixel,0);}
    private static Mode pas(int n,int v,int clk){double u=1000.0/clk;return m("Pasokon P"+n,v,640,496,1,Layout.RGB,25*u,5*u,640*u,5*u);}
    static Mode byVis(int vis){for(var mode:MODES)if(mode.vis()==vis)return mode;return null;}
    private SstvModes(){}
}
