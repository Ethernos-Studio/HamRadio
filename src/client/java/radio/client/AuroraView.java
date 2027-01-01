package radio.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

/** 极光事件视觉：北方天空渐变尘埃粒子（夜间、世界北侧生效由服务端 flag 控制）。 */
final class AuroraView {
    private static boolean active;

    private AuroraView() {}

    static void update(Minecraft client, com.google.gson.JsonObject root) {
        active = root.has("active") && root.get("active").getAsBoolean();
    }

    static void init() {}

    static void clear() { active = false; }

    static void tick(Minecraft client) {
        if (!active || client.level == null || client.player == null) return;
        if (client.level.isRaining()) return;
        var day = client.level.getSkyDarken();
        if (day < 6) return;
        if (client.level.getRandom().nextInt(3) != 0) return;
        // 北向拱形尘埃带：以玩家为中心，向北偏移 60–140 格、高 60–130 格处生成缓动尘埃
        var yaw = client.player.getYRot();
        double fx = -Math.sin(Math.toRadians(yaw + 180)), fz = Math.cos(Math.toRadians(yaw + 180));
        double px = client.player.getX() + fx * (60 + client.level.getRandom().nextInt(80)) - 40 + client.level.getRandom().nextInt(80);
        double pz = client.player.getZ() + fz * (60 + client.level.getRandom().nextInt(80)) - 40 + client.level.getRandom().nextInt(80);
        double py = client.player.getY() + 60 + client.level.getRandom().nextInt(70);
        client.level.addParticle(ParticleTypes.END_ROD, px, py, pz, fx * .06, .008, fz * .06);
        if (client.level.getRandom().nextInt(4) == 0)
            client.level.addParticle(ParticleTypes.GLOW, px + fx * 6, py - 6, pz + fz * 6, 0, .004, 0);
    }
}
