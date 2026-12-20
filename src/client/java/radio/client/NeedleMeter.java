package radio.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Font;
import radio.Instrument;
import java.util.Locale;

/** A moving-coil-style dial drawn with GUI primitives; no texture or asset required. */
final class NeedleMeter {
    private static final double[] RATIOS={1,1.5,2,3,5};
    private static final double[] S={0,.20,.40,.60,.733333,.866667,1};
    private static final String[] RX={"0","3","6","9","+20","+40","+60"};
    private static final String[] TX={"1","1.5","2","3","5"};
    private double deflection,peak;
    private long last,peakAt;
    private boolean wasTx,wasPeak;
    void draw(GuiGraphicsExtractor g,Font font,int x,int y,int w,int h,boolean powered,boolean tx,
              long rxHz,double dbm,double ratio,boolean hold){
        long now=System.nanoTime();
        double target=!powered?0:tx?Instrument.swrPosition(ratio):Instrument.sPosition(dbm,rxHz);
        if(last==0||now-last>700_000_000L||tx!=wasTx||!powered){deflection=0;peak=0;peakAt=0;}
        if(wasPeak!=hold){peak=0;peakAt=0;}wasPeak=hold;
        deflection=Instrument.approach(deflection,target,last==0?.025:(now-last)*1e-9);
        if(hold&&(target>=peak||now-peakAt>900_000_000L)){peak=target;peakAt=now;}
        wasTx=tx;last=now;
        g.fill(x,y,x+w,y+h,0xff2b3033);g.fill(x+2,y+2,x+w-2,y+h-2,powered?0xffe4d4a5:0xff9e987f);
        g.fill(x+3,y+3,x+w-3,y+5,powered?0xfff5e4b7:0xffb3ab90);
        String read=!powered?"无供电":tx?(ratio>=1?"TX SWR "+Instrument.swrText(ratio):"TX SWR —"):"RX "+Instrument.sText(dbm,rxHz);
        if(powered&&!tx&&Double.isFinite(dbm)&&w>=142)read+=String.format(Locale.ROOT,"  %.0f dBm",dbm);
        if(h<45){
            g.fill(x+8,y+5,x+w-8,y+7,0xff95866c);
            int tip=x+8+(int)((w-16)*deflection);
            line(g,x+w/2,y+h-13,tip,y+5,0xff8d3024);
            g.text(font,read,x+(w-font.width(read))/2,y+h-11,0xff2c2620,false);return;
        }
        int cx=x+w/2,cy=y+h-13;double radius=h-25, stretch=Math.min(2,(w-24)/(radius*1.86));
        int rx=powered&&!tx?0xff173c37:0xff6e6757, swr=powered&&tx?0xff852c22:0xff75675a;
        for(int i=0;i<=24;i++){
            double t=i/24.;tick(g,cx,cy,stretch,radius,t,i%4==0?3:2,t>.60&&rx==0xff173c37?0xff852c22:rx);
            tick(g,cx,cy,stretch,radius-9,t,i%4==0?2:1,swr);
        }
        for(int i=0;i<S.length;i++)label(g,font,RX[i],cx,cy,stretch,radius+4,S[i],rx);
        for(int i=0;i<RATIOS.length;i++)label(g,font,TX[i],cx,cy,stretch,radius-17,Instrument.swrPosition(RATIOS[i]),swr);
        if(powered&&hold&&peak>deflection+.008)tick(g,cx,cy,stretch,radius+1,peak,7,0xffb97521);
        double a=angle(deflection);int px=cx+(int)Math.round(Math.sin(a)*(radius-1)*stretch);int py=cy-(int)Math.round(Math.cos(a)*(radius-1));
        line(g,cx,cy,px,py,powered&&tx?0xffb93124:0xff353029);
        g.fill(cx-2,cy-1,cx+3,cy+3,0xff4d453a);
        g.text(font,read,x+(w-font.width(read))/2,y+h-11,0xff2c2620,false);
    }
    private static double angle(double t){return (t-.5)*1.96;}
    private static void label(GuiGraphicsExtractor g,Font f,String s,int cx,int cy,double stretch,double r,double t,int color){
        double a=angle(t);int x=cx+(int)Math.round(r*stretch*Math.sin(a)),y=cy-(int)Math.round(r*Math.cos(a));
        g.text(f,s,x-f.width(s)/2,y-6,color,false);
    }
    private static void tick(GuiGraphicsExtractor g,int cx,int cy,double stretch,double r,double t,int size,int color){
        double a=angle(t);line(g,cx+(int)Math.round(r*stretch*Math.sin(a)),cy-(int)Math.round(r*Math.cos(a)),cx+(int)Math.round((r-size)*stretch*Math.sin(a)),cy-(int)Math.round((r-size)*Math.cos(a)),color);
    }
    private static void line(GuiGraphicsExtractor g,int x,int y,int b,int c,int color){
        int dx=Math.abs(b-x),dy=-Math.abs(c-y),sx=x<b?1:-1,sy=y<c?1:-1,err=dx+dy;
        while(true){g.fill(x,y,x+1,y+1,color);if(x==b&&y==c)return;int e=2*err;if(e>=dy){err+=dy;x+=sx;}if(e<=dx){err+=dx;y+=sy;}}
    }
}
