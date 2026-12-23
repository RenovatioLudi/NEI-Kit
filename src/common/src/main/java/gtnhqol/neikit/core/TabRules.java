package gtnhqol.neikit.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The player's recipe tab order and hidden tabs, by tab id. Hiding wins over ordering. */
public final class TabRules {
    public final Map<String, Integer> order = new LinkedHashMap<>();
    public final Set<String> hidden = new LinkedHashSet<>();

    public TabRules(Collection<String> order, Collection<String> hidden) {
        for (String entry : order) {
            String id = entry.trim();
            if (!id.isEmpty()) this.order.putIfAbsent(id, this.order.size());
        }
        for (String entry : hidden) {
            String id = entry.trim();
            if (!id.isEmpty()) this.hidden.add(id);
        }
    }

    public boolean isEmpty() {
        return order.isEmpty() && hidden.isEmpty();
    }

    /** The ids to show, listed ones first in the chosen order and the rest in their old order. */
    public List<String> apply(List<String> ids) {
        List<String> visible = new ArrayList<>(ids);
        visible.removeIf(hidden::contains);
        visible.sort(Comparator.comparingInt(id -> order.getOrDefault(id, Integer.MAX_VALUE)));
        return visible;
    }
}
