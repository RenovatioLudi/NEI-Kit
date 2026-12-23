package gtnhqol.neikit.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Which machines the client asks the server about, and when. At most {@link #BATCH} positions go out every
 * {@link #INTERVAL} ticks, oldest first, with those a waiting material pull needs ahead of the rest.
 *
 * @param <P> block position
 * @param <D> what the server reports for a machine
 */
public final class ProbeSchedule<P, D> {
    public static final int BATCH = 12;
    public static final int INTERVAL = 10;
    private static final int FRESH_TICKS = 50;

    /** A machine in view. {@code identity} changes when the block at the position is replaced. */
    public record Candidate<P>(P pos, Object identity, boolean wanted) {}

    public record Request<P>(int sequence, List<P> positions) {}

    private final Map<P, Entry<D>> entries = new HashMap<>();
    private int sequence;
    private int nextSend;
    private int tick;
    private int freshness = FRESH_TICKS;
    private boolean pulling;
    private int pullStarted;
    private boolean awaiting;

    public void clear() {
        entries.clear();
    }

    public void tick() {
        tick++;
    }

    /** Stores an answer. Returns true when the machine's contents changed. */
    public boolean reply(int replySequence, P pos, D data) {
        Entry<D> entry = entries.get(pos);
        if (entry == null || entry.sequence != replySequence) return false;
        boolean changed = !Objects.equals(entry.data, data);
        entry.data = data;
        entry.answered = entry.sent;
        entry.received = tick;
        return changed;
    }

    /** Fresh data for a machine, or null. While pulling, only answers asked for after the pull count. */
    public D data(P pos, Object identity, boolean forPull) {
        Entry<D> entry = entries.get(pos);
        if (entry == null || entry.identity != identity || tick - entry.received > freshness) return null;
        return forPull && entry.priority ? null : entry.data;
    }

    /** True while a material pull still waits for answers. */
    public boolean awaiting() {
        return awaiting;
    }

    /** Records what is in view and returns the next request to send, or null. */
    public Request<P> poll(List<Candidate<P>> candidates, boolean pullPending) {
        if (pullPending && !pulling) pullStarted = tick;
        pulling = pullPending;
        awaiting = false;
        for (Candidate<P> candidate : candidates) {
            Entry<D> entry = entries.get(candidate.pos());
            if (entry == null || entry.identity != candidate.identity()) {
                entry = new Entry<>(candidate.identity());
                entries.put(candidate.pos(), entry);
            }
            entry.seen = tick;
            entry.priority = pullPending && candidate.wanted() && entry.answered < pullStarted;
            awaiting |= entry.priority;
        }
        entries.values().removeIf(entry -> tick - entry.seen > 20);
        int batches = (entries.size() + BATCH - 1) / BATCH;
        freshness = Math.max(FRESH_TICKS, (batches + 1) * INTERVAL);
        awaiting &= tick - pullStarted < freshness;
        if (tick < nextSend) return null;

        List<Map.Entry<P, Entry<D>>> eligible = new ArrayList<>();
        for (Map.Entry<P, Entry<D>> candidate : entries.entrySet()) {
            Entry<D> entry = candidate.getValue();
            int delay = entry.data == null && entry.received >= entry.sent ? FRESH_TICKS : INTERVAL * 2;
            if (entry.seen == tick && (entry.priority && entry.sent < pullStarted || tick - entry.sent >= delay)) {
                eligible.add(candidate);
            }
        }
        if (eligible.isEmpty()) return null;
        eligible.sort((a, b) -> {
            int priority = Boolean.compare(b.getValue().priority, a.getValue().priority);
            return priority != 0 ? priority : Integer.compare(a.getValue().sent, b.getValue().sent);
        });
        nextSend = tick + INTERVAL;
        int next = ++sequence;
        List<P> positions = new ArrayList<>();
        for (int i = 0; i < eligible.size() && i < BATCH; i++) {
            Entry<D> entry = eligible.get(i).getValue();
            entry.sent = tick;
            entry.sequence = next;
            positions.add(eligible.get(i).getKey());
        }
        return new Request<>(next, positions);
    }

    private static final class Entry<D> {
        final Object identity;
        int sequence;
        int seen;
        int sent = -100;
        int answered = -101;
        int received = -101;
        boolean priority;
        D data;

        Entry(Object identity) {
            this.identity = identity;
        }
    }
}
