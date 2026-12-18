package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.game.GameEntityView;
import forge.game.GameView;
import forge.game.card.CardView;
import forge.game.combat.CombatView;
import forge.game.player.PlayerView;
import forge.game.spellability.StackItemView;
import forge.game.zone.ZoneType;
import forge.util.collect.FCollectionView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Converts Forge's view objects to JSON for one seat, hiding what that seat may not see. */
final class ViewJson {
    private ViewJson() { }

    /**
     * Who is looking. mayView: the cards they may see (AbstractGuiGame.mayView). mayFlip: whether they
     * may see a card's other face (AbstractGuiGame.mayFlip); for a face-down card that is its
     * controller, or a player an effect lets look at it (CardView.canFaceDownBeShownTo).
     * exiledFor: why an exiled card waits in exile (ExileStatus), or null.
     */
    record Viewer(Predicate<CardView> mayView, Predicate<CardView> mayFlip, java.util.function.Function<CardView, String> exiledFor) {
        Viewer(Predicate<CardView> mayView, Predicate<CardView> mayFlip) { this(mayView, mayFlip, c -> null); }
        /** Sees every card and every face-down card's face: a game record's boards. */
        static final Viewer ALL = new Viewer(c -> true, c -> true);
    }

    static JsonObject game(GameView g, Viewer mayView) {
        return game(g, mayView, id -> null);
    }

    /** @param waiting each player's Waiting entry by player id, or null (Forge's AI, or nothing to decide) */
    static JsonObject game(GameView g, Viewer mayView, java.util.function.Function<Integer, JsonObject> waiting) {
        return game(g, mayView, waiting, MatchArt.MAIN);
    }

    /** @param art the pictures of the table the game is at (Table.art) */
    static JsonObject game(GameView g, Viewer mayView, java.util.function.Function<Integer, JsonObject> waiting, MatchArt.Art art) {
        JsonObject o = new JsonObject();
        o.addProperty("turn", g.getTurn());
        o.addProperty("phase", g.getPhase() == null ? null : g.getPhase().name());
        o.addProperty("activePlayer", g.getPlayerTurn() == null ? null : g.getPlayerTurn().getId());
        // Whose turn it is: the active player, and with shared team turns (CR 805.4) their whole team.
        JsonArray activeTeam = new JsonArray();
        if (g.getPlayerTurn() != null && g.getPlayers() != null)
            for (PlayerView p : g.getPlayers()) if (p.sharesTeamWith(g.getPlayerTurn())) activeTeam.add(p.getId());
        o.add("activeTeam", activeTeam);
        o.addProperty("gameOver", g.isGameOver());
        o.addProperty("mulligan", g.isMulligan());
        String background = art.background();
        if (background != null) o.addProperty("background", background);
        if (!art.variants().isEmpty()) {
            JsonArray v = new JsonArray();
            art.variants().forEach(v::add);
            o.add("variants", v);
        }
        if (art.puzzle() != null) o.add("puzzle", art.puzzle().deepCopy());
        JsonArray players = new JsonArray();
        // Every commander in the game, for each player's commander damage taken.
        List<CardView> commanders = new ArrayList<>();
        for (PlayerView p : g.getPlayers()) if (p.getCommanders() != null) commanders.addAll(p.getCommanders());
        for (PlayerView p : g.getPlayers()) {
            JsonObject po = player(p, mayView, commanders, art);
            JsonObject w = waiting.apply(p.getId());
            if (w != null) po.add("waiting", w);
            players.add(po);
        }
        o.add("players", players);
        JsonArray stack = new JsonArray();
        FCollectionView<StackItemView> st = g.getStack();
        if (st != null) for (StackItemView s : st) stack.add(stackItem(s, mayView));
        o.add("stack", stack);
        o.add("combat", combat(g.getCombat()));
        return o;
    }

