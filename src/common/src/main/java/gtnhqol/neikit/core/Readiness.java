package gtnhqol.neikit.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Whether what a machine already holds covers a step's shortfall. Shared alternatives are handled as a maximum
 * flow, so one stack is never counted for two inputs.
 */
public final class Readiness {
    private Readiness() {}

    /** @param contents ingredient id to amount inside the machine, or null when the server has not reported it */
    public static Plan.Status status(Plan.Step step, Map<String, Long> contents) {
        if (contents == null || step.demands.isEmpty()) return step.status;
        boolean shortage = step.demands.stream().anyMatch(demand -> demand.shortfall() > 0);
        if (!shortage && step.status != Plan.Status.STAGED) return step.status;
        Allocation allocation = new Allocation(step.demands, contents);
        boolean waiting = false;
        for (int i = 0; i < step.demands.size(); i++) {
            long required = step.demands.get(i).shortfall();
            if (required > 0 && allocation.satisfy(i, required) < required) waiting = true;
        }
        boolean staged = false;
        for (int i = 0; i < step.demands.size(); i++) {
            long required = step.demands.get(i).staged();
            if (required > 0 && allocation.satisfy(i, required) < required) staged = true;
        }
        if (waiting) return Plan.Status.WAITING;
        return staged ? Plan.Status.STAGED : Plan.Status.READY;
    }

    static final class Allocation {
        private final long[] remaining;
        private final long[][] assigned;
        private final boolean[][] matches;

        Allocation(List<Demand> demands, Map<String, Long> contents) {
            List<Map.Entry<String, Long>> supplies = new ArrayList<>(contents.entrySet());
            remaining = new long[supplies.size()];
            assigned = new long[demands.size()][supplies.size()];
            matches = new boolean[demands.size()][supplies.size()];
            for (int j = 0; j < supplies.size(); j++) {
                remaining[j] = supplies.get(j).getValue();
                for (int i = 0; i < demands.size(); i++) {
                    matches[i][j] = demands.get(i).options().contains(supplies.get(j).getKey());
                }
            }
        }

        long satisfy(int demand, long required) {
            long allocated = 0;
            while (allocated < required) {
                long moved = move(demand, required - allocated, new boolean[remaining.length]);
                if (moved == 0) break;
                allocated += moved;
            }
            return allocated;
        }

        // Reassigns a shared alternative when another input needs the only compatible stack.
        private long move(int demand, long amount, boolean[] visited) {
            for (int stock = 0; stock < remaining.length; stock++) {
                if (!matches[demand][stock] || visited[stock]) continue;
                visited[stock] = true;
                long available = Math.min(amount, remaining[stock]);
                if (available > 0) {
                    assigned[demand][stock] += available;
                    remaining[stock] -= available;
                    return available;
                }
                for (int other = 0; other < assigned.length; other++) {
                    if (other != demand && assigned[other][stock] > 0) {
                        long moved = move(other, Math.min(amount, assigned[other][stock]), visited);
                        if (moved > 0) {
                            assigned[other][stock] -= moved;
                            assigned[demand][stock] += moved;
                            return moved;
                        }
                    }
                }
            }
            return 0;
        }
    }
}
