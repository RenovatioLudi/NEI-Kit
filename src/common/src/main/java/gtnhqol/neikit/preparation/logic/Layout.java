package gtnhqol.neikit.preparation.logic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * How the Preparation Area shows its contents while a recipe tree is tracked: stored items grouped by the recipe that
 * needs them, in craft order, with a stack split when two recipes share it. Leftovers follow. Without a tree the slots
 * are shown in order.
 */
public final class Layout {
    public static final int COLUMNS = 9;
    public static final int PAGE = 54;

    private Layout() {
    }

    /**
     * A stored stack.
     *
     * @param fluid the fluid id one item holds, or null
     * @param unit mB per item when {@code fluid} is set
     */
    public record Stored(int source, String id, int count, String fluid, long unit) {}

    /** One input of a recipe over all its crafts: items in pieces, fluids in mB. */
    public record Want(String recipe, List<String> options, long need) {}

    /** Items already taken out that keep counting for their recipe. */
    public record Credit(String recipe, String id, long count) {}

    /**
     * One shown slot. Empty when {@code source} is -1.
     *
     * @param option the ingredient the recipe counts it as
     * @param fluidUse mB of the recipe's fluid these containers cover
     */
    public record Cell(int source, int count, String recipe, String option, long fluidUse) {
        public static final Cell EMPTY = new Cell(-1, 0, null, null, 0);
    }

    private static final class Need {
        final Want want;
        long left;

        Need(Want want) {
            this.want = want;
            left = want.need();
        }
    }

    public static List<List<Cell>> pages(List<Stored> stored, int capacity, List<Want> wants, List<Credit> taken) {
        Map<String, List<Cell>> groups = new LinkedHashMap<>();
        Map<String, List<Need>> byOption = new HashMap<>();
        for (Want want : wants) {
            groups.computeIfAbsent(want.recipe(), key -> new ArrayList<>());
            Need need = new Need(want);
            for (String option : want.options()) byOption.computeIfAbsent(option, key -> new ArrayList<>()).add(need);
        }
        for (Credit credit : taken) {
            long left = credit.count();
            for (Need need : byOption.getOrDefault(credit.id(), List.of())) {
                if (!need.want.recipe().equals(credit.recipe())) continue;
                long used = Math.min(left, need.left);
                need.left -= used;
                left -= used;
            }
        }

        List<Cell> loose = new ArrayList<>();
        for (Stored stack : stored) {
            int count = stack.count();
            if (stack.fluid() != null && stack.unit() > 0) {
                for (Need need : byOption.getOrDefault(stack.fluid(), List.of())) {
                    if (count <= 0 || need.left <= 0) continue;
                    int used = (int) Math.min(count, 1 + (need.left - 1) / stack.unit());
                    long covered = Math.min(need.left, used * stack.unit());
                    need.left -= covered;
                    count -= used;
                    groups.get(need.want.recipe()).add(
                            new Cell(stack.source(), used, need.want.recipe(), stack.fluid(), covered));
                }
            }
            List<Need> matching = byOption.getOrDefault(stack.id(), List.of());
            Map<String, Integer> portions = new LinkedHashMap<>();
            String only = null;
            boolean shared = false;
            for (Need need : matching) {
                String recipe = need.want.recipe();
                if (only == null) only = recipe;
                else if (!only.equals(recipe)) shared = true;
                if (count <= 0 || need.left <= 0) continue;
                int used = (int) Math.min(count, need.left);
                portions.merge(recipe, used, Integer::sum);
                need.left -= used;
                count -= used;
            }
            // Spare items of something only one recipe wants stay with that recipe.
            if (count > 0 && only != null && !shared) {
                portions.merge(only, count, Integer::sum);
                count = 0;
            }
            portions.forEach((recipe, used) ->
                    groups.get(recipe).add(new Cell(stack.source(), used, recipe, stack.id(), 0)));
            if (count > 0) loose.add(new Cell(stack.source(), count, null, null, 0));
        }

        List<Cell> cells = new ArrayList<>();
        groups.values().forEach(cells::addAll);
        cells.addAll(loose);
        while (cells.size() < capacity) cells.add(Cell.EMPTY);
        List<List<Cell>> pages = new ArrayList<>();
        for (int start = 0; start < cells.size() || start == 0; start += PAGE) {
            List<Cell> page = new ArrayList<>(cells.subList(start, Math.min(start + PAGE, cells.size())));
            while (page.size() < PAGE) page.add(Cell.EMPTY);
            pages.add(page);
        }
        return pages;
    }
}
