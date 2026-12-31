package radio.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import radio.SpaceWeather;
import radio.Ionosphere;
import radio.Meteors;
import java.util.*;

/** Sun–Earth cross-section in screen coordinates. Each sample is held for one game tick. */
final class IonosphereView {
    private static final int POINTS=800;
    private static final int[] LAYER_COLORS={0x347adc,0x419fff,0x53b5ef,0x87c6ff};
    private static final SpaceWeather.Region[] REGIONS=SpaceWeather.Region.values();
    private final int[] xs=new int[POINTS],ys=new int[POINTS],colors=new int[POINTS];
    private SpaceWeather.Conditions conditions=SpaceWeather.at(0,0);
    private Ionosphere.Field field;
    private List<Meteors.Trail> trails=List.of();
    private long meteorClock;

    SpaceWeather.Conditions conditions(){return conditions;}

    void update(long solarClock,long gameTick,double latitude,double longitude,double scale,int w,int h) {
        field=new Ionosphere.Field(solarClock,latitude,longitude,scale);
        conditions=field.at(new Ionosphere.Geo(latitude,longitude)).weather();
        trails=MeteorVision.trails();meteorClock=MeteorVision.clock();
        int radius=earthRadius(w,h);
        // 每个角度槽均匀铺一圈，四层共用同一列，整圈都有点，昼夜密度由电离层数据决定。
        int per=POINTS/4;
        for(int k=0;k<per;k++){
            double angle=(k+(noise(k*2+1,gameTick)-.5)*.55)/per*Math.TAU;
            var col=field.at(field.slice(angle));
            for(int band=0;band<4;band++){
                int i=k*4+band;var region=REGIONS[band];var peak=col.peak(region);
                double jitter=noise(i,gameTick)-.5,altitude=peak.height()+jitter*peak.width();
                double density=col.bandElectrons(region,altitude);
                double relative=Math.log1p(density/(band==0?4e8:5e9))/4;
                double r=Ionosphere.diagramRadius(radius,altitude);
                xs[i]=(int)Math.round(w*3/4.0+Math.cos(angle+jitter*.010)*r);
                ys[i]=(int)Math.round(h/2.0+Math.sin(angle+jitter*.010)*r);
                int alpha=(int)Math.clamp(35+205*relative+jitter*45,0,245);
                boolean blink=noise(i,gameTick-13)>.82+relative*.12;
                colors[i]=(relative<.012||blink)?0:(alpha<<24)|LAYER_COLORS[band];
            }
        }
    }

    void draw(GuiGraphicsExtractor graphics,int x,int y,int w,int h) {
        if(w<48||h<28)return;
        graphics.fill(x,y,x+w,y+h,0xff050e23);
        for(int i=0;i<6;i++){
            int py=y+(i+1)*h/7;
            graphics.fill(x+2,py,x+w-2,py+1,0xff0a1934);
        }
        int cy=y+h/2,sunX=x+w/4,earthX=x+w*3/4;
        int earth=earthRadius(w,h),sun=Math.min(57,Math.min(w/4-4,h/3));
        disc(graphics,sunX,cy,sun+3,0xff282036);
        disc(graphics,sunX,cy,sun+1,0xff75412d);
        disc(graphics,sunX,cy,sun,0xffffb963);
        disc(graphics,sunX,cy,sun-2,0xffa64924);
        disc(graphics,sunX-sun/5,cy-sun/6,Math.max(1,sun*2/3),0xffb9502b);
        int divider=x+w/2;
        graphics.fill(divider,y,divider+1,y+h,0xff4a6588);
        disc(graphics,earthX,cy,earth+3,0xff112c51);
        disc(graphics,earthX,cy,earth+1,0xff316596);
        disc(graphics,earthX,cy,earth,0xff8fcefc);
        disc(graphics,earthX,cy,earth-1,0xff01050d);
        for(int i=0;i<POINTS;i++)if(colors[i]!=0&&xs[i]>=0&&xs[i]<w&&ys[i]>=0&&ys[i]<h){
            graphics.fill(x+xs[i],y+ys[i],x+xs[i]+1,y+ys[i]+1,colors[i]);
        }
        if(field!=null)for(var trail:trails){
            double strength=trail.strength(meteorClock);if(strength<=0)continue;
            var first=trail.upper();var last=trail.depositedEnd(meteorClock);
            for(int j=0;j<=10;j++){
                var p=first.lerp(last,j*.1);var geo=field.at(p.x/field.scale(),p.z/field.scale());
                double day=Math.cos(Math.toRadians(Ionosphere.wrap(geo.lon()-field.subsolarLongitude())));
                double angle=Math.toRadians(geo.lat()), rr=Ionosphere.diagramRadius(earth,p.y);
                int px=earthX+(int)Math.round(-Math.copySign(Math.cos(angle),day)*rr),py=cy+(int)Math.round(-Math.sin(angle)*rr);
                if(px>divider&&px<x+w&&py>=y&&py<y+h)graphics.fill(px,py,px+1,py+1,((int)Math.clamp(55+195*strength,0,255)<<24)|0xffc17b);
            }
        }
        var font=net.minecraft.client.Minecraft.getInstance().font;
        int labelX=divider+6;
        for(int i=0;i<REGIONS.length;i++){
            graphics.text(font,REGIONS[i].name(),labelX,y+5,0xff000000|LAYER_COLORS[i],false);
            labelX+=font.width(REGIONS[i].name())+7;
        }
    }

    private static int earthRadius(int w,int h){return Math.max(3,Math.min(48,Math.min(w/10,h/5)));}
    private static void disc(GuiGraphicsExtractor graphics,int x,int y,int radius,int color){
        for(int dy=-radius;dy<=radius;dy++){
            int span=(int)Math.sqrt(radius*radius-dy*dy);
            graphics.fill(x-span,y+dy,x+span+1,y+dy+1,color);
        }
    }
    private static double noise(int i,long time){
        long x=time*0x9e3779b97f4a7c15L+i*0x85ebca77c2b2ae63L;
        x=(x^(x>>>30))*0xbf58476d1ce4e5b9L;
        x=(x^(x>>>27))*0x94d049bb133111ebL;
        return ((x^(x>>>31))>>>11)*0x1.0p-53;
    }
}