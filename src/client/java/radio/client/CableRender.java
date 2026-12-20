package radio.client;

import com.google.gson.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import java.util.ArrayList;
import java.util.List;

final class CableRender {
    private record Batch(String dimension,List<int[]> segments){}
    private static volatile Batch state;
    static void clear(){state=null;}
    static void update(JsonObject o){var a=new ArrayList<int[]>();for(var e:o.getAsJsonArray("segments")){int[] p=new int[7];for(int i=0;i<7;i++)p[i]=e.getAsJsonArray().get(i).getAsInt();a.add(p);}state=new Batch(o.get("dimension").getAsString(),List.copyOf(a));}
    static final int[][] faces={{0,2,3,1},{4,5,7,6},{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3}};
    static void init(){LevelRenderEvents.COLLECT_SUBMITS.register(ctx->{
        Batch batch=state;var mc=Minecraft.getInstance();if(batch==null||batch.segments.isEmpty()||mc.level==null||!mc.level.dimension().identifier().toString().equals(batch.dimension))return;
        var cam=ctx.levelState().cameraRenderState.pos;
        for(boolean hidden:new boolean[]{false,true})ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(),hidden?RenderTypes.textBackgroundSeeThrough():RenderTypes.debugQuads(),(m,v)->{
            for(int[] s:batch.segments){
                if((s[6]>=2)!=hidden)continue;
                float x=(float)(Math.min(s[0],s[3])/16.0-cam.x-.03125),y=(float)(Math.min(s[1],s[4])/16.0-cam.y-.03125),z=(float)(Math.min(s[2],s[5])/16.0-cam.z-.03125);
                float u=(Math.abs(s[0]-s[3])+1)/16f,w=(Math.abs(s[1]-s[4])+1)/16f,k=(Math.abs(s[2]-s[5])+1)/16f;
                int color=s[6]%2==0?0xff3d3f43:0xffc57236;
                for(int[] face:faces)for(int q:face)v.addVertex(m,x+(q&1)*u,y+((q>>1)&1)*w,z+((q>>2)&1)*k).setColor(color);
            }
        });
    });}
}
