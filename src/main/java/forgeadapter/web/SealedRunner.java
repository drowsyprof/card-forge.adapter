package forgeadapter.web;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import forge.deck.Deck;
import forge.game.GameType;
import forgeadapter.ForgeRuntime;
import forgeadapter.web.WebHost.Setup;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Sealed games dealt as Forge deals Jumpstart (startSealed), and the blocks the lobby offers for them.
 *
 * <p>Adapter: one of Forge's modes (docs/adapter-protocol.md, Forge's modes).
 */
final class SealedRunner {
    private final Host host;

    SealedRunner(Host host) { this.host = host; }

    /**
     * Starts a Sealed game the way Forge deals Jumpstart: Forge's Sealed generator opens the chosen
     * block's packs, asking the player to choose each packet. Computer players get random packets
     * from their own blocks. Each pool becomes that player's deck.
     */
    private void startSealed(String block, List<String> opponentBlocks, Session from) {
        host.setupAsker().cancel();
        host.onSetupThread(() -> {
            try {
                host.setupAsker().begun();
                host.askThrough(host.setupAsker());
                Deck mine = sealedDeck(block, false);
                if (mine == null) {
                    // Cancelled by the player or by a newer start: nothing to report.
                    if (!host.setupAsker().cancelled()) host.error(from, "Forge dealt no cards for " + block + ".", "setupFailed");
                    return;
                }
                List<Deck> decks = new ArrayList<>(List.of(mine));
                for (String b : opponentBlocks) {
                    Deck d = sealedDeck(b, true);
                    if (d == null) { host.error(from, "Could not deal packets from " + b + ".", "setupFailed"); return; }
                    decks.add(d);
                }
                // You in the first seat, Forge's AI in the others. The deck ids aren't used: the decks are dealt.
                JsonObject seats = new JsonObject();
                seats.addProperty("deck", block);
                com.google.gson.JsonArray opps = new com.google.gson.JsonArray();
                opponentBlocks.forEach(opps::add);
                seats.add("opponents", opps);
                host.replaceGame(SeatPlan.from(seats), decks, new Setup(EnumSet.noneOf(GameType.class), null, false, null, -1, null, null));
            } catch (Exception e) {
                System.err.println("Could not start a Sealed game:");
                e.printStackTrace();
                host.error(from, "Could not start the game: " + e.getMessage(), "setupFailed");
            } finally {
                host.askThrough(null);
            }
        });
    }
    /** One player's deck from Forge's Sealed generator for the named block. */
    private Deck sealedDeck(String block, boolean computer) {
        host.setupAsker().begin(List.of(block), true, computer);
        var generator = new forge.gamemodes.limited.SealedCardPoolGenerator(forge.gamemodes.limited.LimitedPoolType.Block);
        if (generator.isEmpty()) throw new IllegalArgumentException("Forge has no block named " + block);
        forge.deck.CardPool pool = generator.getCardPool(true);
        if (pool == null || pool.isEmpty()) return null;
        List<String> packets = host.setupAsker().packets();
        Deck d = new Deck(packets.isEmpty() ? block : String.join(" + ", packets));
        d.getMain().addAll(pool);
        return d;
    }

    /** Forge's Jumpstart-style blocks: those of the res Forge runs on, an app's additions included. */
    private JsonObject blocksJson() {
        JsonObject m = new JsonObject();
        m.addProperty("type", "blocks");
        com.google.gson.JsonArray forgeBlocks = new com.google.gson.JsonArray();
        for (forge.model.CardBlock b : forge.model.FModel.getBlocks()) {
            String name = b.getName();
            boolean jumpstartLike = b.getCntBoostersSealed() == 2 && b.getMetaSetNames().iterator().hasNext() && name.toLowerCase().matches(".*jump ?start.*");
            if (!jumpstartLike) continue;
            int[] counts = packetCounts(b);
            if (counts[1] < b.getCntBoostersSealed()) continue; // not enough packets Forge can open
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("packs", b.getCntBoostersSealed());
            o.addProperty("packets", counts[1]);
            if (counts[0] > counts[1]) o.addProperty("missingPackets", counts[0] - counts[1]);
            forgeBlocks.add(o);
        }
        m.add("forge", forgeBlocks);
        return m;
    }

    /**
     * [listed, usable] packet counts for a Jumpstart-style block's choose list. Reads UnOpenedMeta's
     * private metaSets list (Forge 2.0.17 (ef8103c8f1) has no getter); if Forge renames it, every packet counts
     * as usable.
     */
    private static int[] packetCounts(forge.model.CardBlock b) {
        int listed = 0, usable = 0;
        for (String meta : b.getMetaSetNames()) {
            Object product = b.getBooster(meta);
            if (!(product instanceof forge.model.UnOpenedMeta)) continue;
            try {
                java.lang.reflect.Field f = forge.model.UnOpenedMeta.class.getDeclaredField("metaSets");
                f.setAccessible(true);
                for (Object ms : (List<?>) f.get(product)) {
                    listed++;
                    if (ms instanceof forge.model.MetaSet m && SetupAsker.usable(m)) usable++;
                }
            } catch (ReflectiveOperationException e) {
                return new int[]{0, b.getCntBoostersSealed()}; // can't tell; assume usable
            }
        }
        return new int[]{listed, usable};
    }

    /** The messages for Sealed games (WebHost.receive, after the host's checks of who may send them). */
    void message(String t, JsonObject m, Session s) {
        switch (t) {
            case "listBlocks" -> s.send(blocksJson());
            case "startSealed" -> {
                if (!host.mayStart(s)) return;
                host.endModeRuns();
                List<String> opps = new ArrayList<>();
                m.getAsJsonArray("opponents").forEach(e -> opps.add(e.getAsString()));
                try { startSealed(m.get("block").getAsString(), opps, s); }
                catch (IllegalArgumentException e) { host.error(s, e.getMessage(), "setupFailed"); }
            }
            default -> throw new IllegalArgumentException("Not a message for SealedRunner: " + t);
        }
    }
}
