package gtnhqol.neikit.core;

import java.util.List;

/** One recipe of the tracked bookmark group, with what NEI's chain math says about it. */
public record Recipe(String key, String category, String title, boolean workbench, long runs,
        List<Input> inputs, List<Output> outputs) {

    /**
     * @param options accepted ingredient ids, the chosen one first
     * @param perCraft amount one craft takes
     * @param consumed false for a tool or catalyst, which is needed once and not used up
     * @param returns the id of what a craft hands back for it, such as the empty bucket, or null
     */
    public record Input(List<String> options, long perCraft, boolean consumed, String returns) {
        public Input(List<String> options, long perCraft, boolean consumed) {
            this(options, perCraft, consumed, null);
        }

        public long need(long crafts) {
            return consumed ? Math.multiplyExact(perCraft, crafts) : perCraft;
        }
    }

    public record Output(String id, long perCraft, boolean chanced) {}
}
