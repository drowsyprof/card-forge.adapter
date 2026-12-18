package forgeadapter.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * A table draft's setup as the lobby chose it (startTableDraft's `setup`: `product`, `packs`,
 * `picks`, `pickSeconds`, `graceSeconds`), and the answers it gives Forge's own setup questions
 * (BoosterDraft.generateProduct) in the order Forge asks them, so the draft starts without asking
 * the page. Forge still asks, and decides what each answer means; the host only answers.
 *
 * <p>No Forge objects: what the answers depend on (a block's sets, its packs, Forge's list of set
 * combinations) comes in as plain values.
 */
record DraftPlan(String product, List<String> packs, String picks, Integer pickSeconds, Integer graceSeconds) {
    /** Forge's DraftOptions.DoublePick names a lobby may ask for; null (or "SET") keeps the set's own rule. */
    static final List<String> PICKS = List.of("NEVER", "FIRST_PICK", "ALWAYS");

    /** The plan in a startTableDraft message's `setup`. Throws IllegalArgumentException for a value the host can't use. */
    static DraftPlan of(JsonObject m) {
        String product = text(m, "product");
        List<String> packs = new ArrayList<>();
        if (m.has("packs") && m.get("packs").isJsonArray()) {
            for (JsonElement e : m.getAsJsonArray("packs")) {
                if (!e.isJsonPrimitive()) throw new IllegalArgumentException("Each pack is a set's code.");
                packs.add(e.getAsString().trim());
            }
        }
        String picks = text(m, "picks");
        if ("SET".equals(picks)) picks = null;
        if (picks != null && !PICKS.contains(picks)) throw new IllegalArgumentException("Unknown cards-from-each-pack rule: " + picks);
        return new DraftPlan(product, List.copyOf(packs), picks, seconds(m, "pickSeconds"), seconds(m, "graceSeconds"));
    }

    private static String text(JsonObject m, String k) {
        if (!m.has(k) || !m.get(k).isJsonPrimitive()) return null;
        String s = m.get(k).getAsString().trim();
        return s.isEmpty() ? null : s;
    }

    /** A number of seconds, 0 to an hour; null when not given. */
    private static Integer seconds(JsonObject m, String k) {
        if (!m.has(k) || m.get(k).isJsonNull()) return null;
        try {
            int n = m.get(k).getAsInt();
            if (n < 0) throw new IllegalArgumentException("Seconds can't be negative.");
            return Math.min(n, 3600);
        } catch (NumberFormatException | UnsupportedOperationException | IllegalStateException e) {
            throw new IllegalArgumentException(k + " is a number of seconds.");
        }
    }

    /**
     * A block's shape, as Forge's Block question sees it: its sets in the order Forge offers them
     * for packs (generateProduct's stack), how many packs each player opens, and Forge's set
     * combinations when it offers those (three packs from two or three sets), else null: then
     * Forge asks for each pack's set in turn.
     */
    record Block(String name, List<String> sets, int packs, List<String> combos) { }

    /**
     * Forge's questions answered, in the order it asks them, for a pool type (LimitedPoolType's
     * name). A block or Fantasy block: its name, then the packs (a combination, or each pack's set)
     * when it has more than one set; missing packs are Forge's first combination, or its first set
     * for every pack. A cube, a chaos theme: its name. An imported cube: its id. Every card: none.
     */
    List<String> answers(String pool, Block block) {
        switch (pool) {
            case "Full" -> { return List.of(); }
            case "Block", "FantasyBlock" -> {
                if (block == null) throw new IllegalArgumentException("Forge has no block or set named " + product + ".");
                List<String> out = new ArrayList<>(List.of(block.name()));
                if (block.sets().size() <= 1) return out;
                List<String> p = packs.isEmpty() ? defaultPacks(block) : packs;
                if (p.size() != block.packs()) throw new IllegalArgumentException(block.name() + " opens " + block.packs() + " packs, not " + p.size() + ".");
                for (String code : p) if (!block.sets().contains(code)) throw new IllegalArgumentException(block.name() + " has no set " + code + ".");
                if (block.combos() != null) {
                    String combo = String.join("/", p);
                    if (!block.combos().contains(combo)) throw new IllegalArgumentException("Forge doesn't offer " + combo + " for " + block.name() + ".");
                    out.add(combo);
                } else out.addAll(p);
                return out;
            }
            case "Custom", "Chaos", "Import" -> {
                if (product == null) throw new IllegalArgumentException("Choose what to draft first.");
                return List.of(product);
            }
            default -> throw new IllegalArgumentException("Unknown pool: " + pool);
        }
    }

    /** The packs Forge would list first: its first combination, else its first set for every pack. */
    static List<String> defaultPacks(Block b) {
        if (b.combos() != null && !b.combos().isEmpty()) return List.of(b.combos().get(0).split("/"));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < b.packs(); i++) out.add(b.sets().get(0));
        return out;
    }
}
