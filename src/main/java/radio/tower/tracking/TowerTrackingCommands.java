package radio.tower.tracking;

import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.time.Instant;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

final class TowerTrackingCommands {
   private TowerTrackingCommands() {
   }

   static void register(CommandDispatcher<CommandSourceStack> d) {
      d.register(
         (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal(
                           "hamradio_tracker"
                        )
                        .then(
                           ((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("tle")
                                          .then(Commands.literal("list").executes(TowerTrackingCommands::list)))
                                       .then(Commands.literal("status").executes(TowerTrackingCommands::list)))
                                    .then(
                                       ((LiteralArgumentBuilder)Commands.literal("reload").requires(TowerTrackingCommands::admin))
                                          .executes(TowerTrackingCommands::reload)
                                    ))
                                 .then(
                                    ((LiteralArgumentBuilder)Commands.literal("import").requires(TowerTrackingCommands::admin))
                                       .then(Commands.argument("filename", StringArgumentType.word()).executes(TowerTrackingCommands::importFile))
                                 ))
                              .then(
                                 ((LiteralArgumentBuilder)Commands.literal("remove").requires(TowerTrackingCommands::admin))
                                    .then(Commands.argument("noradId", IntegerArgumentType.integer(1)).executes(TowerTrackingCommands::remove))
                              )
                        ))
                     .then(
                        ((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("station")
                                 .then(Commands.literal("show").executes(TowerTrackingCommands::stationShow)))
                              .then(
                                 ((LiteralArgumentBuilder)Commands.literal("set").requires(TowerTrackingCommands::admin))
                                    .then(
                                       Commands.argument("latitude", DoubleArgumentType.doubleArg(-90.0, 90.0))
                                          .then(
                                             Commands.argument("longitude", DoubleArgumentType.doubleArg(-180.0, 180.0))
                                                .then(
                                                   Commands.argument("altitudeM", DoubleArgumentType.doubleArg(-1000.0, 25000.0))
                                                      .then(
                                                         Commands.argument("name", StringArgumentType.greedyString())
                                                            .executes(TowerTrackingCommands::stationSet)
                                                      )
                                                )
                                          )
                                    )
                              ))
                           .then(
                              ((LiteralArgumentBuilder)Commands.literal("clear").requires(TowerTrackingCommands::admin))
                                 .executes(TowerTrackingCommands::stationClear)
                           )
                     ))
                  .then(
                     Commands.literal("status")
                        .then(Commands.argument("noradId", IntegerArgumentType.integer(1)).executes(TowerTrackingCommands::diagnosticStatus))
                  ))
               .then(Commands.literal("pass").then(Commands.argument("noradId", IntegerArgumentType.integer(1)).executes(TowerTrackingCommands::pass))))
            .then(Commands.literal("gui").executes(TowerTrackingCommands::gui))
      );
   }

   private static boolean admin(CommandSourceStack source) {
      ServerPlayer p = source.getPlayer();
      return p == null || p.level().getServer().isSingleplayerOwner(p.nameAndId()) || p.level().getServer().getPlayerList().isOp(p.nameAndId());
   }

   private static int list(CommandContext<CommandSourceStack> c) {
      TleLibrary lib = TowerTrackingService.library();
      ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal("[HamRadio Tracker] active=" + lib.size()), false);
      long now = Instant.now().getEpochSecond();

      for (TleLibrary.TleRecord r : lib.snapshot()) {
         ((CommandSourceStack)c.getSource())
            .sendSuccess(
               () -> Component.literal(
                  String.format(
                     Locale.ROOT,
                     "id=%d name=\"%s\" format=%s status=%s fresh=%s ageSec=%d epochUtc=%d sha256=%s source=\"%s\" fileName=%s",
                     r.id(),
                     r.name(),
                     r.format(),
                     r.status(now),
                     r.fresh(now),
                     r.ageSeconds(now),
                     r.epochUtc(),
                     r.dataSha256(),
                     r.sourceLabel(),
                     r.fileName()
                  )
               ),
               false
            );
      }

      return lib.size();
   }

   private static int reload(CommandContext<CommandSourceStack> c) {
      return report(c, TowerTrackingService.reload());
   }

   private static int importFile(CommandContext<CommandSourceStack> c) {
      return report(c, TowerTrackingService.importFile(StringArgumentType.getString(c, "filename")));
   }

   private static int report(CommandContext<CommandSourceStack> c, TleLibrary.ImportReport r) {
      ((CommandSourceStack)c.getSource())
         .sendSuccess(
            () -> Component.literal(
               String.format(
                  Locale.ROOT,
                  "files=%d accepted=%d updated=%d duplicates=%d older=%d conflicts=%d invalid=%d active=%d",
                  r.files,
                  r.accepted,
                  r.updated,
                  r.duplicates,
                  r.older,
                  r.conflicts,
                  r.invalid,
                  r.active()
               )
            ),
            false
         );

      for (TleLibrary.ImportReport.Entry e : r.entries) {
         ((CommandSourceStack)c.getSource())
            .sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "%s file=%s id=%d %s", e.status(), e.file(), e.id(), e.message())), false);
      }

      return r.invalid == 0 ? 1 : 0;
   }

   private static int remove(CommandContext<CommandSourceStack> c) {
      int id = IntegerArgumentType.getInteger(c, "noradId");
      boolean removed = TowerTrackingService.remove(id) != null;
      ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal(removed ? "removed id=" + id : "no active satellite id=" + id), false);
      return removed ? 1 : 0;
   }

   private static int stationShow(CommandContext<CommandSourceStack> c) {
      TowerTrackingConfig.Site s = TowerTrackingService.config().site;
      ((CommandSourceStack)c.getSource())
         .sendSuccess(
            () -> Component.literal(
               String.format(
                  Locale.ROOT,
                  "configured=%s name=\"%s\" latitude=%.6f longitude=%.6f altitudeM=%.1f",
                  s.configured,
                  s.name,
                  s.latitude,
                  s.longitude,
                  s.altitudeM
               )
            ),
            false
         );
      return 1;
   }

   private static int stationSet(CommandContext<CommandSourceStack> c) {
      String error = TowerTrackingService.setStation(
         DoubleArgumentType.getDouble(c, "latitude"),
         DoubleArgumentType.getDouble(c, "longitude"),
         DoubleArgumentType.getDouble(c, "altitudeM"),
         StringArgumentType.getString(c, "name")
      );
      if (error != null) {
         ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("invalid station: " + error));
         return 0;
      } else {
         ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal("station saved"), true);
         return 1;
      }
   }

   private static int stationClear(CommandContext<CommandSourceStack> c) {
      TowerTrackingService.clearStation();
      ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal("station cleared"), true);
      return 1;
   }

   private static int diagnosticStatus(CommandContext<CommandSourceStack> c) {
      int id = IntegerArgumentType.getInteger(c, "noradId");
      long now = Instant.now().getEpochSecond();
      JsonObject o = TowerTrackingService.status(id, now);
      if (!o.has("id")) {
         ((CommandSourceStack)c.getSource())
            .sendSuccess(() -> Component.literal("id=" + id + " statusCode=NO_TLE lookAvailable=false autoTrackEligible=false"), false);
         return 0;
      } else {
         String line = "id="
            + o.get("id").getAsInt()
            + " nowUtc="
            + now
            + " name=\""
            + o.get("name").getAsString()
            + "\" format="
            + o.get("format").getAsString()
            + " status="
            + o.get("status").getAsString()
            + " fresh="
            + o.get("fresh").getAsBoolean()
            + " ageSec="
            + o.get("ageSec").getAsLong()
            + " epochUtc="
            + o.get("epochUtc").getAsLong()
            + " source=\""
            + o.get("source").getAsString()
            + "\" sha256="
            + o.get("sha256").getAsString()
            + " fileName="
            + o.get("fileName").getAsString();
         if (o.get("lookAvailable").getAsBoolean()) {
            line = line
               + String.format(
                  Locale.ROOT,
                  " az=%.3f el=%.3f rangeKm=%.3f above=%s lookAvailable=true",
                  o.get("az").getAsDouble(),
                  o.get("el").getAsDouble(),
                  o.get("rangeKm").getAsDouble(),
                  o.get("above").getAsBoolean()
               );
         } else {
            line = line + " az=- el=- rangeKm=- above=- lookAvailable=false lookError=" + o.get("lookError").getAsString();
         }

         line = line + " statusCode=" + o.get("statusCode").getAsString() + " autoTrackEligible=" + o.get("autoTrackEligible").getAsBoolean();
         final String shown = line;
         ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal(shown), false);
         return 1;
      }
   }

   private static int pass(CommandContext<CommandSourceStack> c) {
      int id = IntegerArgumentType.getInteger(c, "noradId");
      TowerTrackingService.PassResult p = TowerTrackingService.nextPass(id, Instant.now().getEpochSecond());
      String line = "id=" + id + " nowUtc=" + Instant.now().getEpochSecond() + " state=" + p.state();
      if ("READY".equals(p.state())) {
         line = line
            + String.format(
               Locale.ROOT,
               " riseUtc=%d peakUtc=%d setUtc=%d maxEl=%.3f riseAz=%.3f peakAz=%.3f setAz=%.3f",
               p.pass().rise(),
               p.pass().peak(),
               p.pass().set(),
               p.pass().max(),
               p.rise().az(),
               p.peak().az(),
               p.set().az()
            );
      } else if (!"NONE".equals(p.state())) {
         line = line + " reason=" + p.reason();
      }

      String output = line;
      ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal(output), false);
      return 1;
   }

   private static int gui(CommandContext<CommandSourceStack> c) {
      ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayer();
      if (p == null) {
         ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("gui requires a player"));
         return 0;
      } else {
         TowerTrackingService.openScreen(p, null);
         return 1;
      }
   }
}
