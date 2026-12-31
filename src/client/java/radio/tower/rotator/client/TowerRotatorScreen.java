package radio.tower.rotator.client;

import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import radio.tower.rotator.TowerRotatorNetwork;

final class TowerRotatorScreen extends Screen {
   private static final int DIM = -1358426600;
   private static final int PANEL = -15261909;
   private static final int HEADER = -12999750;
   private static final int FIELD = -15722460;
   private static final int TEXT = -3936518;
   private static final int MUTED = -7677771;
   private static final int ACCENT = -14386592;
   private static final String[] COMPASS = new String[]{"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
   private TowerRotatorNetwork.View state;
   private EditBox angleInput;
   private int left;
   private int top;
   private int w;
   private int h;

   TowerRotatorScreen(TowerRotatorNetwork.View state) {
      super(Component.translatable("screen.hamradio.tower_rotator.title"));
      this.state = state;
   }

   boolean matches(TowerRotatorNetwork.View view) {
      return this.state.x() == view.x() && this.state.y() == view.y() && this.state.z() == view.z();
   }

   void update(TowerRotatorNetwork.View view) {
      if (this.matches(view)) {
         this.state = view;
         if (this.angleInput != null && !this.angleInput.isFocused()) {
            this.angleInput.setValue(String.format(Locale.ROOT, "%.0f", view.targetAz()));
         }
      }
   }

   protected void init() {
      this.w = Math.min(452, this.width - 14);
      this.h = Math.min(234, this.height - 12);
      this.left = (this.width - this.w) / 2;
      this.top = (this.height - this.h) / 2;
      this.button("screen.hamradio.tower_rotator.button.satellite", this.w - 90, 2, 82, 16, () -> this.send("satellite", 0.0));
      this.button("screen.hamradio.tower_rotator.button.ccw", 8, 176, 75, 20, () -> this.send("ccw", 5.0));
      this.button("screen.hamradio.tower_rotator.button.cw", 86, 176, 75, 20, () -> this.send("cw", 5.0));
      this.button("screen.hamradio.tower_rotator.button.north", 164, 176, 58, 20, () -> this.send("north", 0.0));
      this.button("screen.hamradio.tower_rotator.button.stop", 225, 176, 50, 20, () -> this.send("stop", 0.0));
      this.button("screen.hamradio.tower_rotator.button.unmount", 278, 176, 120, 20, () -> this.send("unmount", 0.0));
      this.angleInput = new EditBox(this.font, this.left + 8, this.top + 202, 56, 20, Component.translatable("screen.hamradio.tower_rotator.input_hint"));
      this.angleInput.setMaxLength(7);
      this.angleInput.setValue(String.format(Locale.ROOT, "%.0f", this.state.targetAz()));
      this.addRenderableWidget(this.angleInput);
      this.button("screen.hamradio.tower_rotator.button.target", 67, 202, 68, 20, this::sendTarget);
      this.button("screen.hamradio.tower_rotator.button.shared", 138, 202, 136, 20, () -> this.send("shared", 0.0));
      this.button("screen.hamradio.tower_rotator.button.close", 277, 202, 121, 20, this::onClose);
   }

   private void button(String key, int x, int y, int width, int height, Runnable action) {
      this.addRenderableWidget(Button.builder(Component.translatable(key), b -> action.run()).bounds(this.left + x, this.top + y, width, height).build());
   }

   private void send(String op, double value) {
      ClientPlayNetworking.send(new TowerRotatorNetwork.Action(this.state.x(), this.state.y(), this.state.z(), op, value));
   }

   private void sendTarget() {
      try {
         double value = Double.parseDouble(this.angleInput.getValue().trim());
         this.send("target", value);
      } catch (NumberFormatException var3) {
      }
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

   private void text(GuiGraphicsExtractor g, String value, int x, int y, int color) {
      g.text(this.font, value, this.left + x, this.top + y, color, false);
   }

   private String t(String key) {
      return Component.translatable(key).getString();
   }

   public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
      this.fill(g, 0, 0, this.w, this.h, -15261909);
      this.fill(g, 0, 0, this.w, 3, -12999750);
      this.fill(g, 6, 22, this.w - 6, 43, -15722460);
      this.text(g, Component.translatable("screen.hamradio.tower_rotator.title").getString(), 9, 8, -3936518);
      String dir = this.t("screen.hamradio.tower_rotator.dir." + this.state.direction());
      String moving = this.state.moving() ? dir : this.t("screen.hamradio.tower_rotator.dir.HOLD");
      this.text(
         g,
         String.format(
            Locale.ROOT,
            "%s  %.1f°    %s  %.1f°    %s",
            this.t("screen.hamradio.tower_rotator.current_az"),
            this.state.actualAz(),
            this.t("screen.hamradio.tower_rotator.target_az"),
            this.state.targetAz(),
            moving
         ),
         10,
         27,
         -14386592
      );
      int center = this.w / 2;
      int tapeY = 53;
      this.fill(g, 10, tapeY, this.w - 10, tapeY + 25, -14539243);

      for (int i = 0; i < 8; i++) {
         double labelAz = i * 45.0;
         double off = Math.IEEEremainder(labelAz - this.state.actualAz(), 360.0);
         int px = center + (int)Math.round(off * 2.15);
         if (px > 26 && px < this.w - 26) {
            String label = COMPASS[i];
            int tx = px - this.font.width(label) / 2;
            this.text(g, label, tx, tapeY + 3, i % 2 == 0 ? -3936518 : -7677771);
            this.fill(g, px, tapeY + 17, px + 1, tapeY + 25, -7375020);
         }
      }

      double toff = Math.IEEEremainder(this.state.targetAz() - this.state.actualAz(), 360.0);
      int tpx = center + (int)Math.round(toff * 2.15);
      if (tpx > 12 && tpx < this.w - 12) {
         this.fill(g, tpx, tapeY + 20, tpx + 3, tapeY + 25, -68224);
      }

      this.fill(g, center - 1, tapeY - 3, center + 2, tapeY + 24, -14386592);
      this.text(g, "▲", center - this.font.width("▲") / 2, tapeY - 14, -14386592);
      int y = 86;
      this.line(g, y, "screen.hamradio.tower_rotator.direction", moving + "  ·  " + this.state.mode());
      this.line(g, y + 15, "screen.hamradio.tower_rotator.speed", String.format(Locale.ROOT, "%.1f °/s", this.state.speedDegPerSec()));
      String antenna = this.state.antennaId().isEmpty()
         ? this.t("screen.hamradio.tower_rotator.none")
         : Component.translatable("item.hamradio." + this.state.antennaId()).getString();
      this.line(g, y + 30, "screen.hamradio.tower_rotator.antenna", antenna);
      String profile = this.state.profile().isEmpty() ? "-" : this.t("screen.hamradio.tower_rotator.profile." + this.state.profile());
      this.line(g, y + 45, "screen.hamradio.tower_rotator.tower", profile);
      this.line(
         g,
         y + 60,
         "screen.hamradio.tower_rotator.status",
         this.t("screen.hamradio.tower_rotator.status." + this.state.status()) + " [" + this.state.structureCode() + "]"
      );
      String power = this.state.powered() ? this.t("screen.hamradio.tower_rotator.powered") : this.t("screen.hamradio.tower_rotator.unpowered");
      String link = this.state.linked() ? this.t("screen.hamradio.tower_rotator.linked") : this.t("screen.hamradio.tower_rotator.unlinked");
      String access = this.state.shared() ? this.t("screen.hamradio.tower_rotator.shared") : this.t("screen.hamradio.tower_rotator.private");
      this.text(
         g,
         this.t("screen.hamradio.tower_rotator.power")
            + ": "
            + power
            + "    "
            + this.t("screen.hamradio.tower_rotator.coax")
            + ": "
            + link
            + "    "
            + this.t("screen.hamradio.tower_rotator.sharing")
            + ": "
            + access,
         10,
         158,
         -7677771
      );
      super.extractRenderState(g, mx, my, delta);
   }

   private void line(GuiGraphicsExtractor g, int y, String key, String value) {
      this.text(g, this.t(key) + ": " + value, 12, y, -3936518);
   }
}
