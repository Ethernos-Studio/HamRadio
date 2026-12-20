package radio.client;

import com.google.gson.*;
import java.util.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;
import radio.Meteors;

final class MeteorVision {
    private static final Gson GSON=new Gson();
    private record Feed(String dimension,long clock,double scale,List<Meteors.Trail> trails) {}
    private static Feed feed;
    private static long offset, received;
    static void update(Minecraft client,JsonElement root){
        if(client.level==null)return;
        var next=GSON.fromJson(root,Feed.class);
        if(!next.dimension.equals(client.level.dimension().identifier().toString()))return;
        feed=next;offset=next.clock-client.level.getDefaultClockTime();received=client.level.getGameTime();
    }
    static void clear(){feed=null;}
    private static Feed current(){
        var level=Minecraft.getInstance().level;
        var f=feed;
        return level!=null&&f!=null&&f.dimension.equals(level.dimension().identifier().toString())&&Math.abs(level.getGameTime()-received)<60?f:null;
    }
    static long clock(){var level=Minecraft.getInstance().level;return level==null?0:level.getDefaultClockTime()+offset;}
    static List<Meteors.Trail> trails(){var f=current();return f==null?List.of():f.trails;}
    static void init(){
        LevelRenderEvents.COLLECT_SUBMITS.register(ctx->{
            var mc=Minecraft.getInstance();var f=current();if(f==null||f.trails.isEmpty()||mc.level.isRaining())return;
            long now=clock();var cam=ctx.levelState().cameraRenderState.pos;
            double shell=Math.max(20,mc.options.getEffectiveRenderDistance()*16.0-6);
            ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(),RenderTypes.debugQuads(),(matrix,buffer)->{
                for(var trail:f.trails){
                    double age=trail.age(now), duration=trail.flashTicks();
                    if(age<0||age>duration+12)continue;
                    double progress=Math.clamp((age+1)/duration,0,1);
                    double tail=Math.max(0,progress-.42-(1-progress)*.14);
                    var a=project(trail.upper().lerp(trail.lower(),tail),cam,f.scale,shell);
                    var b=project(trail.upper().lerp(trail.lower(),progress),cam,f.scale,shell);
                    if(a==null||b==null)continue;
                    var side=b.subtract(a).cross(b).normalize();if(side.lengthSqr()<.001)continue;
                    double glow=Math.clamp((duration+12-age)/12,0,1)*Math.min(1,(age+1)/3);
                    for(int strip=0;strip<2;strip++){
                        double width=shell*(strip==0?.0013:.00046);
                        int tailColor=((int)(glow*(strip==0?14:42))<<24)|0xffaf63;
                        int headColor=((int)(glow*(strip==0?83:244))<<24)|0xfff3db;
                        var at=side.scale(width*.35);var bt=side.scale(width);
                        var v=a.add(at);buffer.addVertex(matrix,(float)v.x,(float)v.y,(float)v.z).setColor(tailColor);
                        v=a.subtract(at);buffer.addVertex(matrix,(float)v.x,(float)v.y,(float)v.z).setColor(tailColor);
                        v=b.subtract(bt);buffer.addVertex(matrix,(float)v.x,(float)v.y,(float)v.z).setColor(headColor);
                        v=b.add(bt);buffer.addVertex(matrix,(float)v.x,(float)v.y,(float)v.z).setColor(headColor);
                    }
                }
            });
        });
    }
    private static Vec3 project(Vec3 point,Vec3 camera,double scale,double radius){
        double horizontal=Math.hypot(point.x-camera.x*scale,point.z-camera.z*scale);
        double curve=horizontal*horizontal/(2*radio.Ionosphere.EARTH_RADIUS);
        var direction=new Vec3(point.x-camera.x*scale,point.y-curve-(camera.y-64)*scale,point.z-camera.z*scale);
        return direction.y<=0?null:direction.normalize().scale(radius);
    }
    private MeteorVision(){}
}
