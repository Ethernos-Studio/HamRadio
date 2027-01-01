package radio.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import radio.Radiosonde;

import java.util.List;

/** 探空气球飞行可见性：服务端每 5 秒下发活跃气球（确定性轨迹参数），客户端按同一公式
 *  逐帧计算位置并绘制交叉 billboard（贴图 hamradio:textures/entity/sonde.png）。 */
final class SondeView {
    private static final Gson GSON = new Gson();
    private static final Identifier TEX = Identifier.parse("hamradio:textures/entity/sonde.png");
    private static final double SIZE = 2.6;      // billboard 全宽（格）
    private static final double SWAY = 0.35;     // 上下缓摆幅度

    private record Balloon(String call, double x0, double y0, double z0, long start) {}
    private record Feed(String dim, List<Balloon> list, long received) {}

    private static Feed feed;

    private SondeView() {}

    static void update(Minecraft client, JsonObject root) {
        if (client.level == null) return;
        String dim = root.has("dim") ? root.get("dim").getAsString() : "";
        List<Balloon> list = List.of();
        if (root.has("list")) {
            var arr = root.getAsJsonArray("list");
            var parsed = new java.util.ArrayList<Balloon>();
            for (var e : arr) {
                var o = e.getAsJsonObject();
                parsed.add(new Balloon(o.get("call").getAsString(),
                        o.get("x0").getAsDouble(), o.get("y0").getAsDouble(), o.get("z0").getAsDouble(),
                        o.get("start").getAsLong()));
            }
            list = List.copyOf(parsed);
        }
        feed = list.isEmpty() && root.get("dim").getAsString().isEmpty() ? null
                : new Feed(dim, list, client.level.getGameTime());
    }

    static void clear() { feed = null; }

    private static Feed current() {
        var mc = Minecraft.getInstance();
        var f = feed;
        return mc.level != null && f != null
                && f.dim().equals(mc.level.dimension().identifier().toString())
                && mc.level.getGameTime() - f.received() < 110 ? f : null;
    }

    static void init() {
        LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            var mc = Minecraft.getInstance();
            var f = current();
            if (f == null || f.list().isEmpty()) return;
            long now = mc.level.getGameTime();
            var cam = ctx.levelState().cameraRenderState.pos;
            ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), RenderTypes.entityCutout(TEX), (matrix, v) -> {
                for (var b : f.list()) {
                    double t = now - b.start();
                    if (t < 0 || t >= Radiosonde.FLIGHT_TICKS) continue;
                    var pos = Radiosonde.sounderPosFor(
                            new Radiosonde.Sounder(null, b.call(), f.dim(), b.start(), b.x0(), b.y0(), b.z0(), false), t);
                    // 气球中心 = 轨迹方块中心 + 缓摆
                    double sway = Math.sin(t * 0.03) * SWAY;
                    double bx = pos.getX() + .5 - cam.x;
                    double by = pos.getY() + Radiosonde.altitude(t) + 1.3 + sway - cam.y;
                    double bz = pos.getZ() + .5 - cam.z;
                    // 两片正交 billboard（EW 片 + NS 片），UV 全图
                    double h = SIZE / 2;
                    // EW 片（沿 X 轴展开）
                    quad(v, matrix, bx - h, by - h, bz, bx + h, by - h, bz, bx + h, by + h, bz, bx - h, by + h, bz);
                    // NS 片（沿 Z 轴展开）
                    quad(v, matrix, bx, by - h, bz - h, bx, by - h, bz + h, bx, by + h, bz + h, bx, by + h, bz - h);
                }
            });
        });
    }

    private static void quad(com.mojang.blaze3d.vertex.VertexConsumer v, com.mojang.blaze3d.vertex.PoseStack.Pose matrix,
                             double ax, double ay, double az, double bx, double by, double bz,
                             double cx, double cy, double cz, double dx, double dy, double dz) {
        vertex(v, matrix, ax, ay, az, 0, 1);
        vertex(v, matrix, bx, by, bz, 1, 1);
        vertex(v, matrix, cx, cy, cz, 1, 0);
        vertex(v, matrix, dx, dy, dz, 0, 0);
    }

    private static void vertex(com.mojang.blaze3d.vertex.VertexConsumer v, com.mojang.blaze3d.vertex.PoseStack.Pose matrix,
                               double x, double y, double z, float u, float uv) {
        v.addVertex(matrix, (float) x, (float) y, (float) z)
                .setColor(255, 255, 255, 255)
                .setUv(u, uv)
                .setUv1(0, 10)      // NO_OVERLAY
                .setUv2(240, 240)   // 满光照
                .setNormal(matrix, 0, 1, 0);  // entity 格式要求 normal，缺失即 Missing elements in vertex 崩溃
    }
}
