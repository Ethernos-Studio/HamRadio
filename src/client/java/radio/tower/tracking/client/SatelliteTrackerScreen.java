package radio.tower.tracking.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import radio.tower.tracking.TowerTrackingNetwork;

final class SatelliteTrackerScreen extends Screen {
   private static final int DIM = -1358426600;
   private static final int PANEL = -15261909;
   private static final int HEADER = -12999750;
   private static final int FIELD = -15722460;
   private static final int TEXT = -3936518;
   private static final int MUTED = -7677771;
   private static final int ACCENT = -14386592;
   private static final int WARN = -32768;
   private static final String[] COMPASS = new String[]{"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
   private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);
   private static final DateTimeFormatter SHORT_UTC = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT).withZone(ZoneOffset.UTC);
   private JsonObject state;
   private int left;
   private int top;
   private int w;
   private int h;
   private int page;

   SatelliteTrackerScreen(JsonObject state) {
      super(Component.translatable("screen.hamradio.tracking.title"));
      this.state = state;
   }

   void update(JsonObject value) {
      this.state = value;
      this.page = Math.min(this.page, Math.max(0, (this.satellites().size() - 1) / 5));
   }

   private JsonArray satellites() {
      return this.state.has("satellites") ? this.state.getAsJsonArray("satellites") : new JsonArray();
   }

   private JsonObject detail() {
      return this.state.has("detail") && this.state.get("detail").isJsonObject() ? this.state.getAsJsonObject("detail") : null;
   }

   private String text(String key) {
      return Component.translatable(key).getString();
   }

   private static String utc(long value) {
      return value == 0L ? "-" : UTC.format(Instant.ofEpochSecond(value));
   }

   private static String shortUtc(long value) {
      return value == 0L ? "-" : SHORT_UTC.format(Instant.ofEpochSecond(value));
   }

   private static String value(JsonObject o, String k, String fallback) {
      return o != null && o.has(k) ? o.get(k).getAsString() : fallback;
   }

   private static String age(long sec) {
      long s = Math.max(0L, sec);
      if (s < 60L) {
         return s + " s";
      } else if (s < 3600L) {
         return String.format(Locale.ROOT, "%dm %02ds", s / 60L, s % 60L);
      } else {
         return s < 86400L
            ? String.format(Locale.ROOT, "%dh %02dm", s / 3600L, s % 3600L / 60L)
            : String.format(Locale.ROOT, "%dd %02dh", s / 86400L, s % 86400L / 3600L);
      }
   }

   private String fit(GuiGraphicsExtractor g, String s, int maxWidth) {
      if (this.font.width(s) <= maxWidth) {
         return s;
      } else {
         String dots = "…";

         while (!s.isEmpty() && this.font.width(s + dots) > maxWidth) {
            s = s.substring(0, s.length() - 1);
         }

         return s + dots;
      }
   }

   protected void init() {
      this.w = Math.min(452, this.width - 14);
      this.h = Math.min(258, this.height - 8);
      this.left = (this.width - this.w) / 2;
      this.top = (this.height - this.h) / 2;
      this.button("screen.hamradio.tracking.button.refresh", this.w - 178, 2, 82, 16, () -> this.send("refresh", 0));
      this.button("screen.hamradio.tracking.button.close", this.w - 90, 2, 82, 16, this::onClose);
      this.button("screen.hamradio.tracking.button.prev", 8, 136, 42, 16, () -> {
         if (this.page > 0) {
            this.page--;
         }
      });
      this.button("screen.hamradio.tracking.button.next", 54, 136, 42, 16, () -> {
         if ((this.page + 1) * 5 < this.satellites().size()) {
            this.page++;
         }
      });
   }

   private void button(String key, int x, int y, int ww, int hh, Runnable action) {
      this.addRenderableWidget(Button.builder(Component.translatable(key), b -> action.run()).bounds(this.left + x, this.top + y, ww, hh).build());
   }

   private void send(String op, int id) {
      ClientPlayNetworking.send(new TowerTrackingNetwork.Action(op, id));
   }

   public void onClose() {
      this.send("close", 0);
      super.onClose();
   }

   public boolean isPauseScreen() {
      return false;
   }

   public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
      g.fill(0, 0, this.width, this.height, -1358426600);
   }

   private void fill(GuiGraphicsExtractor g, int x, int y, int x2, int y2, int color) {
      g.fill(this.left + x, this.top + y, this.left + x2, this.top + y2, color);
   }

   private void line(GuiGraphicsExtractor g, String s, int x, int y, int color) {
      g.text(this.font, s, this.left + x, this.top + y, color, false);
   }

   private String labelText(String key, String v) {
      return this.text(key) + ": " + v;
   }

   private String reason(String r) {
      return r != null && !r.isEmpty() ? this.text("screen.hamradio.tracking.reason." + r) : "-";
   }

   public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
      if (event.button() == 0 && !twice) {
         double x = event.x() - this.left;
         double y = event.y() - this.top;
         if (x >= 8.0 && x < 166.0 && y >= 46.0 && y < 46 + Math.min(5, this.satellites().size() - this.page * 5) * 18) {
            int i = this.page * 5 + (int)((y - 46.0) / 18.0);
            if (i < this.satellites().size()) {
               this.send("select", this.satellites().get(i).getAsJsonObject().get("id").getAsInt());
               return true;
            }
         }
      }

      return super.mouseClicked(event, twice);
   }

   public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
      this.fill(g, 0, 0, this.w, this.h, -15261909);
      this.fill(g, 0, 0, this.w, 3, -12999750);
      this.line(g, this.text("screen.hamradio.tracking.title"), 9, 8, -3936518);
      this.fill(g, 6, 24, 166, 160, -15722460);
      this.line(g, this.text("screen.hamradio.tracking.satellites"), 10, 30, -14386592);
      int start = this.page * 5;

      for (int i = 0; i < 5 && start + i < this.satellites().size(); i++) {
         JsonObject s = this.satellites().get(start + i).getAsJsonObject();
         int y = 46 + i * 18;
         boolean selected = s.get("id").getAsInt() == this.state.get("selectedId").getAsInt();
         if (selected) {
            this.fill(g, 8, y - 2, 164, y + 15, -14539243);
         }

         this.line(g, this.fit(g, s.get("name").getAsString(), 150), 11, y, selected ? -14386592 : -3936518);
         this.line(g, "#" + s.get("id").getAsInt() + " " + s.get("status").getAsString(), 11, y + 8, s.get("fresh").getAsBoolean() ? -7677771 : -32768);
      }

      if (this.satellites().isEmpty()) {
         this.line(g, this.fit(g, this.text("screen.hamradio.tracking.empty"), 150), 11, 55, -7677771);
      }

      JsonObject d = this.detail();
      int rx = 176;
      int right = this.w - 10 - rx;
      this.line(g, this.fit(g, d == null ? this.text("screen.hamradio.tracking.no_selection") : value(d, "name", "-"), right), rx, 30, -14386592);
      if (d != null) {
         this.line(g, this.labelText("screen.hamradio.tracking.id", value(d, "id", "-")), rx, 42, -3936518);
         this.line(g, this.fit(g, this.labelText("screen.hamradio.tracking.source", value(d, "sourceLabel", "-")), right), rx, 54, -3936518);
         this.line(g, this.labelText("screen.hamradio.tracking.epoch", utc(d.get("epochUtc").getAsLong())), rx, 66, -3936518);
         this.line(g, this.labelText("screen.hamradio.tracking.age", age(d.get("ageSec").getAsLong())), rx, 78, -3936518);
         String status = value(d, "status", "-");
         boolean current = "CURRENT".equals(status);
         this.line(g, this.labelText("screen.hamradio.tracking.status", status), rx, 90, current ? -14386592 : -32768);
         this.line(g, this.text("screen.hamradio.tracking.sha256") + ":", rx, 102, -7677771);
         String sha = value(d, "dataSha256", "-");
         this.line(g, sha.substring(0, Math.min(32, sha.length())), rx, 113, -7677771);
         if (sha.length() > 32) {
            this.line(g, sha.substring(32), rx, 123, -7677771);
         }

         if (d.has("lookAvailable") && d.get("lookAvailable").getAsBoolean()) {
            double az = d.get("az").getAsDouble();
            double el = d.get("el").getAsDouble();
            this.compass(g, rx, 140, az);
            this.line(g, String.format(Locale.ROOT, "AZ %.1f°  EL %.1f°  RANGE %.1f km", az, el, d.get("rangeKm").getAsDouble()), rx, 166, -3936518);
            this.line(
               g, el > 0.0 ? this.text("screen.hamradio.tracking.above") : this.text("screen.hamradio.tracking.below"), rx, 178, el > 0.0 ? -14386592 : -32768
            );
         } else {
            this.compassEmpty(g, rx, 140);
            this.line(g, this.fit(g, this.text("screen.hamradio.tracking.look_unavailable") + " " + value(d, "lookError", "-"), right), rx, 166, -32768);
         }

         this.drawPass(g, status, rx, right);
      }

      JsonObject st = this.state.has("station") ? this.state.getAsJsonObject("station") : new JsonObject();
      boolean configured = st.has("configured") && st.get("configured").getAsBoolean();
      String station = this.text("screen.hamradio.tracking.station")
         + ": "
         + (
            configured
               ? value(st, "name", "-")
                  + String.format(
                     Locale.ROOT,
                     "  lat %.4f°  lon %.4f°  alt %.0f m",
                     st.get("latitude").getAsDouble(),
                     st.get("longitude").getAsDouble(),
                     st.get("altitudeM").getAsDouble()
                  )
               : this.text("screen.hamradio.tracking.unconfigured")
         );
      this.line(g, this.fit(g, station, this.w - 16), 8, this.h - 24, configured ? -7677771 : -32768);
      this.line(
         g,
         this.fit(
            g,
            this.text("screen.hamradio.tracking.utc")
               + ": "
               + utc(this.state.get("nowUtc").getAsLong())
               + "   "
               + this.text("screen.hamradio.tracking.read_only"),
            this.w - 16
         ),
         8,
         this.h - 12,
         -7677771
      );
      super.extractRenderState(g, mx, my, delta);
   }

   private void drawPass(GuiGraphicsExtractor g, String status, int x, int right) {
      JsonObject pass = this.state.has("pass") && this.state.get("pass").isJsonObject() ? this.state.getAsJsonObject("pass") : new JsonObject();
      String ps = value(pass, "state", "UNAVAILABLE");
      this.line(
         g,
         this.fit(g, this.text("screen.hamradio.tracking.next_pass") + ": " + ps, right),
         x,
         192,
         "READY".equals(ps) && "CURRENT".equals(status) ? -14386592 : -7677771
      );
      if ("EXPIRED".equals(status) || "FUTURE_EPOCH".equals(status)) {
         this.line(g, this.fit(g, this.text("screen.hamradio.tracking.warning." + ("EXPIRED".equals(status) ? "expired" : "future")), right), x, 204, -32768);
         this.line(g, this.fit(g, this.text("screen.hamradio.tracking.pass_unavailable"), right), x, 215, -7677771);
      } else if ("READY".equals(ps)) {
         this.line(
            g,
            this.fit(g, "AOS " + shortUtc(pass.get("riseUtc").getAsLong()) + "  LOS " + shortUtc(pass.get("setUtc").getAsLong()) + " UTC", right),
            x,
            204,
            -3936518
         );
         this.line(
            g,
            this.fit(
               g, String.format(Locale.ROOT, "MAX EL %.1f°  PEAK %s UTC", pass.get("maxEl").getAsDouble(), shortUtc(pass.get("peakUtc").getAsLong())), right
            ),
            x,
            215,
            -3936518
         );
      } else if ("PENDING".equals(ps)) {
         this.line(g, this.fit(g, this.text("screen.hamradio.tracking.pass_pending"), right), x, 204, -7677771);
      } else if ("NONE".equals(ps)) {
         this.line(g, this.fit(g, this.reason("NO_PASS"), right), x, 204, -7677771);
      } else {
         this.line(g, this.fit(g, this.reason(value(pass, "reason", "")), right), x, 204, -7677771);
      }
   }

   private void compassEmpty(GuiGraphicsExtractor g, int x, int y) {
      this.fill(g, x, y, this.w - 8, y + 23, -14539243);
   }

   private void compass(GuiGraphicsExtractor g, int x, int y, double az) {
      this.compassEmpty(g, x, y);
      int c = x + (this.w - x - 8) / 2;

      for (int i = 0; i < 8; i++) {
         double off = Math.IEEEremainder(i * 45.0 - az, 360.0);
         int px = c + (int)Math.round(off * 1.1);
         if (px > x + 8 && px < this.w - 16) {
            this.line(g, COMPASS[i], px - 4, y + 4, i % 2 == 0 ? -3936518 : -7677771);
         }
      }

      this.fill(g, c - 1, y - 2, c + 2, y + 23, -14386592);
   }
}
