package radio;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Per-tick memoization table. All link-budget math is deterministic for a fixed tick, so repeated evaluations of the
 * same transmitter/receiver/antenna tuple within one game tick (e.g. 2-3 CW stream calls per tick, or several concurrent
 * speakers computing interference for the same listener channel) can share one result.
 */
public final class TickMemo<V> {
    private static final class Slot {
        long tick;
        Object value;
        Slot(long tick, Object value) { this.tick = tick; this.value = value; }
    }
    private final Map<Object, Slot> map = new HashMap<>();
    private final long maxAge;
    private final int maxEntries;
    private long lastCleanupTick = Long.MIN_VALUE;
    private long hits, misses;

    public TickMemo(long maxAgeTicks, int maxEntries) {
        this.maxAge = Math.max(0, maxAgeTicks);
        this.maxEntries = Math.max(64, maxEntries);
    }

    @SuppressWarnings("unchecked")
    public V compute(long tick, Object key, Supplier<V> supplier) {
        Slot s = map.get(key);
        if (s != null && tick - s.tick <= maxAge && tick >= s.tick) {
            hits++;
            return (V) s.value;
        }
        misses++;
        V value = supplier.get();
        if (map.size() >= maxEntries) cleanup(tick);
        if (map.size() < maxEntries) map.put(key, new Slot(tick, value));
        return value;
    }

    private void cleanup(long tick) {
        if (tick == lastCleanupTick && map.size() >= maxEntries * 2) {
            map.clear();
            return;
        }
        lastCleanupTick = tick;
        Iterator<Map.Entry<Object, Slot>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            if (tick - it.next().getValue().tick > maxAge) it.remove();
        }
    }

    public void clear() { map.clear(); hits = 0; misses = 0; }
    public long hits() { return hits; }
    public long misses() { return misses; }
    public int size() { return map.size(); }
}
