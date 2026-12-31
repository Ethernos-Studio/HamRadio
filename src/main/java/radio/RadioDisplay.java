package radio;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Encodes the current tuning as vanilla item-model selectors. Index zero remains the antenna variant. */
public record RadioDisplay(long primary, long secondary) {
    static final RadioDisplay OFF = new RadioDisplay(0, 0);

    static RadioDisplay of(String id, Tuning tuning, boolean powered) {
        if (!powered || tuning == null) return OFF;
        if (id.equals("repeater")) return new RadioDisplay(tuning.hz, tuning.txHz());
        return new RadioDisplay(tuning.currentHz(), tuning.second > 0 ? tuning.second : 0);
    }

    static RadioDisplay handheld(ItemStack stack, String id, Tuning tuning) {
        return of(id, tuning, GearItems.charge(stack) > 0);
    }

    static String frequency(long hz) {
        return hz > 0 ? String.format(Locale.ROOT, "%4d.%06d", hz / 1_000_000L, hz % 1_000_000L) : "           ";
    }

    public void apply(ItemStack stack, String attachment) {
        var values = new ArrayList<String>(23);
        values.add(attachment);
        for (long hz : new long[]{primary, secondary}) {
            for (char digit : frequency(hz).toCharArray()) {
                values.add(digit == '.' ? "dot" : digit == ' ' ? "" : Character.toString(digit));
            }
        }
        var previous = stack.get(DataComponents.CUSTOM_MODEL_DATA);
        var next = previous == null
            ? new CustomModelData(List.of(), List.of(), List.copyOf(values), List.of())
            : new CustomModelData(previous.floats(), previous.flags(), List.copyOf(values), previous.colors());
        if (!next.equals(previous)) stack.set(DataComponents.CUSTOM_MODEL_DATA, next);
    }
}
