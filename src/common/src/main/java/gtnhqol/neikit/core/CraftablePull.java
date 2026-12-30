package gtnhqol.neikit.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Picks what to pull out of an open container so that only whole crafts, with every input physically present, get
 * their materials. Items the player already carries are used first and are not pulled.
 */
public final class CraftablePull {
    private CraftablePull() {}

    /**
     * A filled container in stock: {@code count} of item {@code id}, each holding {@code amount} mB of {@code fluid}.
     * What is left in an opened one serves a later recipe only if it is {@code shared}; a bucket is used up whole.
     */
    public record Tank(String id, String fluid, long amount, long count, boolean onHand, boolean shared) {}

    /**
     * @param recipes chain recipes with their craft counts
     * @param held what the player carries
     * @param source what the container holds
     * @param machineFluids fluid already inside the machine of a recipe key, which needn't be brought again
     * @return ingredient id to amount to take out of the container
     */
    public static Map<String, Long> select(List<Recipe> recipes, Map<String, Long> held, Map<String, Long> source,
            List<Tank> tanks, Map<String, Map<String, Long>> machineFluids) {
        Map<String, Recipe> producers = new HashMap<>();
        for (Recipe recipe : recipes) {
            for (Recipe.Output output : recipe.outputs()) producers.putIfAbsent(output.id(), recipe);
        }
        List<Recipe> order = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        for (Recipe recipe : recipes) visit(recipe, producers, visited, order);

        State state = new State(held, source, tanks);
        for (Recipe recipe : order) {
            if (recipe.runs() <= 0) continue;
            Map<String, Long> inMachine = machineFluids.getOrDefault(recipe.key(), Map.of());
            State full = state.reserve(recipe, recipe.runs(), inMachine);
            if (full != null) {
                state = full;
                continue;
            }
            State best = state;
            long low = 0;
            long high = recipe.runs();
            while (high - low > 1) {
                long count = low + (high - low) / 2;
                State attempt = state.reserve(recipe, count, inMachine);
                if (attempt == null) {
                    high = count;
                } else {
                    low = count;
                    best = attempt;
                }
            }
            state = best;
        }
        return state.pulled;
    }

    private static void visit(Recipe recipe, Map<String, Recipe> producers, Set<String> visited, List<Recipe> order) {
        if (!visited.add(recipe.key())) return;
        for (Recipe.Input input : recipe.inputs()) {
            Recipe producer = input.options().isEmpty() ? null : producers.get(input.options().get(0));
            if (producer != null) visit(producer, producers, visited, order);
        }
        order.add(recipe);
    }

    private static final class State {
        final Map<String, Long> held;
        final Map<String, Long> source;
        final Map<String, Long> pulled = new LinkedHashMap<>();
        final List<Tank> tanks;
        /** mB left over in containers already opened, by fluid. */
        final Map<String, Long> opened = new HashMap<>();

        State(Map<String, Long> held, Map<String, Long> source, List<Tank> tanks) {
            this.held = new HashMap<>(held);
            this.source = new HashMap<>(source);
            this.tanks = new ArrayList<>(tanks);
        }

        State copy() {
            State copy = new State(held, source, tanks);
            copy.pulled.putAll(pulled);
            copy.opened.putAll(opened);
            return copy;
        }

        /** The state after reserving inputs for {@code crafts}, or null when something is not there. */
        State reserve(Recipe recipe, long crafts, Map<String, Long> inMachine) {
            State next = copy();
            Map<String, Long> machine = new HashMap<>(inMachine);
            for (Recipe.Input input : recipe.inputs()) {
                long need = input.need(crafts);
                for (String option : input.options()) {
                    need -= take(machine, option, need);
                    long mine = take(next.held, option, need);
                    need -= mine;
                    // A tool stays usable for the next recipe.
                    if (!input.consumed() && mine > 0) next.held.merge(option, mine, Long::sum);
                    long theirs = take(next.source, option, need);
                    need -= theirs;
                    if (theirs > 0) {
                        next.pulled.merge(option, theirs, Long::sum);
                        if (!input.consumed()) next.held.merge(option, theirs, Long::sum);
                    }
                    need -= next.drain(option, need);
                    if (need <= 0) break;
                }
                if (need > 0) return null;
            }
            return next;
        }

        private long drain(String fluid, long need) {
            if (need <= 0) return 0;
            long got = take(opened, fluid, need);
            for (int i = 0; i < tanks.size() && got < need; i++) {
                Tank tank = tanks.get(i);
                if (!tank.fluid().equals(fluid) || tank.count() <= 0 || tank.amount() <= 0) continue;
                long wanted = (need - got + tank.amount() - 1) / tank.amount();
                long used = Math.min(wanted, tank.count());
                tanks.set(i, new Tank(tank.id(), tank.fluid(), tank.amount(), tank.count() - used, tank.onHand(),
                        tank.shared()));
                if (!tank.onHand()) pulled.merge(tank.id(), used, Long::sum);
                long filled = used * tank.amount();
                long take = Math.min(filled, need - got);
                got += take;
                if (filled > take && tank.shared()) opened.merge(fluid, filled - take, Long::sum);
            }
            return got;
        }

        private static long take(Map<String, Long> stock, String id, long need) {
            long amount = Math.min(need, stock.getOrDefault(id, 0L));
            if (amount <= 0) return 0;
            stock.merge(id, -amount, Long::sum);
            return amount;
        }
    }
}
