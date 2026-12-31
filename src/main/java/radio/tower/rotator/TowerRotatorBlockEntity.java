package radio.tower.rotator;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.storage.ValueOutput.TypedOutputList;
import radio.TowerB2Bridge;
import radio.tower.TowerBaseBlock;
import radio.tower.TowerBlocks;
import radio.tower.TowerProfile;
import radio.tower.TowerReport;
import radio.tower.TowerStructure;

public class TowerRotatorBlockEntity extends BlockEntity {
   public static final double SPEED_DEG_PER_TICK = 2.0;
   public static final double SPEED_DEG_PER_SECOND = 40.0;
   public static final long POWER_PER_TICK = 2L;
   public static final double JOG_STEP = 5.0;
   private UUID serial = UUID.randomUUID();
   private UUID owner;
   private boolean shared = true;
   private boolean enabled = true;
   private String antennaId = "";
   private double actualAz = 0.0;
   private double targetAz = 0.0;
   private TowerRotatorBlockEntity.Motion motion = TowerRotatorBlockEntity.Motion.HOLD;
   private final List<TowerRotatorBlockEntity.PowerLink> powerLinks = new ArrayList<>();
   private BlockPos radioPos;
   private UUID radioSerial;
   private boolean structureOk;
   private TowerProfile towerProfile;
   private String structureCode = "UNCHECKED";
   private long structureCheckedAt = Long.MIN_VALUE;
   private String lastError = "";
   private int viewCounter;

   public TowerRotatorBlockEntity(BlockPos pos, BlockState state) {
      super(TowerRotatorBlocks.ROTATOR_TYPE, pos, state);
   }

   public UUID serial() {
      return this.serial;
   }

   public boolean access(Player player) {
      return !player.isSpectator() && (this.shared || this.owner == null || this.owner.equals(player.getUUID()));
   }

   public boolean owns(Player player) {
      return this.owner == null || this.owner.equals(player.getUUID());
   }

   public void setOwnerIfAbsent(Player player) {
      if (this.owner == null && player != null) {
         this.owner = player.getUUID();
      }
   }

   public TowerAntennaType antennaType() {
      return TowerAntennaType.byId(this.antennaId);
   }

   public double actualAz() {
      return this.actualAz;
   }

   public double targetAz() {
      return this.targetAz;
   }

   public TowerRotatorBlockEntity.Motion motion() {
      return this.motion;
   }

   public boolean isMoving() {
      return this.motion != TowerRotatorBlockEntity.Motion.HOLD && Math.abs(this.signedDelta()) > 1.0E-7;
   }

   public String antennaId() {
      return this.antennaId;
   }

   public boolean structureOk() {
      return this.structureOk;
   }

   public TowerProfile towerProfile() {
      return this.towerProfile;
   }

   public String structureCode() {
      return this.structureCode;
   }

   public String lastError() {
      return this.lastError;
   }

   public boolean shared() {
      return this.shared;
   }

   public boolean enabled() {
      return this.enabled;
   }

   public BlockPos radioPos() {
      return this.radioPos;
   }

   public UUID radioSerial() {
      return this.radioSerial;
   }

   public List<TowerRotatorBlockEntity.PowerLink> powerLinks() {
      return List.copyOf(this.powerLinks);
   }

   public void setRadioLink(BlockPos pos, UUID serial) {
      this.radioPos = pos == null ? null : pos.immutable();
      this.radioSerial = serial;
      this.setChanged();
   }

   public void clearRadioLink() {
      this.radioPos = null;
      this.radioSerial = null;
      this.setChanged();
   }

   public void addPowerLink(BlockPos pos, UUID serial, long length) {
      this.powerLinks.removeIf(x -> x.serial().equals(serial));
      this.powerLinks.add(new TowerRotatorBlockEntity.PowerLink(pos.immutable(), serial, length));
      this.setChanged();
   }

   public boolean removePowerLink(UUID serial) {
      boolean changed = this.powerLinks.removeIf(x -> x.serial().equals(serial));
      if (changed) {
         this.setChanged();
      }

      return changed;
   }

   public boolean hasPowerLink(UUID serial) {
      return this.powerLinks.stream().anyMatch(x -> x.serial().equals(serial));
   }

   public static double wrap(double degrees) {
      double v = (degrees % 360.0 + 360.0) % 360.0;
      return v == 0.0 ? 0.0 : v;
   }

