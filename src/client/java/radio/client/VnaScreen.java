package radio.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/** VNA（矢量网络分析仪）：比手持分析仪更大的驻波曲线 + 全点数值表。 */
final class VnaScreen extends Screen {
    private JsonObject data;
    private int left, top, w, h;

    VnaScreen(JsonObject data) {
        super(Component.translatable("screen.hamradio.vna"));
        update(data);
    }

    void update(JsonObject d) {
        data = d;
    }

    @Override protected void init() {
        w = Math.min(396, width - 12);
        h = Math.min(246, height - 10);
        left = (width - w) / 2;
        top = (height - h) / 2;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void extractBackground(GuiGraphicsExtractor g, int a, int b, float t) {
        g.fill(0, 0, width, height, 0x78000000);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int a, int b, float t) {
        g.fill(left, top, left + w, top + h, 0xff101820);
        g.fill(left + 5, top + 5, left + w - 5, top + h - 5, 0xff0a1016);
        String title = Component.translatable("screen.hamradio.vna").getString() + "  " + data.get("label").getAsString();
        g.text(font, font.plainSubstrByWidth(title, w - 20), left + 9, top + 8, 0xff56c8ff, false);
        g.text(font, String.format(Locale.ROOT, "谐振 %.4f MHz   最小驻波 %.2f @ %.4f MHz   2:1 带宽 %.3f MHz   Q %.1f",
                data.get("f0").getAsDouble(), data.get("bestSwr").getAsDouble(), data.get("bestMhz").getAsDouble(),
                data.get("bandwidth").getAsDouble(), data.get("q").getAsDouble()), left + 9, top + 21, 0xffbfe9ff, false);

        int gx = left + 36, gy = top + 42, gw = w - 52, gh = h - 108;
        g.fill(gx - 1, gy - 1, gx + gw + 1, gy + gh + 1, 0xff173243);
        for (double mark : new double[]{1.5, 2, 3, 4, 5, 6}) {
            int y = swrY(mark, gy, gh);
            g.fill(gx, y, gx + gw, y + 1, mark == 2 ? 0xff2d6f96 : 0xff122a3a);
            g.text(font, String.format(Locale.ROOT, "%.0f:1", mark), left + 6, y - 3, 0xff5f88a0, false);
        }
        JsonArray points = data.getAsJsonArray("points");
        double f0 = data.get("f0").getAsDouble(), span = f0 * 0.2;
        for (int i = 0; i <= 4; i++) {
            int x = gx + gw * i / 4;
            g.fill(x, gy, x + 1, gy + gh, 0xff122a3a);
            double mh = f0 - span / 2 + span * i / 4.0;
            g.text(font, String.format(Locale.ROOT, "%.2f", mh), Math.min(gx + gw - 30, x - 14), gy + gh + 3, 0xff5f88a0, false);
        }
        int prevX = 0, prevY = 0;
        for (int i = 0; i < points.size(); i++) {
            JsonArray p = points.get(i).getAsJsonArray();
            int x = gx + (int) Math.round(gw * i / (double) Math.max(1, points.size() - 1));
            int y = swrY(p.get(1).getAsDouble(), gy, gh);
            if (i > 0) line(g, prevX, prevY, x, y);
            prevX = x;
            prevY = y;
        }
        // 全点数值表（右侧一列，最多 8 行）
        int tx = left + w - 96;
        g.text(font, "频率 MHz  驻波", tx, gy + 2, 0xff5f88a0, false);
        int step = Math.max(1, points.size() / 8);
        for (int i = 0, row = 0; i < points.size() && row < 8; i += step, row++) {
            JsonArray p = points.get(i).getAsJsonArray();
            g.text(font, String.format(Locale.ROOT, "%8.3f  %4.2f", p.get(0).getAsDouble(), p.get(1).getAsDouble()),
                    tx, gy + 14 + row * 11, 0xffa8c6d6, false);
        }
        g.text(font, "矢量网络分析仪：横轴覆盖谐振点 ±10%，右表为抽样数值；驻波 ≤2 建议直接发射。", left + 9, top + h - 10, 0xff7fa0b5, false);
    }

    private static int swrY(double swr, int gy, int gh) {
        double v = Math.clamp(swr, 1.0, 6.0);
        return gy + gh - (int) Math.round(gh * (v - 1.0) / 5.0);
    }

    private static void line(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
        int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx - dy;
        int guard = 0;
        while (guard++ < 900) {
            g.fill(x0, y0, x0 + 2, y0 + 2, 0xff59d8ff);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 > -dy) { err -= dy; x0 += sx; }
            if (e2 < dx) { err += dx; y0 += sy; }
        }
    }
}
