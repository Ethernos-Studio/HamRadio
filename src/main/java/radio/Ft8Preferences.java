package radio;

import net.minecraft.server.level.ServerPlayer;

/** Persists independent per-player preferences in the world's normal player data. */
final class Ft8Preferences {
    private static final String AUTO = "hamradio.ft8.auto";
    private static final String AUTO_OFF = "hamradio.ft8.auto.off";
    private static final String RRR = "hamradio.ft8.rrr";
    private static final String LAST_REPLY = "hamradio.ft8.reply.";

    static void restore(ServerPlayer player, RadioServer.Session session) {
        session.ft8Auto = autoEnabled(player.entityTags());
        session.ftRrr = player.entityTags().contains(RRR);
        for (String tag : player.entityTags()) {
            if (!tag.startsWith(LAST_REPLY)) continue;
            try {
                session.lastAutoReplyTick = Long.parseLong(tag.substring(LAST_REPLY.length()));
            } catch (NumberFormatException ignored) {
                // A malformed old or manually added tag has no effect.
            }
        }
    }

    static boolean autoEnabled(java.util.Set<String> tags) { return !tags.contains(AUTO_OFF); }

    static void saveAuto(ServerPlayer player, boolean value) {
        set(player, AUTO_OFF, !value);
        player.removeTag(AUTO);
    }
    static void saveRrr(ServerPlayer player, boolean value) { set(player, RRR, value); }

    static void recordReply(ServerPlayer player, long tick) {
        for (String tag : java.util.List.copyOf(player.entityTags())) {
            if (tag.startsWith(LAST_REPLY)) player.removeTag(tag);
        }
        player.addTag(LAST_REPLY + tick);
    }

    private static void set(ServerPlayer player, String tag, boolean value) {
        if (value) player.addTag(tag);
        else player.removeTag(tag);
    }

    private Ft8Preferences() {}
}