   public static boolean validInputAngle(double degrees) {
      return Double.isFinite(degrees) && degrees >= 0.0 && degrees <= 360.0;
   }

   private double signedDelta() {
      double raw = wrap(this.targetAz - this.actualAz);

      return switch (this.motion) {
         case TARGET -> Math.IEEEremainder(this.targetAz - this.actualAz, 360.0);
         case CW -> raw;
         case CCW -> raw == 0.0 ? 0.0 : raw - 360.0;
         default -> 0.0;
      };
   }

   public String direction() {
      if (this.motion == TowerRotatorBlockEntity.Motion.HOLD) {
         return "HOLD";
      } else {
         double delta = this.signedDelta();
         return delta > 1.0E-7 ? "CW" : (delta < -1.0E-7 ? "CCW" : "HOLD");
      }
   }

   public static boolean towerContainsBase(Level level, BlockPos rotatorPos) {
      for (int i = 2; i <= 16; i++) {
         if (level.getBlockState(rotatorPos.below(i)).getBlock() instanceof TowerBaseBlock) {
            return true;
         }
      }

      return false;
   }

   public void refreshTower(ServerLevel level, boolean force) {
      long now = level.getGameTime();
      if (force || this.structureCheckedAt == Long.MIN_VALUE || now - this.structureCheckedAt >= 20L) {
         this.structureCheckedAt = now;
         boolean oldOk = this.structureOk;
         TowerProfile oldProfile = this.towerProfile;
         String oldCode = this.structureCode;
         this.structureOk = false;
         this.towerProfile = null;
         BlockPos platform = this.worldPosition.below();
         if (!level.getBlockState(platform).is(TowerBlocks.PLATFORM)) {
            this.structureCode = "NO_PLATFORM";
         } else {
            BlockPos basePos = null;

            for (int i = 2; i <= 16; i++) {
               if (level.getBlockState(this.worldPosition.below(i)).getBlock() instanceof TowerBaseBlock) {
                  basePos = this.worldPosition.below(i);
                  break;
               }
            }

            if (basePos == null) {
               this.structureCode = "NO_TOWER";
            } else {
               TowerReport report = TowerStructure.check(level, basePos);
               this.towerProfile = report.profile();
               if (report.complete() && platform.equals(report.platformPos())) {
                  this.structureOk = true;
                  this.structureCode = "OK";
               } else if (!report.issues().isEmpty()) {
                  this.structureCode = report.issues().getFirst().problem().name();
               } else {
                  this.structureCode = "INCOMPLETE";
               }
            }
         }

         if (oldOk != this.structureOk || oldProfile != this.towerProfile || !oldCode.equals(this.structureCode)) {
            this.setChanged();
            if (this.level instanceof ServerLevel l) {
               this.broadcastView(l, null);
            }
         }
      }
   }

   public static void serverTick(Level level, BlockPos pos, BlockState state, TowerRotatorBlockEntity be) {
      if (level instanceof ServerLevel l) {
         be.tick(l);
      }
   }

   private void tick(ServerLevel level) {
      this.refreshTower(level, false);
      double before = this.actualAz;
      if (this.motion != TowerRotatorBlockEntity.Motion.HOLD) {
         if (!this.structureOk) {
            this.failAndStop(level, this.structureCode);
            return;
         }

         if (!this.enabled) {
            this.failAndStop(level, "DISABLED");
            return;
         }

         double delta = this.signedDelta();
         if (Math.abs(delta) <= 1.0E-7) {
            this.actualAz = this.targetAz;
            this.motion = TowerRotatorBlockEntity.Motion.HOLD;
            this.lastError = "";
            this.syncAll(level);
            return;
         }

         if (!TowerB2Bridge.hasPower(level, this, 2L)) {
            this.failAndStop(level, "NO_POWER");
            return;
         }

         TowerB2Bridge.consume(level, this, 2L);
         double step = Math.min(2.0, Math.abs(delta));
         if (Math.abs(delta) - step <= 1.0E-7) {
            this.actualAz = this.targetAz;
            this.motion = TowerRotatorBlockEntity.Motion.HOLD;
         } else {
            this.actualAz = wrap(this.actualAz + Math.copySign(step, delta));
         }

         if (Double.isNaN(this.actualAz) || Double.isInfinite(this.actualAz)) {
            this.actualAz = before;
            this.motion = TowerRotatorBlockEntity.Motion.HOLD;
         }

         this.targetAz = wrap(this.targetAz);
         this.actualAz = wrap(this.actualAz);
         this.setChanged();
         if (this.actualAz != before || this.motion == TowerRotatorBlockEntity.Motion.HOLD) {
            this.syncClient();
            if (this.motion == TowerRotatorBlockEntity.Motion.HOLD) {
               this.lastError = "";
               this.broadcastView(level, null);
            } else if (++this.viewCounter >= 5) {
               this.viewCounter = 0;
               this.broadcastView(level, null);
            }
         }
      }
   }

