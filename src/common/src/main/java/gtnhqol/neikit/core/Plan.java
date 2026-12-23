package gtnhqol.neikit.core;

import java.util.List;

/** What the HUD, the LAN page and the machine markers show. Transient fields stay out of the LAN JSON. */
public final class Plan {
    public enum State { NO_TREE, SNAPSHOT_OFF, EMPTY, ACTIVE, COMPLETE }

    public enum Status {
        GATHER, READY, STAGED, WAITING;

        public boolean ready() {
            return this == READY || this == STAGED;
        }
    }

    public static final Plan NO_TREE = new Plan(State.NO_TREE);
    public static final Plan SNAPSHOT_OFF = new Plan(State.SNAPSHOT_OFF);
    public static final Plan EMPTY = new Plan(State.EMPTY);
    public static final Plan COMPLETE = new Plan(State.COMPLETE);

    public final State state;
    public final boolean workbenchReady;
    public final List<Step> steps;
    public final List<Step> blocked;

    private Plan(State state) {
        this(state, false, List.of(), List.of());
    }

    private Plan(State state, boolean workbenchReady, List<Step> steps, List<Step> blocked) {
        this.state = state;
        this.workbenchReady = workbenchReady;
        this.steps = List.copyOf(steps);
        this.blocked = List.copyOf(blocked);
    }

    public static Plan active(List<Step> steps, List<Step> blocked, boolean workbenchReady) {
        return new Plan(State.ACTIVE, workbenchReady, steps, blocked);
    }

    public static final class Step {
        public final Status status;
        public final long crafts;
        public final String handler;
        /** GregTech circuit settings; always empty until the GregTech pass. */
        public final String circuitSuffix = "";
        public final List<Product> items;
        /** Recipe category, null for gather steps. */
        public final transient String category;
        public final transient List<Demand> demands;
        /** The recipe's key, null for gather steps. */
        public final transient String recipe;

        public Step(Status status, long crafts, String category, String handler, List<Product> items, List<Demand> demands) {
            this(status, crafts, category, handler, items, demands, null);
        }

        public Step(Status status, long crafts, String category, String handler, List<Product> items, List<Demand> demands,
                String recipe) {
            this.status = status;
            this.crafts = crafts;
            this.category = category;
            this.handler = handler;
            this.items = List.copyOf(items);
            this.demands = List.copyOf(demands);
            this.recipe = recipe;
        }
    }

    public static final class Product {
        public final String name;
        public final long amount;
        public final boolean fluid;
        public final boolean approximate;
        /** NEI ingredient id; the client turns it into an icon. */
        public final transient String id;

        public Product(String id, String name, long amount, boolean fluid, boolean approximate) {
            this.id = id;
            this.name = name;
            this.amount = amount;
            this.fluid = fluid;
            this.approximate = approximate;
        }
    }
}
