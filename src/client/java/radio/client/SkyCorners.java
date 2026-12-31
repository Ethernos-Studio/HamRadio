package radio.client;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import radio.EmeLink;
import radio.HamRadio;

final class SkyCorners {
    static volatile Vec3 target;
    static volatile long latest;
    private static final int SIZE=87, STROKE=6, ARM=22, GREEN=0xff46ff61;
    static void init(){
        HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR,HamRadio.id("sky_corners"),(gui,tick)->{
            Vec3 d=target;var mc=Minecraft.getInstance();
            if(d!=null&&d.y>0&&System.nanoTime()-latest<=2_000_000_000L&&mc.player!=null&&mc.level!=null&&mc.gui.screen()==null&&mc.player.getOffhandItem().is(HamRadio.ITEMS.get("personal_panel"))&&HamRadio.isHandheld(mc.player.getMainHandItem())){
                drawCorners(gui,mc,d,true);
            }
            if(ClientPrefs.showMoonMarker&&mc.player!=null&&mc.level!=null&&mc.gui.screen()==null&&mc.level.dimension().equals(Level.OVERWORLD)&&mc.level.dimensionType().hasSkyLight()){
                var moon=EmeLink.moonState(mc.level,mc.player.blockPosition());
                if(moon!=null&&moon.el()>0.5)drawCorners(gui,mc,moon.dir(),false);
            }
        });
    }
    private static void drawCorners(net.minecraft.client.gui.GuiGraphicsExtractor gui,Minecraft mc,Vec3 d,boolean satellite){
        var cam=mc.gameRenderer.mainCamera();if(!cam.isInitialized()||cam.forwardVector().dot(d.toVector3f())<=0)return;
        Vec3 pos=cam.position();Vec3 projected=mc.gameRenderer.projectPointToScreen(pos.add(d.scale(64)));
        if(!Double.isFinite(projected.x)||!Double.isFinite(projected.y)||Math.abs(projected.x)>1||Math.abs(projected.y)>1)return;
        double distance=Math.min(192,mc.options.getEffectiveRenderDistance()*16);
        if(mc.level.clip(new ClipContext(pos,pos.add(d.scale(distance)),ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,mc.player)).getType()!=HitResult.Type.MISS)return;
        if(satellite){
            var window=mc.getWindow();int w=window.getWidth(),h=window.getHeight();if(w<SIZE||h<SIZE)return;
            int x=(int)Math.round((.5+.5*projected.x)*w-SIZE*.5),y=(int)Math.round((.5-.5*projected.y)*h-SIZE*.5);
            if(x<0||y<0||x+SIZE>w||y+SIZE>h)return;
            var matrix=gui.pose();matrix.pushMatrix();matrix.scale(gui.guiWidth()/(float)w,gui.guiHeight()/(float)h);
            for(int i=0;i<2;i++)for(int j=0;j<2;j++){
                int left=x+i*(SIZE-ARM),top=y+j*(SIZE-ARM),row=top+j*(ARM-STROKE),col=left+i*(ARM-STROKE);
                gui.fill(left,row,left+ARM,row+STROKE,GREEN);
                gui.fill(col,top+(j==0?STROKE:0),col+STROKE,top+ARM-(j==0?0:STROKE),GREEN);
            }
            matrix.popMatrix();
        }else{
            int size=44,arm=12,stroke=2;
            int gw=gui.guiWidth(),gh=gui.guiHeight();
            int cx=(int)Math.round((.5+.5*projected.x)*gw),cy=(int)Math.round((.5-.5*projected.y)*gh);
            int x=cx-size/2,y=cy-size/2;
            if(x<0||y<0||x+size>gw||y+size>gh)return;
            int color=0xffe8c56a;
            for(int i=0;i<2;i++)for(int j=0;j<2;j++){
                int left=x+i*(size-arm),top=y+j*(size-arm);
                gui.fill(left,top+j*(arm-stroke),left+arm,top+j*(arm-stroke)+stroke,color);
                gui.fill(left+i*(arm-stroke),top,left+i*(arm-stroke)+stroke,top+arm,color);
            }
            gui.text(mc.font,fontText(mc.font,"月面 EME"),cx-22,cy+size/2+4,color,true);
        }
    }
    private static String fontText(net.minecraft.client.gui.Font font,String s){return font.plainSubstrByWidth(s,80);}
}