    /**
     * A mana pool by the letters W, U, B, R, G and C, from the amount of each mana type. PlayerView keys
     * the pool by ManaAtom's types, whose colorless is 1 << 5, not MagicColor.COLORLESS (0).
     */
    static JsonObject mana(java.util.function.ToIntFunction<Byte> amount) {
        JsonObject mana = new JsonObject();
        byte[] types = forge.card.mana.ManaAtom.MANATYPES;
        for (int i = 0; i < types.length; i++) { int n = amount.applyAsInt(types[i]); if (n > 0) mana.addProperty(MANA_LETTERS[i], n); }
        return mana;
    }

    /** The letters of `mana`, in the order of ManaAtom.MANATYPES. */
    private static final String[] MANA_LETTERS = {"W", "U", "B", "R", "G", "C"};

    /** The ManaAtom type of a pool letter (`mana`'s keys), for spending from the pool; null for anything else. */
    static Byte manaType(String letter) {
        for (int i = 0; i < MANA_LETTERS.length; i++) if (MANA_LETTERS[i].equals(letter)) return forge.card.mana.ManaAtom.MANATYPES[i];
        return null;
    }

    static JsonObject player(PlayerView p, Viewer mayView, List<CardView> allCommanders) {
        return player(p, mayView, allCommanders, MatchArt.MAIN);
    }

    static JsonObject player(PlayerView p, Viewer mayView, List<CardView> allCommanders, MatchArt.Art art) {
        JsonObject o = new JsonObject();
        o.addProperty("id", p.getId());
        o.addProperty("name", p.getName());
        o.addProperty("ai", p.isAI());
        o.addProperty("life", p.getLife());
        String avatar = art.avatar(p.getAvatarIndex());
        if (avatar != null) {
            o.addProperty("avatar", avatar);
            o.addProperty("pixelArt", true);
        } else if ((avatar = art.avatar(p.getName())) != null) {
            o.addProperty("avatar", avatar);
            if (art.pixelArt(p.getName())) o.addProperty("pixelArt", true);
        }
        // Max hand size; absent when unlimited (Reliquary Tower, Spellbook...).
        if (!p.hasUnlimitedHandSize()) o.addProperty("maxHand", p.getMaxHandSize());
        o.addProperty("priority", holdsPriority(p.getHasPriority(), p.getHasLost()));
        o.addProperty("lost", p.getHasLost());
        // Counters on the player, by name (Poison, Energy, Experience...).
        var playerCounters = p.getCounters();
        if (playerCounters != null && !playerCounters.isEmpty()) {
            JsonObject co = new JsonObject();
            for (var type : playerCounters.elementSet()) co.addProperty(type.getName(), playerCounters.count(type));
            o.add("counters", co);
        }
        JsonObject counts = new JsonObject();
        JsonObject zones = new JsonObject();
        for (ZoneType z : new ZoneType[]{ZoneType.Hand, ZoneType.Library, ZoneType.Battlefield, ZoneType.Graveyard, ZoneType.Exile, ZoneType.Command}) {
            counts.addProperty(z.name(), p.getZoneSize(z));
            JsonArray cards = new JsonArray();
            if (z == ZoneType.Library) {
                // Only the top card, and only when this seat may see it (Realmwalker, Future Sight).
                for (CardView c : LibraryTop.shown(p.getCards(z), mayView.mayView())) cards.add(card(c, mayView));
                zones.add(z.name(), cards);
                continue;
            }
            FCollectionView<CardView> cs = p.getCards(z);
            List<CardView> own = p.getCommanders();
            if (cs != null) for (CardView c : cs) {
                JsonObject co = card(c, mayView);
                // What a command zone card is, so the client can lay out planes, schemes and avatars.
                if (z == ZoneType.Command) {
                    String piece = piece(c, own != null && own.contains(c));
                    co.addProperty("piece", piece);
                }
                cards.add(co);
            }
            zones.add(z.name(), cards);
        }
        // Archenemy's and Planechase's own decks: only how many cards are left (they're face down).
        int schemes = p.getZoneSize(ZoneType.SchemeDeck), planes = p.getZoneSize(ZoneType.PlanarDeck);
        if (schemes > 0) counts.addProperty(ZoneType.SchemeDeck.name(), schemes);
        if (planes > 0) counts.addProperty(ZoneType.PlanarDeck.name(), planes);
        // Archenemy (not the Rumble, where everyone schemes): the player with the scheme deck.
        if (schemes > 0 && art.variants().contains("archenemy")) o.addProperty("archenemy", true);
        o.add("counts", counts);
        o.add("zones", zones);
        o.add("mana", mana(p::getMana));
        // Who this player's opponents are; anyone else in the game is a teammate.
        JsonArray opps = new JsonArray();
        if (p.getOpponents() != null) for (PlayerView x : p.getOpponents()) opps.add(x.getId());
        o.add("opponents", opps);
        // Commander games: this player's commanders, times each was cast (for commander tax), and
        // commander damage this player has taken, by commander card id.
        List<CardView> mine = p.getCommanders();
        if (mine != null && !mine.isEmpty()) {
            JsonArray ids = new JsonArray();
            JsonObject casts = new JsonObject();
            for (CardView c : mine) { ids.add(c.getId()); casts.addProperty(String.valueOf(c.getId()), p.getCommanderCast(c)); }
            o.add("commanders", ids);
            o.add("commanderCasts", casts);
        }
        JsonObject taken = new JsonObject();
        for (CardView c : allCommanders) { int n = p.getCommanderDamage(c); if (n > 0) taken.addProperty(String.valueOf(c.getId()), n); }
        if (taken.size() > 0) o.add("commanderDamage", taken);
        return o;
    }

