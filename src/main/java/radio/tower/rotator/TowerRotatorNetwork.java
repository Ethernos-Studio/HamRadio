package radio.tower.rotator;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import radio.HamRadio;
import radio.tower.tracking.TowerTrackingService;

public final class TowerRotatorNetwork {
   private TowerRotatorNetwork() {
   }

   static void init() {
      PayloadTypeRegistry.serverboundPlay().register(TowerRotatorNetwork.Action.TYPE, TowerRotatorNetwork.Action.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(TowerRotatorNetwork.View.TYPE, TowerRotatorNetwork.View.CODEC);
      ServerPlayNetworking.registerGlobalReceiver(TowerRotatorNetwork.Action.TYPE, (packet, context) -> handle(context.player(), packet));
   }

   private static void handle(ServerPlayer player, TowerRotatorNetwork.Action a) {
      ServerLevel level = player.level();
      BlockPos pos = new BlockPos(a.x(), a.y(), a.z());
      if (level.isLoaded(pos) && !(player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 4096.0)) {
         if (level.getBlockEntity(pos) instanceof TowerRotatorBlockEntity be) {
            if (be.access(player) && level.mayInteract(player, pos)) {
               String op = a.op();
               if (op.equals("satellite")) {
                  TowerTrackingService.openScreen(player, be.getBlockPos());
               } else {
                  String error;
                  if (op.equals("unmount")) {
                     error = be.removeAntenna(player);
                  } else if (op.equals("shared")) {
                     error = be.toggleShared(player);
                  } else {
                     error = be.handleAction(level, op, a.value());
                  }

                  if (!error.isEmpty()) {
                     player.sendOverlayMessage(Component.translatable("message.hamradio.tower_rotator.error." + error));
                  }

                  send(player, be.view(level, false));
                  be.broadcastView(level, player);
               }
            } else {
               player.sendOverlayMessage(Component.translatable("message.hamradio.tower_rotator.no_access"));
               send(player, be.view(level, false));
            }
         }
      }
   }

   public static void send(ServerPlayer player, TowerRotatorNetwork.View view) {
      if (ServerPlayNetworking.canSend(player, TowerRotatorNetwork.View.TYPE)) {
         ServerPlayNetworking.send(player, view);
      }
   }

   public record Action(int x, int y, int z, String op, double value) implements CustomPacketPayload {
      public static final Type<TowerRotatorNetwork.Action> TYPE = new Type(HamRadio.id("tower_rotator_action"));
      public static final StreamCodec<RegistryFriendlyByteBuf, TowerRotatorNetwork.Action> CODEC = StreamCodec.of((b, p) -> {
         b.writeVarInt(p.x);
         b.writeVarInt(p.y);
         b.writeVarInt(p.z);
         b.writeUtf(p.op, 24);
         b.writeDouble(p.value);
      }, b -> new TowerRotatorNetwork.Action(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readUtf(24), b.readDouble()));

      public Type<? extends CustomPacketPayload> type() {
         return TYPE;
      }
   }

   public record View(
      int x,
      int y,
      int z,
      double actualAz,
      double targetAz,
      double speedDegPerSec,
      boolean moving,
      String direction,
      String mode,
      String antennaId,
      String profile,
      String status,
      String structureCode,
      boolean structureOk,
      boolean powered,
      boolean linked,
      boolean shared,
      boolean enabled,
      boolean open
   ) implements CustomPacketPayload {
      public static final Type<TowerRotatorNetwork.View> TYPE = new Type(HamRadio.id("tower_rotator_view"));
      public static final StreamCodec<RegistryFriendlyByteBuf, TowerRotatorNetwork.View> CODEC = StreamCodec.of(
         (b, p) -> {
            b.writeVarInt(p.x);
            b.writeVarInt(p.y);
            b.writeVarInt(p.z);
            b.writeDouble(p.actualAz);
            b.writeDouble(p.targetAz);
            b.writeDouble(p.speedDegPerSec);
            b.writeBoolean(p.moving);
            b.writeUtf(p.direction, 8);
            b.writeUtf(p.mode, 8);
            b.writeUtf(p.antennaId, 48);
            b.writeUtf(p.profile, 8);
            b.writeUtf(p.status, 32);
            b.writeUtf(p.structureCode, 64);
            b.writeBoolean(p.structureOk);
            b.writeBoolean(p.powered);
            b.writeBoolean(p.linked);
            b.writeBoolean(p.shared);
            b.writeBoolean(p.enabled);
            b.writeBoolean(p.open);
         },
         b -> new TowerRotatorNetwork.View(
            b.readVarInt(),
            b.readVarInt(),
            b.readVarInt(),
            b.readDouble(),
            b.readDouble(),
            b.readDouble(),
            b.readBoolean(),
            b.readUtf(8),
            b.readUtf(8),
            b.readUtf(48),
            b.readUtf(8),
            b.readUtf(32),
            b.readUtf(64),
            b.readBoolean(),
            b.readBoolean(),
            b.readBoolean(),
            b.readBoolean(),
            b.readBoolean(),
            b.readBoolean()
         )
      );

      public Type<? extends CustomPacketPayload> type() {
         return TYPE;
      }
   }
}