   private void failAndStop(ServerLevel level, String code) {
      this.motion = TowerRotatorBlockEntity.Motion.HOLD;
      this.targetAz = this.actualAz;
      this.lastError = code;
      this.syncAll(level);
   }

   private String operable(ServerLevel level) {
      if (!this.structureOk) {
         return this.structureCode;
      } else if (!this.enabled) {
         return "DISABLED";
      } else {
         return !TowerB2Bridge.hasPower(level, this, 1L) ? "NO_POWER" : "";
      }
   }

   public String handleAction(ServerLevel level, String op, double value) {
      this.refreshTower(level, true);
      if (op.equals("stop")) {
         this.motion = TowerRotatorBlockEntity.Motion.HOLD;
         this.targetAz = this.actualAz;
         this.lastError = "";
         this.setChanged();
         return "";
      } else if (op.equals("target") || op.equals("north")) {
         double angle = op.equals("north") ? 0.0 : value;
         if (!validInputAngle(angle)) {
            this.lastError = "BAD_ANGLE";
            return "BAD_ANGLE";
         } else {
            String error = this.operable(level);
            if (!error.isEmpty()) {
               this.lastError = error;
               return error;
            } else {
               this.targetAz = wrap(angle);
               this.motion = this.targetAz == this.actualAz ? TowerRotatorBlockEntity.Motion.HOLD : TowerRotatorBlockEntity.Motion.TARGET;
               this.lastError = "";
               this.setChanged();
               return "";
            }
         }
      } else if (!op.equals("cw") && !op.equals("ccw")) {
         return "BAD_OP";
      } else if (Double.isFinite(value) && !(value < 1.0) && !(value > 45.0)) {
         String error = this.operable(level);
         if (!error.isEmpty()) {
            this.lastError = error;
            return error;
         } else {
            TowerRotatorBlockEntity.Motion wanted = op.equals("cw") ? TowerRotatorBlockEntity.Motion.CW : TowerRotatorBlockEntity.Motion.CCW;
            double base = this.motion == wanted ? this.targetAz : this.actualAz;
            this.targetAz = wrap(wanted == TowerRotatorBlockEntity.Motion.CW ? base + value : base - value);
            this.motion = this.targetAz == this.actualAz ? TowerRotatorBlockEntity.Motion.HOLD : wanted;
            this.lastError = "";
            this.setChanged();
            return "";
         }
      } else {
         this.lastError = "BAD_ANGLE";
         return "BAD_ANGLE";
      }
   }

   public boolean applyAutomaticTarget(double azimuth) {
      if (validInputAngle(azimuth) && this.structureOk && this.enabled) {
         this.targetAz = wrap(azimuth);
         this.motion = this.targetAz == this.actualAz ? TowerRotatorBlockEntity.Motion.HOLD : TowerRotatorBlockEntity.Motion.TARGET;
         this.setChanged();
         return true;
      } else {
         return false;
      }
   }

   public boolean isPointingAt(double azimuth, double toleranceDegrees) {
      double d = Math.abs(Math.IEEEremainder(this.actualAz - wrap(azimuth), 360.0));
      return d <= toleranceDegrees;
   }

   public String toggleShared(ServerPlayer actor) {
      if (!this.owns(actor)) {
         return "NOT_OWNER";
      } else {
         this.shared = !this.shared;
         this.lastError = "";
         this.setChanged();
         return "";
      }
   }

