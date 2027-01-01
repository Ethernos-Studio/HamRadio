package radio.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/** Swept-VSWR chart, the game's stand-in for a handheld antenna analyzer. */
final class AnalyzerScreen extends Screen {
    private JsonObject data;
    private int left, top, w, h;

    AnalyzerScreen(JsonObject data) {
        super(Component.translatable("screen.hamradio.analyzer"));
        update(data);
    }

    void update(JsonObject d) {
        data = d;
    }

    @Override protected void init() {
        w = Math.min(326, width - 14);
        h = Math.min(236, height - 12);
        left = (width - w) / 2;
        top = (height - h) / 2;
    }

    @Override public boolean isPauseScreen() {
        return false;
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int a, int b, float t) {
        g.fill(0, 0, width, height, 0x78000000);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int a, int b, float t) {
        g.fill(left, top, left + w, top + h, 0xff23282b);
        g.fill(left + 5, top + 5, left + w - 5, top + h - 5, 0xff0d1512);
        String title = Component.translatable("screen.hamradio.analyzer").getString() + "  " + data.get("label").getAsString();
        g.text(font, font.plainSubstrByWidth(title, w - 20), left + 9, top + 9, 0xff7fe3b0, false);
        g.text(font, String.format(Locale.ROOT, "谐振 %.4f MHz   最小驻波 %.2f   2:1 带宽 %.3f MHz",
                data.get("f0").getAsDouble(), data.get("bestSwr").getAsDouble(), data.get("bandwidth").getAsDouble()),
                left + 9, top + 24, 0xffcfe9dc, false);
        String extra = data.get("ftb").getAsDouble() > 0
                ? String.format(Locale.ROOT, "Q %.1f   前后比 %.1f dB", data.get("q").getAsDouble(), data.get("ftb").getAsDouble())
                : String.format(Locale.ROOT, "Q %.1f", data.get("q").getAsDouble());
        g.text(font, extra, left + 9, top + 36, 0xff9fb6ab, false);

        int gx = left + 30, gy = top + 56, gw = Math.max(40, w - 44), gh = Math.max(30, h - 86);
        g.fill(gx - 1, gy - 1, gx + gw + 1, gy + gh + 1, 0xff25413a);
        for (double mark : new double[]{1.5, 2, 3, 5}) {
            int y = swrY(mark, gy, gh);
            g.fill(gx, y, gx + gw, y + 1, mark == 2 ? 0xff3d7a5f : 0xff1b3329);
            g.text(font, String.format(Locale.ROOT, "%.1f", mark), left + 8, y - 3, 0xff6f8f81, false);
        }
        JsonArray points = data.getAsJsonArray("points");
        int prevX = 0, prevY = 0;
        for (int i = 0; i < points.size(); i++) {
            JsonArray p = points.get(i).getAsJsonArray();
            int x = gx + (int) Math.round(gw * i / (double) Math.max(1, points.size() - 1));
            int y = swrY(p.get(1).getAsDouble(), gy, gh);
            if (i > 0) line(g, prevX, prevY, x, y);
            prevX = x;
            prevY = y;
        }
        g.text(font, String.format(Locale.ROOT, "%.4f", data.get("f0").getAsDouble() * 0.9), gx, gy + gh + 3, 0xff6f8f81, false);
        g.text(font, String.format(Locale.ROOT, "%.4f MHz", data.get("f0").getAsDouble() * 1.1), gx + gw - 46, gy + gh + 3, 0xff6f8f81, false);
        if (h >= 150 && gy + gh + 14 <= top + h - 22) {
            g.text(font, "扫描点 " + points.size() + " 个，横轴为相对谐振点的 ±10%", left + 9, top + h - 20, 0xff8aa79a, false);
            g.text(font, "驻波 >2 表示反射过大；先靠天调匹配，再发射。", left + 9, top + h - 10, 0xff8aa79a, false);
        }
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
            g.fill(x0, y0, x0 + 2, y0 + 2, 0xff6df0a8);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 > -dy) { err -= dy; x0 += sx; }
            if (e2 < dx) { err += dx; y0 += sy; }
        }
    }
}
