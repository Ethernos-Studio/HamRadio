package radio.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;

import radio.WaveRange;

import java.util.ArrayList;
import java.util.List;

final class WaveVision {
    private record Line(Vec3 from, Vec3 to, int color, boolean bend,long expiry) {}
    private static List<Line> lines = List.of();
    private static boolean active, previousHideGui;

    static void init() {
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            var current = lines;
            if (!active || current.isEmpty()) return;
            Vec3 camera = context.levelState().cameraRenderState.pos;
            // A bearing-preserving proxy keeps distant paths inside the vanilla clip volume.
            double shell=Math.max(20,Minecraft.getInstance().options.getEffectiveRenderDistance()*16.0-4);
            var stack = context.poseStack();
            stack.pushPose();
            context.submitNodeCollector().submitCustomGeometry(stack, RenderTypes.debugQuads(), (matrix, buffer) -> {
                int index = 0;
                double phase = (System.nanoTime() % 1_200_000_000L) / 1_200_000_000.0;
                long clock=MeteorVision.clock();
                for (var line : current) {
                    if(line.expiry<=clock)continue;
                    Vec3 delta = line.to.subtract(line.from);
                    double len = delta.length();
                    if (len < .01) continue;
                    Vec3 axis = delta.scale(1 / len);
                    var spanInRange=WaveRange.clip(line.from,line.to,camera);
                    if(spanInRange==null)continue;
                    double start=spanInRange.start(),end=spanInRange.end();
                    Vec3 facing = camera.subtract(line.from.add(axis.scale((start + end) / 2))).normalize();
                    Vec3 side = axis.cross(facing).normalize();
                    if (side.lengthSqr() < .001) side = axis.cross(new Vec3(0, 1, .01)).normalize();
                    Vec3 a = line.from.add(axis.scale(start)).subtract(camera);
                    Vec3 b = line.from.add(axis.scale(end)).subtract(camera);
                    int color = line.color;
                    double distance=Math.min(a.length(),b.length());
                    Vec3 width = side.scale(Math.max(line.bend ? .085 : .046, distance*.0009));
                    for (Vec3 v : new Vec3[]{a.add(width), a.subtract(width), b.subtract(width), b.add(width)}) {
                        var projected=onScreenShell(v,shell);
                        buffer.addVertex(matrix, (float) projected.x, (float) projected.y, (float) projected.z).setColor(color);
                    }
                    if(distance>512)continue;
                    double span = end - start;
                    double progress = (phase + (++index % 7) / 7.0) % 1;
                    Vec3 tip = a.add(axis.scale(span * progress));
                    Vec3 tail = tip.subtract(axis.scale(Math.min(span * progress, Math.max(.28, span * .055))));
                    Vec3 pulse = width.scale(2.1);
                    for (Vec3 v : new Vec3[]{tail.add(pulse), tail.subtract(pulse), tip.subtract(pulse), tip.add(pulse)}) {
                        var projected=onScreenShell(v,shell);
                        buffer.addVertex(matrix, (float) projected.x, (float) projected.y, (float) projected.z).setColor(color | 0xff000000);
                    }
                }
            });
            stack.popPose();
        });
    }

    static boolean handle(Minecraft client, String op, JsonElement json) {
        switch (op) {
            case "wave_on" -> {
                if (!active) previousHideGui = client.gui.hud.isHidden();
                active = true;
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                if (client.player != null) client.player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("radio.hamradio.wave.on"));
            }
            case "wave_off" -> stop(client);
            case "waves" -> {
                if (!active || !json.isJsonArray()) return true;
                var next = new ArrayList<Line>();
                for (var value : json.getAsJsonArray()) {
                    var record = value.getAsJsonObject();
                    Vec3 a = point(record.getAsJsonObject("start")), b = point(record.getAsJsonObject("end"));
                    String kind = record.get("kind").getAsString();
                    int color = switch (kind) {
                        case "sky" -> 0xcc50dfff;
                        case "sky_2" -> 0xdd51b4ff;
                        case "sky_3" -> 0xddbf8cff;
                        case "scatter" -> 0xbbee82dd;
                        case "meteor" -> 0xeef5dc98;
                        case "sky_e" -> 0xdd76ddba;
                        case "sky_preview" -> 0xaa649ffd;
                        case "escape" -> 0x999999da;
                        case "surface" -> 0xcca9ee72;
                        case "satellite" -> 0xcca784ff;
                        case "eme" -> 0xdd7fe3ff;
                        case "relay" -> 0xccffbe65;
                        case "obstructed" -> 0xc6ff6c6b;
                        case "beam" -> 0x8386a9ee;
                        default -> 0xc646f7c1;
                    };
                    long expiry=record.has("expiry")?record.get("expiry").getAsLong():Long.MAX_VALUE;
                    var turns=record.getAsJsonArray("turns");Vec3 last=a;
                    if(turns!=null)for(var turn:turns){
                        Vec3 pivot=point(turn.getAsJsonObject());next.add(new Line(last,pivot,color,true,expiry));last=pivot;
                    }
                    next.add(new Line(last,b,color,!last.equals(a),expiry));
                }
                lines = List.copyOf(next);
            }
            default -> { return false; }
        }
        return true;
    }

    static void stop(Minecraft client) {
        if (active && client.gui.hud.isHidden() != previousHideGui) client.gui.hud.toggle();
        active = false;
        lines = List.of();
    }

    private static Vec3 onScreenShell(Vec3 p,double shell){
        double length=p.length();
        return length>shell?p.scale(shell/length):p;
    }

    private static Vec3 point(JsonObject value) {
        return new Vec3(value.get("x").getAsDouble(), value.get("y").getAsDouble(), value.get("z").getAsDouble());
    }

    private WaveVision() {}
}