   public String installAntenna(ServerPlayer actor, ItemStack stack, TowerAntennaType type) {
      ServerLevel level = actor.level();
      this.refreshTower(level, true);
      if (!this.access(actor)) {
         return "NO_ACCESS";
      } else if (!this.structureOk) {
         return this.structureCode;
      } else if (!type.allowedOn(this.towerProfile)) {
         return "ANTENNA_TOO_LARGE";
      } else {
         if (!this.antennaId.isEmpty()) {
            TowerAntennaType old = this.antennaType();
            if (old != null) {
               this.returnToPlayer(actor, TowerRotatorBlocks.antennaItem(old));
            }

            this.antennaId = "";
            TowerB2Bridge.detachRadio(level, this);
         }

         this.antennaId = type.id();
         if (!actor.hasInfiniteMaterials()) {
            stack.shrink(1);
         }

         this.lastError = "";
         this.setChanged();
         return "";
      }
   }

   public String removeAntenna(ServerPlayer actor) {
      if (!this.access(actor)) {
         return "NO_ACCESS";
      } else if (this.antennaId.isEmpty()) {
         this.lastError = "NO_ANTENNA";
         return "NO_ANTENNA";
      } else {
         TowerAntennaType old = this.antennaType();
         this.antennaId = "";
         TowerB2Bridge.detachRadio(actor.level(), this);
         if (old != null) {
            this.returnToPlayer(actor, TowerRotatorBlocks.antennaItem(old));
         }

         this.lastError = "";
         this.setChanged();
         return "";
      }
   }

   private void returnToPlayer(ServerPlayer actor, Item item) {
      if (item != null) {
         ItemStack stack = new ItemStack(item);
         if (!actor.getInventory().add(stack)) {
            Block.popResource(actor.level(), this.worldPosition.above(), stack);
         }
      }
   }

   public String statusCode(ServerLevel level) {
      if (!this.structureOk) {
         return this.structureCode;
      } else if (!this.enabled) {
         return "DISABLED";
      } else if (this.isMoving()) {
         return "ROTATING";
      } else {
         TowerAntennaType type = this.antennaType();
         if (type == null) {
            return "NO_ANTENNA";
         } else if (!type.allowedOn(this.towerProfile)) {
            return "ANTENNA_TOO_LARGE";
         } else {
            return !TowerB2Bridge.hasPower(level, this, 1L) ? "NO_POWER" : "READY";
         }
      }
   }

   public TowerRotatorNetwork.View view(ServerLevel level, boolean open) {
      this.refreshTower(level, false);
      this.actualAz = wrap(this.actualAz);
      this.targetAz = wrap(this.targetAz);
      return new TowerRotatorNetwork.View(
         this.worldPosition.getX(),
         this.worldPosition.getY(),
         this.worldPosition.getZ(),
         this.actualAz,
         this.targetAz,
         40.0,
         this.isMoving(),
         this.direction(),
         this.motion.name(),
         this.antennaId,
         this.towerProfile == null ? "" : this.towerProfile.getSerializedName(),
         this.statusCode(level),
         this.structureCode,
         this.structureOk,
         TowerB2Bridge.hasPower(level, this, 1L),
         TowerB2Bridge.radioLinkValid(level, this),
         this.shared,
         this.enabled,
         open
      );
   }

   public void sendView(ServerPlayer player, boolean open) {
      if (this.level instanceof ServerLevel l) {
         TowerRotatorNetwork.send(player, this.view(l, open));
      }
   }

   public void broadcastView(ServerLevel level, ServerPlayer except) {
      for (ServerPlayer player : level.players()) {
         if (player != except
            && !player.isSpectator()
            && player.distanceToSqr(this.worldPosition.getX() + 0.5, this.worldPosition.getY() + 0.5, this.worldPosition.getZ() + 0.5) <= 4096.0) {
            TowerRotatorNetwork.send(player, this.view(level, false));
         }
      }
   }

