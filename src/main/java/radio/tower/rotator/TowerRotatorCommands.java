package radio.tower.rotator;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import radio.TowerB2Bridge;

final class TowerRotatorCommands {
   private TowerRotatorCommands() {
   }

   static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
      dispatcher.register(
         (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal(
                                             "hamradio_rotator"
                                          )
                                          .then(
                                             Commands.literal("status")
                                                .then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(TowerRotatorCommands::status))
                                          ))
                                       .then(
                                          Commands.literal("target")
                                             .then(
                                                Commands.argument("pos", BlockPosArgument.blockPos())
                                                   .then(
                                                      Commands.argument("degrees", DoubleArgumentType.doubleArg(0.0, 360.0))
                                                         .executes(c -> action(c, "target", DoubleArgumentType.getDouble(c, "degrees")))
                                                   )
                                             )
                                       ))
                                    .then(
                                       Commands.literal("north")
                                          .then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> action(c, "north", 0.0)))
                                    ))
                                 .then(
                                    Commands.literal("stop").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> action(c, "stop", 0.0)))
                                 ))
                              .then(
                                 Commands.literal("cw")
                                    .then(
                                       ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> action(c, "cw", 5.0)))
                                          .then(
                                             Commands.argument("degrees", DoubleArgumentType.doubleArg(1.0, 45.0))
                                                .executes(c -> action(c, "cw", DoubleArgumentType.getDouble(c, "degrees")))
                                          )
                                    )
                              ))
                           .then(
                              Commands.literal("ccw")
                                 .then(
                                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> action(c, "ccw", 5.0)))
                                       .then(
                                          Commands.argument("degrees", DoubleArgumentType.doubleArg(1.0, 45.0))
                                             .executes(c -> action(c, "ccw", DoubleArgumentType.getDouble(c, "degrees")))
                                       )
                                 )
                           ))
                        .then(Commands.literal("unmount").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(TowerRotatorCommands::unmount))))
                     .then(Commands.literal("unlink").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(TowerRotatorCommands::unlink))))
                  .then(
                     Commands.literal("probe")
                        .then(
                           Commands.argument("player", StringArgumentType.word())
                              .then(
                                 ((RequiredArgumentBuilder)Commands.argument("radio", BlockPosArgument.blockPos()).executes(c -> probe(c, false, 0L)))
                                    .then(
                                       Commands.argument("hz", LongArgumentType.longArg(100000L, 30000000000L))
                                          .executes(c -> probe(c, false, LongArgumentType.getLong(c, "hz")))
                                    )
                              )
                        )
                  ))
               .then(
                  Commands.literal("tuneprobe")
                     .then(
                        Commands.argument("player", StringArgumentType.word())
                           .then(
                              ((RequiredArgumentBuilder)Commands.argument("radio", BlockPosArgument.blockPos()).executes(c -> probe(c, true, 0L)))
                                 .then(
                                    Commands.argument("hz", LongArgumentType.longArg(100000L, 30000000000L))
                                       .executes(c -> probe(c, true, LongArgumentType.getLong(c, "hz")))
                                 )
                           )
                     )
               ))
            .then(Commands.literal("shared").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(TowerRotatorCommands::toggleShared)))
      );
   }

   private static TowerRotatorBlockEntity be(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
      BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
      ServerLevel level = ((CommandSourceStack)ctx.getSource()).getLevel();
      return level.getBlockEntity(pos) instanceof TowerRotatorBlockEntity be ? be : null;
   }

   private static boolean mayUse(CommandSourceStack source, TowerRotatorBlockEntity be) {
      ServerPlayer player = source.getPlayer();
      return player == null || be.access(player) && source.getLevel().mayInteract(player, be.getBlockPos());
   }

   private static int status(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
      TowerRotatorBlockEntity be = be(ctx);
      if (be == null) {
         ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Not a Tower Rotator block"));
         return 0;
      } else if (!mayUse((CommandSourceStack)ctx.getSource(), be)) {
         ((CommandSourceStack)ctx.getSource()).sendFailure(Component.translatable("message.hamradio.tower_rotator.error.NO_ACCESS"));
         return 0;
      } else {
         ServerLevel level = ((CommandSourceStack)ctx.getSource()).getLevel();
         be.refreshTower(level, true);
         TowerRotatorNetwork.View v = be.view(level, false);
         String text = String.format(
            Locale.ROOT,
            "[HamRadio Rotator] actual=%.2f target=%.2f dir=%s mode=%s antenna=%s profile=%s status=%s structure=%s linked=%s powered=%s shared=%s",
            v.actualAz(),
            v.targetAz(),
            v.direction(),
            v.mode(),
            v.antennaId().isEmpty() ? "-" : v.antennaId(),
            v.profile().isEmpty() ? "-" : v.profile(),
            v.status(),
            v.structureCode(),
            v.linked(),
            v.powered(),
            v.shared()
         );
         ((CommandSourceStack)ctx.getSource()).sendSuccess(() -> Component.literal(text), false);
         return 1;
      }
   }

   private static int action(CommandContext<CommandSourceStack> ctx, String op, double value) throws CommandSyntaxException {
      TowerRotatorBlockEntity be = be(ctx);
      if (be == null) {
         ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Not a Tower Rotator block"));
         return 0;
      } else if (!mayUse((CommandSourceStack)ctx.getSource(), be)) {
         ((CommandSourceStack)ctx.getSource()).sendFailure(Component.translatable("message.hamradio.tower_rotator.error.NO_ACCESS"));
         return 0;
      } else {
         ServerLevel level = ((CommandSourceStack)ctx.getSource()).getLevel();
         String error = be.handleAction(level, op, value);
         if (!error.isEmpty()) {
            ((CommandSourceStack)ctx.getSource()).sendFailure(Component.translatable("message.hamradio.tower_rotator.error." + error));
            return 0;
         } else {
            be.syncAll(level);
            TowerRotatorNetwork.View v = be.view(level, false);
            ((CommandSourceStack)ctx.getSource())
               .sendSuccess(
                  () -> Component.literal(
                     String.format(
                        Locale.ROOT,
                        "[HamRadio Rotator] actual=%.2f target=%.2f dir=%s mode=%s status=%s",
                        v.actualAz(),
                        v.targetAz(),
                        v.direction(),
                        v.mode(),
                        v.status()
                     )
                  ),
                  false
               );
            return 1;
         }
      }
   }

   private static int unmount(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
      TowerRotatorBlockEntity be = be(ctx);
      ServerPlayer player = ((CommandSourceStack)ctx.getSource()).getPlayer();
      if (be != null && player != null) {
         if (!mayUse((CommandSourceStack)ctx.getSource(), be)) {
            ((CommandSourceStack)ctx.getSource()).sendFailure(Component.translatable("message.hamradio.tower_rotator.error.NO_ACCESS"));
            return 0;
         } else {
            String error = be.removeAntenna(player);
            if (!error.isEmpty()) {
               ((CommandSourceStack)ctx.getSource()).sendFailure(Component.translatable("message.hamradio.tower_rotator.error." + error));
               return 0;
            } else {
               be.syncAll(((CommandSourceStack)ctx.getSource()).getLevel());
               return 1;
            }
         }
      } else {
         ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Requires a player at a Tower Rotator"));
         return 0;
      }
   }

   private static int unlink(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
      TowerRotatorBlockEntity be = be(ctx);
      if (be == null) {
         ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Not a Tower Rotator block"));
         return 0;
      } else if (!mayUse((CommandSourceStack)ctx.getSource(), be)) {
         ((CommandSourceStack)ctx.getSource()).sendFailure(Component.translatable("message.hamradio.tower_rotator.error.NO_ACCESS"));
         return 0;
      } else {
         ServerLevel level = ((CommandSourceStack)ctx.getSource()).getLevel();
         TowerB2Bridge.detachRadio(level, be);
         be.syncAll(level);
         ((CommandSourceStack)ctx.getSource()).sendSuccess(() -> Component.literal("[HamRadio Rotator] coax link removed"), false);
         return 1;
      }
   }

   private static int probe(CommandContext<CommandSourceStack> ctx, boolean tune, long hz) throws CommandSyntaxException {
      ServerPlayer player = ((CommandSourceStack)ctx.getSource()).getServer().getPlayerList().getPlayerByName(StringArgumentType.getString(ctx, "player"));
      if (player == null) {
         ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Player is not online"));
         return 0;
      } else {
         BlockPos radioPos = BlockPosArgument.getLoadedBlockPos(ctx, "radio");
         String result = TowerB2Bridge.probe(player, radioPos, tune, hz);
         ((CommandSourceStack)ctx.getSource()).sendSuccess(() -> Component.literal(result), false);
         return 1;
      }
   }

   private static int toggleShared(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
      TowerRotatorBlockEntity be = be(ctx);
      ServerPlayer player = ((CommandSourceStack)ctx.getSource()).getPlayer();
      if (be != null && player != null) {
         String error = be.toggleShared(player);
         if (!error.isEmpty()) {
            ((CommandSourceStack)ctx.getSource()).sendFailure(Component.translatable("message.hamradio.tower_rotator.error." + error));
            return 0;
         } else {
            be.syncAll(((CommandSourceStack)ctx.getSource()).getLevel());
            ((CommandSourceStack)ctx.getSource()).sendSuccess(() -> Component.literal("[HamRadio Rotator] shared=" + be.shared()), false);
            return 1;
         }
      } else {
         ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Requires a player at a Tower Rotator"));
         return 0;
      }
   }
}