    /** A command zone card's kind (adapter-protocol.md, Card), from Forge's view of it. */
    static String piece(CardView c, boolean commander) {
        CardView.CardStateView s = c.getCurrentState();
        var t = s == null ? null : s.getType();
        // Player.createPlanechaseEffects names its planar die effect "Planar Dice".
        boolean planarDie = c.isImmutable() && "Planar Dice".equals(s == null ? null : s.getName());
        return piece(commander, planarDie, c.isEmblem(), c.isImmutable(),
            t != null && t.isPlane(), t != null && t.isPhenomenon(), t != null && t.isScheme(),
            t != null && t.hasSupertype(forge.card.CardType.Supertype.Ongoing), t != null && t.isVanguard(), t != null && t.isDungeon());
    }


    static String piece(boolean commander, boolean planarDie, boolean emblem, boolean effect, boolean plane, boolean phenomenon,
                        boolean scheme, boolean ongoing, boolean vanguard, boolean dungeon) {
        if (commander) return "commander";
        if (planarDie) return "planarDie";
        if (emblem) return "emblem";
        if (plane) return "plane";
        if (phenomenon) return "phenomenon";
        if (scheme) return ongoing ? "ongoingScheme" : "scheme";
        if (vanguard) return "avatar";
        if (dungeon) return "dungeon";
        if (effect) return "effect";
        return "card";
    }

    /**
     * Whether a player holds priority, as the client shows it. Forge's PhaseHandler sets each
     * PlayerView's HasPriority only for players still in the game (game.getPlayers()), so a player
     * who lost while holding priority keeps the flag for the rest of the game (Forge 2.0.17 (ef8103c8f1)), and
     * "Waiting for" named them. A player who has lost never holds priority.
     */
    static boolean holdsPriority(boolean hasPriority, boolean lost) {
        return hasPriority && !lost;
    }

    /** The Oracle name to send beside a card's name: only when it differs (a flavor name), else null. */
    static String oracleNameIfFlavored(String name, String oracleName) {
        return oracleName == null || oracleName.isEmpty() || oracleName.equals(name) ? null : oracleName;
    }

