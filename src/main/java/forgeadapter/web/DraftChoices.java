package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.card.CardEdition;
import forge.gamemodes.limited.CustomLimited;
import forge.gamemodes.limited.ThemedChaosDraft;
import forge.model.CardBlock;
import forge.model.FModel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Stack;

/**
 * What a table draft's lobby can choose for each pool (the draftChoices message), read from the
 * same lists Forge's BoosterDraft.generateProduct offers: the blocks and sets with booster drafts
 * (Conspiracy's left out, as Forge's network draft leaves them out), Forge's Fantasy blocks, its
 * cubes and custom drafts, and its chaos themes. Each block comes with its shape (DraftPlan.Block),
 * so the lobby offers the packs Forge would offer and the host can answer Forge's questions.
 */
final class DraftChoices {
    private DraftChoices() { }

    static JsonObject message() {
        JsonObject m = new JsonObject();
        m.addProperty("type", "draftChoices");
        m.add("blocks", blocks(FModel.getBlocks()));
        m.add("fantasy", blocks(FModel.getFantasyBlocks()));
        m.add("cubes", cubes());
        JsonArray themes = new JsonArray();
        List<ThemedChaosDraft> ts = new ArrayList<>();
        for (ThemedChaosDraft t : FModel.getThemedChaosDrafts()) ts.add(t);
        java.util.Collections.sort(ts); // Forge's order for its list
        for (ThemedChaosDraft t : ts) {
            JsonObject o = new JsonObject();
            o.addProperty("name", t.getLabel());
            o.addProperty("tag", t.getTag());
            themes.add(o);
        }
        m.add("chaos", themes);
        m.addProperty("lastCube", FModel.getPreferences().getPref(forge.localinstance.properties.ForgePreferences.FPref.LAST_IMPORTED_CUBE_ID));
        return m;
    }

    /** The blocks Forge's Block (or Fantasy block) question lists, each with its sets and packs. */
    private static JsonArray blocks(Iterable<CardBlock> storage) {
        JsonArray out = new JsonArray();
        for (CardBlock b : storage) {
            if (b.getCntBoostersDraft() <= 0 || b.getName().contains("Conspiracy")) continue;
            DraftPlan.Block shape = shape(b);
            if (shape.sets().isEmpty()) continue; // Forge refuses it: no set combinations
            JsonObject o = new JsonObject();
            o.addProperty("name", b.getName());
            o.addProperty("packs", shape.packs());
            JsonArray sets = new JsonArray();
            for (String code : shape.sets()) {
                JsonObject s = new JsonObject();
                s.addProperty("code", code);
                CardEdition e = FModel.getMagicDb().getEditions().get(code);
                if (e != null) {
                    s.addProperty("name", e.getName());
                    s.addProperty("icon", e.getScryfallCode());
                    String pack = PackImages.forSet(code);
                    if (pack != null) s.addProperty("pack", pack);
                } else s.addProperty("name", code); // a meta set (a block's special booster)
                sets.add(s);
            }
            o.add("sets", sets);
            if (shape.combos() != null) {
                JsonArray c = new JsonArray();
                for (String combo : shape.combos()) c.add(combo);
                o.add("combos", c);
            }
            // For grouping and order: the block's newest set's date, its first set's kind, icon and pack.
            List<CardEdition> eds = b.getSets();
            if (!eds.isEmpty()) {
                CardEdition first = eds.get(0);
                CardEdition newest = eds.stream().max(Comparator.comparing(CardEdition::getDate)).orElse(first);
                o.addProperty("date", new java.text.SimpleDateFormat("yyyy-MM-dd").format(newest.getDate()));
                o.addProperty("kind", first.getType().name()); // CardEdition.Type's code, not its display name
                o.addProperty("icon", first.getScryfallCode());
                String pack = PackImages.forSet(first.getCode());
                if (pack != null) o.addProperty("pack", pack);
                if (eds.size() == 1 && first.getDraftOptions() != null && first.getDraftOptions().getDoublePick() != null) {
                    o.addProperty("setPicks", first.getDraftOptions().getDoublePick().name());
                }
            }
            out.add(o);
        }
        return out;
    }

    /** The block Forge's question would offer by this name, or null. */
    static DraftPlan.Block block(String pool, String name) {
        Iterable<CardBlock> storage = "FantasyBlock".equals(pool) ? FModel.getFantasyBlocks() : FModel.getBlocks();
        for (CardBlock b : storage) {
            if (b.getName().equals(name) && b.getCntBoostersDraft() > 0 && !b.getName().contains("Conspiracy")) return shape(b);
        }
        return null;
    }

    /** A block's sets in the order Forge offers them for packs (generateProduct's stack), its packs, its combinations. */
    private static DraftPlan.Block shape(CardBlock block) {
        List<CardEdition> cardSets = block.getSets();
        Stack<String> sets = new Stack<>();
        for (int k = cardSets.size() - 1; k >= 0; k--) sets.add(cardSets.get(k).getCode());
        for (String code : block.getMetaSetNames()) if (block.getMetaSet(code).isDraftable()) sets.push(code);
        int n = block.getCntBoostersDraft();
        List<String> combos = n == 3 && sets.size() > 1 && sets.size() < 4 ? combos(sets) : null;
        return new DraftPlan.Block(block.getName(), List.copyOf(sets), n, combos);
    }

    /**
     * Forge's own set combinations (BoosterDraft.getSetCombos, private static; read by reflection).
     * If Forge renames it, null: the lobby then offers each pack's set, which Forge only asks for
     * when it doesn't offer combinations, so a draft of such a block fails to start with a message.
     */
    @SuppressWarnings("unchecked")
    private static List<String> combos(List<String> sets) {
        try {
            var m = forge.gamemodes.limited.BoosterDraft.class.getDeclaredMethod("getSetCombos", List.class);
            m.setAccessible(true);
            return List.copyOf((List<String>) m.invoke(null, sets));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Forge's cubes and custom drafts (BoosterDraft.loadCustomDrafts, private static; read by
     * reflection), sorted by name as Forge lists them. Empty if Forge renames it.
     */
    @SuppressWarnings("unchecked")
    private static JsonArray cubes() {
        JsonArray out = new JsonArray();
        try {
            var m = forge.gamemodes.limited.BoosterDraft.class.getDeclaredMethod("loadCustomDrafts");
            m.setAccessible(true);
            List<CustomLimited> drafts = new ArrayList<>((List<CustomLimited>) m.invoke(null));
            drafts.sort(Comparator.comparing(CustomLimited::getName));
            for (CustomLimited c : drafts) {
                JsonObject o = new JsonObject();
                o.addProperty("name", c.getName());
                o.addProperty("packs", c.getNumPacks());
                if (c.getNumPlayers() > 0) o.addProperty("players", c.getNumPlayers());
                if (c.isSingleton()) o.addProperty("singleton", true);
                out.add(o);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            System.err.println("Could not list Forge's custom drafts: " + e);
        }
        return out;
    }
}
