package radio;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import radio.tower.rotator.TowerAntennaType;
import radio.tower.rotator.TowerRotatorBlockEntity;

public final class TowerB2Bridge {
   private TowerB2Bridge() {
   }

   public static TowerRotatorBlockEntity rotator(ServerLevel level, BlockPos pos) {
      return level.getBlockEntity(pos) instanceof TowerRotatorBlockEntity be ? be : null;
   }

   static TowerRotatorBlockEntity rotatorForLink(ServerLevel level, Device.Link link) {
      if (link == null) {
         return null;
      } else {
         TowerRotatorBlockEntity be = rotator(level, link.pos());
         return be != null && be.serial().toString().equals(link.serial()) ? be : null;
      }
   }

   static List<RadioCatalog.Band> bandsFor(TowerRotatorBlockEntity be) {
      TowerAntennaType type = be.antennaType();
      return type == null ? List.of() : RadioCatalog.bands.stream().filter(type::acceptsBand).toList();
   }

   static int freePort(Device radio, TowerRotatorBlockEntity be) {
      List<RadioCatalog.Band> bands = bandsFor(be)
         .stream()
         .sorted(Comparator.comparing(b -> !b.name().equals(be.antennaType().bands().iterator().next())))
         .toList();
      return RadioPorts.free(radio.kind, bands, radio.radioLinks().stream().map(Device.Link::port).collect(Collectors.toSet()), radio.radioLinks().size());
   }

   static boolean portAllows(Device radio, Device.Link link, RadioCatalog.Band band, boolean tx) {
      return RadioPorts.accepts(radio.kind, link.port(), band, tx);
   }

   static void attachCoax(Device radio, TowerRotatorBlockEntity be, long length, int port) {
      Device.Link link = new Device.Link(be.getBlockPos(), be.serial().toString(), length, port, List.of());
      if (radio.rf == null) {
         radio.rf = link;
      } else {
         radio.moreRf.add(link);
      }

      radio.clearMatch();
      radio.setChanged();
      be.setRadioLink(radio.getBlockPos(), radio.serial);
   }

   public static void detachRadio(ServerLevel level, TowerRotatorBlockEntity be) {
      BlockPos radioPos = be.radioPos();
      UUID radioSerial = be.radioSerial();
      if (radioPos != null && radioSerial != null) {
         Device radio = Device.at(level, radioPos);
         if (radio != null && radio.serial.equals(radioSerial)) {
            boolean changed = radio.rf != null && radio.rf.pos().equals(be.getBlockPos()) && radio.rf.serial().equals(be.serial().toString());
            if (changed) {
               radio.rf = null;
            }

            if (radio.moreRf.removeIf(x -> x.pos().equals(be.getBlockPos()) && x.serial().equals(be.serial().toString()))) {
               changed = true;
            }

            if (changed) {
               radio.clearMatch();
               radio.setChanged();
            }
         }
      }

      be.clearRadioLink();
   }

   public static void detachAll(ServerLevel level, TowerRotatorBlockEntity be) {
      detachRadio(level, be);

      for (TowerRotatorBlockEntity.PowerLink link : be.powerLinks()) {
         Device battery = Device.at(level, link.pos());
         if (battery != null && battery.serial.equals(link.serial())) {
            battery.power.removeIf(x -> x.pos().equals(be.getBlockPos()) && x.serial().equals(be.serial().toString()));
            battery.setChanged();
         }
      }

      for (TowerRotatorBlockEntity.PowerLink linkx : List.copyOf(be.powerLinks())) {
         be.removePowerLink(linkx.serial());
      }
   }

   public static boolean hasPower(ServerLevel level, TowerRotatorBlockEntity be, long cost) {
      if (cost <= 0L) {
         return true;
      } else {
         for (TowerRotatorBlockEntity.PowerLink link : be.powerLinks()) {
            Device battery = Device.at(level, link.pos());
            if (battery != null && battery.serial.equals(link.serial()) && battery.battery() && battery.enabled && !battery.burnt) {
               long need = RadioPhysics.draw(cost, link.length());
               if (battery.energy >= need) {
                  return true;
               }
            }
         }

         return false;
      }
   }