    static JsonObject card(CardView c, Viewer mayView) {
        JsonObject o = new JsonObject();
        o.addProperty("id", c.getId());
        boolean visible = mayView.mayView().test(c);
        o.addProperty("hidden", !visible);
        o.addProperty("tapped", c.isTapped());
        if (c.getController() != null) o.addProperty("controller", c.getController().getId());
        if (c.getOwner() != null) o.addProperty("owner", c.getOwner().getId());
        if (c.getZone() != null) o.addProperty("zone", c.getZone().name());
        if (c.getAttachedTo() != null) o.addProperty("attachedTo", c.getAttachedTo().getId());
        // Why it waits in exile (suspend, foretold...): public, so sent for a face-down card too.
        if (c.getZone() == ZoneType.Exile) {
            String why = mayView.exiledFor().apply(c);
            if (why != null) o.addProperty("exiledFor", why);
        }
        if (!visible) return o;
        CardView.CardStateView s = c.getCurrentState();
        face(o, c, s);
        if (s.isCreature()) {
            o.addProperty("damage", c.getDamage());
            o.addProperty("sick", c.isSick());
        }
        // Counters by name (+1/+1, loyalty, charge...).
        var counters = c.getCounters();
        if (counters != null && !counters.isEmpty()) {
            JsonObject co = new JsonObject();
            for (var type : counters.elementSet()) co.addProperty(type.getName(), counters.count(type));
            o.add("counters", co);
        }
        if (c.isFaceDown()) {
            o.addProperty("faceDown", true);
            // The face a face-down card hides, for a seat that may look at it: Forge's own client
            // lets that player flip the card in its detail panel. Forge keeps it as the alternate state.
            CardView.CardStateView hidden = c.getAlternateState();
            if (hidden != null && mayView.mayFlip().test(c)) {
                JsonObject f = new JsonObject();
                face(f, c, hidden);
                o.add("face", f);
            }
        }
        if (c.isToken()) o.addProperty("token", true);
        return o;
    }

    /** One face's fields: name, cost, type, text, set, image, power and toughness, keywords. */
    private static void face(JsonObject o, CardView c, CardView.CardStateView s) {
        // A flavor-named printing (a Godzilla Series card, or one from a custom edition) is named by
        // its flavor name; its Oracle name is the real card's (CardStateView.getOracleName).
        o.addProperty("name", s.getName());
        String oracleName = oracleNameIfFlavored(s.getName(), s.getOracleName());
        if (oracleName != null) o.addProperty("oracleName", oracleName);
        o.addProperty("cost", s.getManaCost() == null ? "" : s.getManaCost().toString());
        o.addProperty("type", s.getType() == null ? "" : s.getType().toString());
        o.addProperty("text", c.getText(s, null));
        o.addProperty("set", s.getSetCode());
        if (s.getRarity() != null) o.addProperty("rarity", s.getRarity().name());
        String img = s.getImageKey();
        if (img != null && !img.isEmpty()) o.addProperty("img", img); // for GET /img
        if (s.isCreature()) {
            o.addProperty("power", s.getPower());
            o.addProperty("toughness", s.getToughness());
            // Printed P/T, so the client can show raised or lowered stats. Tokens have none.
            try {
                forge.item.PaperCard printed = forge.StaticData.instance().getCommonCards().getCard(oracleName != null ? oracleName : s.getName());
                if (printed != null && !c.isToken()) {
                    o.addProperty("basePower", printed.getRules().getIntPower());
                    o.addProperty("baseToughness", printed.getRules().getIntToughness());
                }
            } catch (RuntimeException e) { /* unknown card: no base stats */ }
        }
        // Keywords with Forge's reminder text, for the reminder panels beside the hovered card.
        var kws = s.getKeywords();
        if (kws != null && !kws.isEmpty()) {
            JsonArray ka = new JsonArray();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (var k : kws) {
                String title = k.title();
                if (title == null || title.isBlank() || !seen.add(title)) continue;
                JsonObject ko = new JsonObject();
                ko.addProperty("name", title);
                String r = k.reminderText();
                if (r != null && !r.isBlank()) ko.addProperty("reminder", r);
                ka.add(ko);
            }
            if (!ka.isEmpty()) o.add("keywords", ka);
        }
    }

