package gtnhqol.neikit.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Turns a tracked recipe chain into gather and craft steps. NEI supplies the craft counts and the missing base
 * materials, so the numbers match its crafting tree. This class adds each step's status and the order of work.
 */
public final class PlanBuilder {
    private PlanBuilder() {}

    /**
     * @param recipes the chain's recipes in NEI's craft order
     * @param missing base materials still to collect, in the order NEI lists them
     * @param stock ingredient id to amount the player carries
     * @param staged ingredient id to amount in the Preparation Area
     */
    public static Plan build(List<Recipe> recipes, Map<String, Long> missing, Map<String, Long> stock,
            Map<String, Long> staged, Function<String, String> names, Predicate<String> isFluid) {
        List<Plan.Step> steps = new ArrayList<>();
        for (Map.Entry<String, Long> entry : missing.entrySet()) {
            if (entry.getValue() <= 0) continue;
            String id = entry.getKey();
            Plan.Product item = new Plan.Product(id, names.apply(id), entry.getValue(), isFluid.test(id), false);
            steps.add(new Plan.Step(Plan.Status.GATHER, 0, null, "", List.of(item), List.of()));
        }
        boolean materialsReady = steps.isEmpty();

        List<Recipe> active = recipes.stream().filter(recipe -> recipe.runs() > 0 && !recipe.outputs().isEmpty()).toList();
        if (materialsReady && active.isEmpty()) return Plan.COMPLETE;

        Map<String, String> producers = new HashMap<>();
        for (Recipe recipe : active) {
            for (Recipe.Output output : recipe.outputs()) producers.putIfAbsent(output.id(), recipe.key());
        }
        // What a step hands back is there for a later step only once the first one has run. A worn tool that comes
        // back as itself is no new item.
        Map<String, String> returners = new HashMap<>();
        for (Recipe recipe : active) {
            for (Recipe.Input input : recipe.inputs()) {
                if (input.returns() != null && !input.options().contains(input.returns())) {
                    returners.putIfAbsent(input.returns(), recipe.key());
                }
            }
        }

        Map<String, Long> held = new HashMap<>(stock);
        Map<String, Long> prepared = new HashMap<>(staged);
        Map<String, Plan.Step> crafts = new LinkedHashMap<>();
        Map<String, Set<String>> dependencies = new HashMap<>();
        List<Map.Entry<String, String>> handedBack = new ArrayList<>();
        boolean workbench = true;
        for (Recipe recipe : active) {
            boolean waiting = false;
            boolean usesStaged = false;
            List<Demand> demands = new ArrayList<>();
            for (Recipe.Input input : recipe.inputs()) {
                long need = input.need(recipe.runs());
                if (need <= 0) continue;
                long fromHeld = take(held, input.options(), need, input.consumed());
                long fromStaged = take(prepared, input.options(), need - fromHeld, input.consumed());
                long shortfall = need - fromHeld - fromStaged;
                if (fromStaged > 0) usesStaged = true;
                if (shortfall > 0) {
                    waiting = true;
                    String producer = first(producers, input.options(), recipe.key());
                    String returner = first(returners, input.options(), recipe.key());
                    if (producer != null) {
                        dependencies.computeIfAbsent(recipe.key(), key -> new LinkedHashSet<>()).add(producer);
                    } else if (returner != null) {
                        handedBack.add(Map.entry(recipe.key(), returner));
                    }
                }
                demands.add(new Demand(Set.copyOf(input.options()), need, shortfall, fromStaged));
            }
            List<Plan.Product> products = new ArrayList<>();
            for (Recipe.Output output : recipe.outputs()) {
                Plan.Product product = new Plan.Product(output.id(), names.apply(output.id()),
                        output.perCraft() * recipe.runs(), isFluid.test(output.id()), output.chanced());
                // The recipe's own result leads; byproducts follow.
                if (recipe.key().startsWith(output.id() + '\n')) products.add(0, product);
                else products.add(product);
            }
            Plan.Status status = waiting ? Plan.Status.WAITING : usesStaged ? Plan.Status.STAGED : Plan.Status.READY;
            crafts.put(recipe.key(),
                    new Plan.Step(status, recipe.runs(), recipe.category(), recipe.title(), products, demands, recipe.key()));
            workbench &= recipe.workbench();
        }
        // Added last, and not where the returning step needs this one first: the two would wait for each other.
        for (Map.Entry<String, String> wait : handedBack) {
            if (!dependsOn(dependencies, wait.getValue(), wait.getKey(), new HashSet<>())) {
                dependencies.computeIfAbsent(wait.getKey(), key -> new LinkedHashSet<>()).add(wait.getValue());
            }
        }
        List<Plan.Step> blocked = order(steps, crafts, dependencies);
        return Plan.active(steps, blocked, materialsReady && blocked.isEmpty() && workbench);
    }

    /** The first other recipe that the map names for one of the options. */
    private static String first(Map<String, String> recipes, List<String> options, String own) {
        for (String option : options) {
            String key = recipes.get(option);
            if (key != null && !key.equals(own)) return key;
        }
        return null;
    }

    private static boolean dependsOn(Map<String, Set<String>> dependencies, String recipe, String other,
            Set<String> seen) {
        for (String next : dependencies.getOrDefault(recipe, Set.of())) {
            if (next.equals(other) || seen.add(next) && dependsOn(dependencies, next, other, seen)) return true;
        }
        return false;
    }

    /** Takes up to {@code need} from the stock. Tools are reserved too, so two steps don't share one. */
    private static long take(Map<String, Long> stock, List<String> options, long need, boolean consumed) {
        long taken = 0;
        for (String option : options) {
            if (taken >= need) break;
            long amount = Math.min(need - taken, stock.getOrDefault(option, 0L));
            if (amount <= 0) continue;
            taken += amount;
            if (consumed) stock.merge(option, -amount, Long::sum);
        }
        return taken;
    }

    /** Appends craft steps after what they depend on (stable Kahn sort) and returns the ones stuck in a loop. */
    static List<Plan.Step> order(List<Plan.Step> steps, Map<String, Plan.Step> crafts,
            Map<String, Set<String>> dependencies) {
        Map<String, Integer> pending = new LinkedHashMap<>();
        Map<String, List<String>> dependents = new HashMap<>();
        for (String recipe : crafts.keySet()) {
            int count = 0;
            for (String dependency : dependencies.getOrDefault(recipe, Set.of())) {
                if (crafts.containsKey(dependency)) {
                    dependents.computeIfAbsent(dependency, key -> new ArrayList<>()).add(recipe);
                    count++;
                }
            }
            pending.put(recipe, count);
        }
        Deque<String> available = new ArrayDeque<>();
        pending.forEach((recipe, count) -> {
            if (count == 0) available.addLast(recipe);
        });
        while (!available.isEmpty()) {
            String recipe = available.removeFirst();
            steps.add(crafts.get(recipe));
            pending.remove(recipe);
            for (String dependent : dependents.getOrDefault(recipe, List.of())) {
                if (pending.merge(dependent, -1, Integer::sum) == 0) available.addLast(dependent);
            }
        }
        return pending.keySet().stream().map(crafts::get).toList();
    }
}