   public static boolean consume(ServerLevel level, TowerRotatorBlockEntity be, long cost) {
      if (cost <= 0L) {
         return true;
      } else {
         for (TowerRotatorBlockEntity.PowerLink link : be.powerLinks()) {
            Device battery = Device.at(level, link.pos());
            if (battery != null && battery.serial.equals(link.serial()) && battery.battery() && battery.enabled && !battery.burnt) {
               long need = RadioPhysics.draw(cost, link.length());
               if (battery.energy >= need) {
                  battery.chargeTo(battery.energy - need);
                  return true;
               }
            }
         }

         return false;
      }
   }

   public static boolean radioLinkValid(ServerLevel level, TowerRotatorBlockEntity be) {
      if (be.radioPos() != null && be.radioSerial() != null) {
         Device radio = Device.at(level, be.radioPos());
         return radio != null && radio.serial.equals(be.radioSerial())
            ? radio.radioLinks().stream().anyMatch(x -> x.pos().equals(be.getBlockPos()) && x.serial().equals(be.serial().toString()))
            : false;
      } else {
         return false;
      }
   }

   static RadioServer.Site site(RadioServer.Endpoint endpoint, Device.Link cable, long hz) {
      ServerLevel level = endpoint.level();
      TowerRotatorBlockEntity be = rotatorForLink(level, cable);
      if (be != null && be.enabled()) {
         be.refreshTower(level, false);
         TowerAntennaType type = be.antennaType();
         RadioCatalog.Band band = RadioCatalog.band(hz);
         if (be.structureOk() && type != null && band != null && type.acceptsBand(band)) {
            RotatorGeometry.Aim aim = new RotatorGeometry.Aim(be.actualAz(), 0.0);
            RotatorControl view = new RotatorControl();
            view.actual = aim;
            view.target = aim;
            view.mode = RotatorControl.Mode.MANUAL;
            view.pathAvailable = true;
            Vec3 feed = Vec3.atBottomCenterOf(be.getBlockPos()).add(0.0, 1.1, 0.0);
            Vec3 axis = RotatorControl.axis(aim);
            double height = Double.NaN;
            if (level.hasChunkAt(be.getBlockPos())) {
               int terrain = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, be.getBlockPos().getX(), be.getBlockPos().getZ());
               height = Math.max(0.0, feed.y - terrain);
            }
            return new RadioServer.Site(feed, axis, "rotator_yagi", cable.length(), hz, view, null, height, 0.0);
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   static TunerMatch.Reflection vector(RadioServer.Endpoint endpoint, TowerRotatorBlockEntity be) {
      RadioCatalog.Band band = RadioCatalog.band(endpoint.t().txHz());
      TowerAntennaType type = be.antennaType();
      if (band != null && type != null && type.acceptsBand(band)) {
         long hz = endpoint.t().txHz();
         long resonance = RadioCatalog.antennaGroup(band).equals("UV") && RadioCatalog.band(hz) != null
            ? RadioCatalog.band(hz).home()
            : RadioCatalog.geometryFrequency(band, false);
         int ground = 0;
         BlockPos root = be.getBlockPos();

         for (int i = 1; i <= 12; i++) {
            BlockPos q = root.below(i);
            if (endpoint.level().getBlockState(q).canOcclude()) {
               break;
            }

            ground++;
         }

         TunerMatch.Z z = TunerMatch.impedance("rotator_yagi", hz, resonance, ground + AntennaGeometry.height("rotator_yagi", band.home()), 0.0, 0.0);
         Device.Link fixedLink = endpoint.fixedLink(hz, true);
         if (fixedLink == null) return null;
         long metres = fixedLink.length();
         return TunerMatch.vector(z, RadioPhysics.coax(hz / 1000000.0, metres), hz, metres);
      } else {
         return null;
      }
   }

   static boolean rotatorMatchesTune(RadioServer.Endpoint endpoint, TowerRotatorBlockEntity be) {
      RadioCatalog.Band band = RadioCatalog.band(endpoint.t().txHz());
      return band != null && be != null && be.enabled() && be.antennaType() != null && be.antennaType().acceptsBand(band)
         ? be.serial().toString().equals(endpoint.device().tuneAntenna)
            && band.name().equals(endpoint.device().tuneBand)
            && endpoint.device().tuneFrequency > 0L
            && Math.abs(endpoint.t().txHz() - endpoint.device().tuneFrequency) <= Math.max(500L, endpoint.device().tuneFrequency / 500L)
         : false;
   }

   public static String probe(ServerPlayer player, BlockPos radioPos, boolean tune) {
      return probe(player, radioPos, tune, 0L);
   }

   public static String probe(ServerPlayer player, BlockPos radioPos, boolean tune, long hzOverride) {
      ServerLevel level = player.level();
      Device radio = Device.at(level, radioPos);
      if (radio != null && radio.radio()) {
         RadioCatalog.Model model = RadioCatalog.BY_ID.get(radio.kind);
         Tuning probeTuning = radio.tuning;
         if (hzOverride > 0L && hzOverride != radio.tuning.hz) {
            probeTuning = new Tuning(model);
            probeTuning.hz = hzOverride;
            RadioCatalog.Band probeBand = RadioCatalog.band(hzOverride);
            if (probeBand != null && hzOverride >= 30000000L) {
               probeTuning.mode = RadioCatalog.Mode.FM;
            } else {
               probeTuning.mode = radio.tuning.mode;
            }
         }

         RadioServer.Session session = new RadioServer.Session(RadioServer.Origin.BLOCK, null, radioPos, level, radio.serial);
         RadioServer.Endpoint endpoint = new RadioServer.Endpoint(player, radio, ItemStack.EMPTY, model, probeTuning, session);
         long hz = endpoint.t().txHz();
         RadioServer.Site site = endpoint.site(hz, true);
         StringBuilder out = new StringBuilder();
         out.append(
            String.format(
               Locale.ROOT,
               "probe: hz=%d model=%s band=%s site=%s",
               hz,
               model.id(),
               RadioCatalog.band(hz) == null ? "-" : RadioCatalog.band(hz).name(),
               site == null ? "NONE" : site.ant()
            )
         );
         if (site != null) {
            Vec3 forward = site.direction();
            Vec3 east = new Vec3(1.0, 0.0, 0.0);
            Vec3 north = new Vec3(0.0, 0.0, -1.0);
            out.append(
               String.format(
                  Locale.ROOT,
                  " pos=(%.2f,%.2f,%.2f) dir=(%.3f,%.3f,%.3f) height=%s coupling=%.3f gainForward=%.2f gainSide=%.2f gainBack=%.2f gainNorth=%.2f gainEast=%.2f gainSouth=%.2f gainWest=%.2f gainUp=%.2f",
                  site.pos().x,
                  site.pos().y,
                  site.pos().z,
                  forward.x,
                  forward.y,
                  forward.z,
                  Double.isFinite(site.height()) ? String.format(Locale.ROOT, "%.2f", site.height()) : "NaN",
                  site.coupling(),
                  site.gain(forward),
                  site.gain(forward.cross(new Vec3(0.0, 1.0, 0.0)).normalize()),
                  site.gain(forward.scale(-1.0)),
                  site.gain(north),
                  site.gain(east),
                  site.gain(north.scale(-1.0)),
                  site.gain(east.scale(-1.0)),
                  site.gain(new Vec3(0.0, 1.0, 0.0))
               )
            );
         }

         TunerMatch.Reflection vector = endpoint.vector();
         out.append(
            String.format(
               Locale.ROOT,
               " vector=%s swr=%.3f matched=%s permittedTx=%s",
               vector == null ? "NONE" : String.format(Locale.ROOT, "%.4f", vector.magnitude()),
               endpoint.swr(),
               endpoint.matched(),
               endpoint.permittedTx()
            )
         );
         if (tune) {
            boolean ok = endpoint.tune();
            out.append(
               String.format(
                  Locale.ROOT,
                  " tune=%s tuneState=%s swrAfter=%.3f matchedAfter=%s permittedTxAfter=%s",
                  ok,
                  session.tuneState,
                  endpoint.swr(),
                  endpoint.matched(),
                  endpoint.permittedTx()
               )
            );
         }

         return out.toString();
      } else {
         return "probe: not a radio Device at " + radioPos.toShortString();
      }
   }
}