    /** What a stack item is, from StackItemView.isAbility and isTrigger: a spell, or an activated or triggered ability. */
    static String stackKind(boolean ability, boolean trigger) {
        return trigger ? "triggered" : ability ? "activated" : "spell";
    }

    static JsonObject stackItem(StackItemView s, Viewer mayView) {
        JsonObject o = new JsonObject();
        o.addProperty("id", s.getId());
        o.addProperty("text", s.getText());
        o.addProperty("kind", stackKind(s.isAbility(), s.isTrigger()));
        // Forge's auto-yield key (SpellAbility.yieldKey): the `autoYield` action takes it. Abilities only,
        // as Forge yields to nothing else (PlayerControllerHuman.skipsPromptForStackOrPhase).
        if (s.isAbility() && s.getKey() != null) o.addProperty("yieldKey", s.getKey());
        if (s.getSourceCard() != null) o.add("source", card(s.getSourceCard(), mayView));
        if (s.getActivatingPlayer() != null) o.addProperty("controller", s.getActivatingPlayer().getId());
        JsonArray targets = new JsonArray();
        if (s.getTargetCards() != null) for (CardView c : s.getTargetCards()) targets.add("card:" + c.getId());
        if (s.getTargetPlayers() != null) for (PlayerView p : s.getTargetPlayers()) targets.add("player:" + p.getId());
        o.add("targets", targets);
        return o;
    }

    static JsonObject combat(CombatView cv) {
        JsonObject o = new JsonObject();
        JsonArray attackers = new JsonArray();
        if (cv != null) for (CardView a : cv.getAttackers()) {
            JsonObject x = new JsonObject();
            x.addProperty("card", a.getId());
            GameEntityView d = cv.getDefender(a);
            if (d != null) x.addProperty("defender", entityRef(d));
            // Forge's GameView.updateCombat fills getBlockers only once the attacker is blocked, which
            // happens when blocks are declared; while the defender is still choosing, the blockers
            // are only in getPlannedBlockers. It fills that one with the band's blockers either way.
            JsonArray blockers = new JsonArray();
            if (cv.getPlannedBlockers(a) != null) for (CardView b : cv.getPlannedBlockers(a)) blockers.add(b.getId());
            x.add("blockers", blockers);
            attackers.add(x);
        }
        o.add("attackers", attackers);
        return o;
    }

    static String entityRef(Object e) {
        if (e instanceof CardView c) return "card:" + c.getId();
        if (e instanceof PlayerView p) return "player:" + p.getId();
        if (e instanceof StackItemView s) return "stack:" + s.getId();
        return null;
    }

    static JsonObject selection(forge.gamemodes.match.Selection sel) {
        JsonObject o = new JsonObject();
        JsonArray targets = new JsonArray(), chosen = new JsonArray(), actionable = new JsonArray();
        if (sel != null) {
            for (Object t : sel.targets()) { String r = entityRef(t); if (r != null) targets.add(r); }
            for (CardView c : sel.cards()) targets.add("card:" + c.getId());
            for (Object t : sel.chosen()) { String r = entityRef(t); if (r != null) chosen.add(r); }
            for (CardView c : sel.actionable()) actionable.add(c.getId());
            o.addProperty("min", sel.min());
            o.addProperty("max", sel.max());
        }
        o.add("targets", targets);
        o.add("chosen", chosen);
        o.add("actionable", actionable);
        return o;
    }

    /** The last 80 game log entries, oldest first. */
    static JsonArray log(GameView g) {
        JsonArray arr = new JsonArray();
        if (g.getGameLog() == null) return arr;
        java.util.List<forge.game.GameLogEntry> entries = g.getGameLog().getLogEntries(null);
        int n = Math.min(80, entries.size());
        for (int i = n - 1; i >= 0; i--) arr.add(entries.get(i).message());
        return arr;
    }
}