   public void syncClient() {
      this.setChanged();
      if (this.level instanceof ServerLevel level) {
         level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 2);
      }
   }

   public void syncAll(ServerLevel level) {
      this.syncClient();
      this.broadcastView(level, null);
   }

   public ClientboundBlockEntityDataPacket getUpdatePacket() {
      return ClientboundBlockEntityDataPacket.create(this);
   }

   public CompoundTag getUpdateTag(Provider provider) {
      return this.saveWithoutMetadata(provider);
   }

   protected void loadAdditional(ValueInput input) {
      super.loadAdditional(input);
      UUID fallback = UUID.randomUUID();
      this.serial = parseUuid(input.getStringOr("serial", ""), fallback);
      String ownerText = input.getStringOr("owner", "");
      this.owner = ownerText.isEmpty() ? null : parseUuid(ownerText, null);
      this.shared = input.getBooleanOr("shared", true);
      this.enabled = input.getBooleanOr("enabled", true);
      this.antennaId = input.getStringOr("antenna_id", "");
      if (TowerAntennaType.byId(this.antennaId) == null) {
         this.antennaId = "";
      }

      this.actualAz = wrap(input.getDoubleOr("actual_az", 0.0));
      this.targetAz = wrap(input.getDoubleOr("target_az", this.actualAz));
      String modeName = input.getStringOr("motion", TowerRotatorBlockEntity.Motion.HOLD.name());

      TowerRotatorBlockEntity.Motion loadedMode;
      try {
         loadedMode = TowerRotatorBlockEntity.Motion.valueOf(modeName);
      } catch (IllegalArgumentException var11) {
         loadedMode = TowerRotatorBlockEntity.Motion.HOLD;
      }

      this.motion = loadedMode;
      if (this.motion == TowerRotatorBlockEntity.Motion.HOLD) {
         this.targetAz = this.actualAz;
      }

      this.powerLinks.clear();

      for (CompoundTag t : input.listOrEmpty("power_links", CompoundTag.CODEC)) {
         UUID id = parseUuid(t.getStringOr("serial", ""), null);
         long length = t.getLongOr("length", 1L);
         if (id != null && length > 0L && this.powerLinks.size() < 8) {
            this.powerLinks.add(new TowerRotatorBlockEntity.PowerLink(BlockPos.of(t.getLongOr("pos", 0L)), id, length));
         }
      }

      if (input.getBooleanOr("has_radio", false)) {
         UUID id = parseUuid(input.getStringOr("radio_serial", ""), null);
         if (id != null) {
            this.radioPos = BlockPos.of(input.getLongOr("radio_pos", 0L));
            this.radioSerial = id;
         }
      }

      this.structureOk = false;
      this.towerProfile = null;
      this.structureCode = "UNCHECKED";
      this.structureCheckedAt = Long.MIN_VALUE;
      this.lastError = "";
   }

   protected void saveAdditional(ValueOutput output) {
      super.saveAdditional(output);
      output.putString("serial", this.serial.toString());
      if (this.owner != null) {
         output.putString("owner", this.owner.toString());
      }

      output.putBoolean("shared", this.shared);
      output.putBoolean("enabled", this.enabled);
      output.putString("antenna_id", this.antennaId);
      output.putDouble("actual_az", this.actualAz);
      output.putDouble("target_az", this.targetAz);
      output.putString("motion", this.motion.name());
      TypedOutputList<CompoundTag> list = output.list("power_links", CompoundTag.CODEC);

      for (TowerRotatorBlockEntity.PowerLink link : this.powerLinks) {
         CompoundTag tag = new CompoundTag();
         tag.putLong("pos", link.pos().asLong());
         tag.putString("serial", link.serial().toString());
         tag.putLong("length", link.length());
         list.add(tag);
      }

      if (this.radioPos != null && this.radioSerial != null) {
         output.putBoolean("has_radio", true);
         output.putLong("radio_pos", this.radioPos.asLong());
         output.putString("radio_serial", this.radioSerial.toString());
      }
   }

   private static UUID parseUuid(String text, UUID fallback) {
      try {
         return UUID.fromString(text);
      } catch (RuntimeException var3) {
         return fallback;
      }
   }

   public void preRemoveSideEffects(BlockPos pos, BlockState state) {
      super.preRemoveSideEffects(pos, state);
      if (this.level instanceof ServerLevel level) {
         TowerAntennaType old = this.antennaType();
         if (old != null) {
            Block.popResource(level, pos, new ItemStack(TowerRotatorBlocks.antennaItem(old)));
         }

         this.antennaId = "";
         TowerB2Bridge.detachAll(level, this);
         this.powerLinks.clear();
      }
   }

   public static enum Motion {
      HOLD,
      TARGET,
      CW,
      CCW;
   }

   public record PowerLink(BlockPos pos, UUID serial, long length) {
   }
}
