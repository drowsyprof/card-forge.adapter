package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.StaticData;
import forge.card.CardDb;
import forge.card.CardRules;
import forge.card.CardType;
import forge.card.ColorSet;
import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckFormat;
import forge.deck.DeckSection;
import forge.deck.io.DeckSerializer;
import forge.game.GameFormat;
import forge.item.PaperCard;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The deck editor's messages (protocol: Making and editing decks): card search over Forge's card
 * database, a deck's cards, Forge's legality checks, and saving and deleting the player's own
 * decks in Forge's decks folder (DeckFiles), written by Forge's DeckSerializer as Forge's editor
 * writes them. The shape checks are in DeckFiles, DeckSections and CardQuery.
 */
final class DeckEditing {
    /** Messages that write to the decks folder: never from a guest. */
    static final Set<String> WRITES = Set.of("saveDeck", "deleteDeck", "saveCampaignDeck", "closeAdventure");
    static final Set<String> MESSAGES = Set.of("campaignCards", "getDeck", "checkDeck", "saveDeck", "deleteDeck", "cardPrintings", "tokenPrintings", "importDeck", "exportDeck", "saveCampaignDeck", "closeAdventure");
    /** Messages that wait on something slow (Adventure saving and quitting): answered off the connection's thread. */
    static final Set<String> SLOW = Set.of("closeAdventure");

    /** Forge's deck rules for each kind of deck the editor makes (DeckFiles.FOLDERS). */
    static final Map<String, DeckFormat> DECK_RULES = new LinkedHashMap<>();
    static {
        DECK_RULES.put("constructed", DeckFormat.Constructed);
        DECK_RULES.put("commander", DeckFormat.Commander);
        DECK_RULES.put("brawl", DeckFormat.Brawl);
        DECK_RULES.put("oathbreaker", DeckFormat.Oathbreaker);
        DECK_RULES.put("tinyleaders", DeckFormat.TinyLeaders);
        // A campaign deck (Campaign): Adventure's own deck rules.
        DECK_RULES.put("adventure", DeckFormat.Adventure);
    }
    static final Map<String, String> KIND_NAMES = Map.copyOf(Map.of("constructed", "Constructed", "commander", "Commander", "brawl", "Brawl",
        "oathbreaker", "Oathbreaker", "tinyleaders", "Tiny Leaders", "adventure", "Adventure"));

    private final DeckCatalog catalog;
    private final Path decks;
    /** The player's Adventure saves, or null on a host without them. */
    private final Campaign campaign;
    private List<PaperCard> cards;
    private List<CardQuery.Facts> facts;
    /** Whether each of `cards` is an Alchemy rebalanced card (PaperCard.isRebalanced). */
    private boolean[] rebalanced;
    /** Forge's creature types, lower case, and the words of its type lines (loadCards). */
    private List<String> typeVocabulary;

    DeckEditing(DeckCatalog catalog, Path decks) { this(catalog, decks, null); }

    DeckEditing(DeckCatalog catalog, Path decks, Campaign campaign) {
        this.catalog = catalog;
        this.decks = decks;
        this.campaign = campaign;
    }

    /** Answers one of MESSAGES. Throws IllegalArgumentException with a message for the player. */
    List<JsonObject> handle(String t, JsonObject m) {
        JsonObject reply = switch (t) {
            case "campaignCards" -> campaignCards(str(m, "campaign"));
            case "getDeck" -> m.has("deck") && m.get("deck").isJsonObject()
                ? decklistDeck(m.getAsJsonObject("deck"))
                : getDeck(str(m, "id"));
            case "checkDeck" -> checkWithPrecon(m);
            case "saveDeck" -> save(m);
            case "saveCampaignDeck" -> saveCampaign(m);
            case "closeAdventure" -> closeAdventure();
            case "deleteDeck" -> delete(str(m, "id"));
            case "cardPrintings" -> printings(str(m, "name"));
            case "tokenPrintings" -> tokenPrintings(str(m, "script"));
            case "importDeck" -> importDeck(str(m, "text"), str(m, "kind"));
            case "exportDeck" -> exportDeck(m);
            default -> throw new IllegalArgumentException("Unknown message: " + t);
        };
        if (m.has("ref")) reply.add("ref", m.get("ref"));
        // A write changes the deck list every page shows: the host sends it after this reply
        // (WebHost.deckMessage), as reading every deck again can take longer than a request waits.
        return new ArrayList<>(List.of(reply));
    }

    // ---------- Search ----------

    private synchronized void loadCards() {
        if (cards != null) return;
        List<PaperCard> all = new ArrayList<>(StaticData.instance().getCommonCards().getUniqueCards());
        // Alchemy's rebalanced cards after the rest, so a search that includes them lists the paper cards first.
        Set<String> names = new java.util.HashSet<>();
        for (PaperCard c : all) names.add(c.getName());
        java.util.function.Predicate<PaperCard> isAlchemy = c -> CardQuery.rebalanced(c.getName(), c.isRebalanced(), names::contains);
        all.sort(Comparator.comparing(isAlchemy::test).thenComparing(PaperCard::getName));
        boolean[] reb = new boolean[all.size()];
        for (int i = 0; i < all.size(); i++) reb[i] = isAlchemy.test(all.get(i));
        // Every printing's edition and rarity, by card name, for the query's set: and r: (an app's card search).
        Map<String, Set<String>> sets = new java.util.HashMap<>(), rarities = new java.util.HashMap<>();
        for (PaperCard p : StaticData.instance().getCommonCards().getAllCards()) {
            sets.computeIfAbsent(p.getName(), k -> new java.util.HashSet<>()).add(p.getEdition());
            rarities.computeIfAbsent(p.getName(), k -> new java.util.HashSet<>()).add(p.getRarity().name());
        }
        List<CardQuery.Facts> f = new ArrayList<>(all.size());
        for (PaperCard c : all) {
            CardRules r = c.getRules();
            // Keyword names of every face: "Equip:1" is equip, "Protection from red" stays whole.
            Set<String> kws = new java.util.HashSet<>();
            for (forge.card.ICardFace face : r.getAllFaces()) {
                if (face == null || face.getKeywords() == null) continue;
                for (String k : face.getKeywords()) kws.add(k.split(":", 2)[0].trim().toLowerCase(java.util.Locale.ROOT));
            }
            f.add(new CardQuery.Facts(c.getName(), r.getType().toString(), r.getOracleText() == null ? "" : r.getOracleText(),
                letters(r.getColor()), letters(r.getColorIdentity()), r.getManaCost().getCMC(), group(r.getType()),
                CardQuery.stat(r.getPower()), CardQuery.stat(r.getToughness()), CardQuery.stat(r.getInitialLoyalty()), Set.copyOf(kws),
                Set.copyOf(sets.getOrDefault(c.getName(), Set.of(c.getEdition()))), Set.copyOf(rarities.getOrDefault(c.getName(), Set.of(c.getRarity().name())))));
        }
        // The words of Forge's type lines, for the type search's suggestions: card types, supertypes and subtypes.
        java.util.TreeMap<String, String> words = new java.util.TreeMap<>();
        for (CardQuery.Facts x : f) {
            for (String w : x.typeLine().split("[\\s\u2014/]+")) {
                if (w.length() > 1 && Character.isUpperCase(w.charAt(0))) words.putIfAbsent(w.toLowerCase(java.util.Locale.ROOT), w);
            }
        }
        typeVocabulary = List.copyOf(words.values());
        facts = f;
        rebalanced = reb;
        cards = all;
    }

    // ---------- The card list, for the client's search ----------

    /** The card list served at /cards.json: its bytes as gzip, and its version (an ETag), made once. */
    record CardList(byte[] gzip, String version) { }
    private CardList cardList;

    /**
     * Every card the editor searches, once each, in the order a search lists them: each as the editor shows
     * its default printing (card), with `q`, the rest of the facts the search matches (CardQuery.Facts), `legal`, the
     * format codes and Forge format names whose deck rules or card pool take it, `leads`, the kinds of deck
     * it may lead, and `alchemy` for one of Alchemy's rebalanced cards. Also `editions`, each set's Forge
     * code and Scryfall code, for the query's set:. What Forge says of each card is all here, so the client
     * searches without the host. Made on first use, as gzip; the version changes when the list does.
     */
    synchronized CardList cardList() {
        if (cardList != null) return cardList;
        loadCards();
        java.util.List<GameFormat> pools = new ArrayList<>();
        for (GameFormat g : forge.model.FModel.getFormats().getSanctionedList()) pools.add(g);
        for (DeckFormats.Format f : DeckFormats.ALL) if (f.gameFormat() != null && pools.stream().noneMatch(p -> p.getName().equals(f.gameFormat()))) {
            GameFormat g = forge.model.FModel.getFormats().get(f.gameFormat());
            if (g != null) pools.add(g);
        }
        JsonArray list = new JsonArray();
        for (int i = 0; i < cards.size(); i++) {
            PaperCard c = cards.get(i);
            CardQuery.Facts f = facts.get(i);
            JsonObject o = card(c, f);
            JsonObject q = new JsonObject();
            // The card's type, colors, identity, group and mv are the facts' own (card); these are the rest.
            q.addProperty("text", f.text());
            if (f.power() != null) q.addProperty("power", f.power());
            if (f.toughness() != null) q.addProperty("toughness", f.toughness());
            if (f.loyalty() != null) q.addProperty("loyalty", f.loyalty());
            q.add("keywords", GSON.toJsonTree(f.keywords()));
            q.add("sets", GSON.toJsonTree(f.sets()));
            q.add("rarities", GSON.toJsonTree(f.rarities()));
            o.add("q", q);
            JsonArray legal = new JsonArray(), leads = new JsonArray();
            for (var e : DECK_RULES.entrySet()) {
                if (e.getValue().isLegalCard(c)) legal.add(e.getKey());
                if (e.getValue().isLegalCommander(c.getRules())) leads.add(e.getKey());
            }
            for (GameFormat p : pools) if (p.getFilterRules().test(c)) legal.add(p.getName());
            o.add("legal", legal);
            o.add("leads", leads);
            // The card's facts for the app's own deck rules (CardFacts).
            o.add("f", CardFacts.of(c));
            if (rebalanced[i]) o.addProperty("alchemy", true);
            list.add(o);
        }
        JsonArray editions = new JsonArray();
        for (forge.card.CardEdition e : StaticData.instance().getEditions()) {
            JsonArray x = new JsonArray();
            x.add(e.getCode());
            x.add(e.getScryfallCode() == null ? "" : e.getScryfallCode());
            editions.add(x);
        }
        JsonObject out = new JsonObject();
        out.add("editions", editions);
        out.add("types", GSON.toJsonTree(typeVocabulary));
        out.add("cards", list);
        byte[] bytes = out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            String version = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1").digest(bytes)).substring(0, 16);
            java.io.ByteArrayOutputStream z = new java.io.ByteArrayOutputStream();
            try (var gz = new java.util.zip.GZIPOutputStream(z)) { gz.write(bytes); }
            cardList = new CardList(z.toByteArray(), version);
        } catch (Exception e) { throw new IllegalStateException("Could not make the card list: " + e.getMessage()); }
        return cardList;
    }

    private static final com.google.gson.Gson GSON = new com.google.gson.Gson();

    /** GET /cards.json: the card list (cardList), gzip, kept by the browser until its version (an ETag) changes. */
    void serveCardList(io.netty.channel.ChannelHandlerContext ctx, io.netty.handler.codec.http.FullHttpRequest req) {
        CardList list;
        try { list = cardList(); }
        catch (RuntimeException e) {
            e.printStackTrace();
            HttpServer.respond(ctx, io.netty.handler.codec.http.HttpResponseStatus.INTERNAL_SERVER_ERROR, "text/plain", new byte[0], "no-store");
            return;
        }
        String etag = "\"" + list.version() + "\"";
        io.netty.handler.codec.http.FullHttpResponse r;
        if (etag.equals(req.headers().get(io.netty.handler.codec.http.HttpHeaderNames.IF_NONE_MATCH))) {
            r = new io.netty.handler.codec.http.DefaultFullHttpResponse(io.netty.handler.codec.http.HttpVersion.HTTP_1_1, io.netty.handler.codec.http.HttpResponseStatus.NOT_MODIFIED);
        } else {
            r = new io.netty.handler.codec.http.DefaultFullHttpResponse(io.netty.handler.codec.http.HttpVersion.HTTP_1_1, io.netty.handler.codec.http.HttpResponseStatus.OK, io.netty.buffer.Unpooled.wrappedBuffer(list.gzip()));
            r.headers().set(io.netty.handler.codec.http.HttpHeaderNames.CONTENT_TYPE, "application/json; charset=utf-8");
            r.headers().set(io.netty.handler.codec.http.HttpHeaderNames.CONTENT_ENCODING, "gzip");
            r.headers().set(io.netty.handler.codec.http.HttpHeaderNames.CONTENT_LENGTH, list.gzip().length);
        }
        r.headers().set(io.netty.handler.codec.http.HttpHeaderNames.ETAG, etag);
        r.headers().set(io.netty.handler.codec.http.HttpHeaderNames.CACHE_CONTROL, "no-cache");
        ctx.writeAndFlush(r).addListener(io.netty.channel.ChannelFutureListener.CLOSE);
    }

    /**
     * campaignCards: an Adventure character's collection, for a campaign deck's search: how many of each card
     * it owns (`owned`, by name) and the printing it owns of each (`printings`, as the editor shows a card).
     */
    private JsonObject campaignCards(String id) {
        if (campaign == null) throw new IllegalArgumentException("This host has no Adventure saves.");
        if (id == null) throw new IllegalArgumentException("Which campaign?");
        forge.deck.CardPool collection = campaign.slot(id).collection();
        JsonObject owned = new JsonObject(), printings = new JsonObject();
        for (var e : Campaign.byName(collection).entrySet()) owned.addProperty(e.getKey(), e.getValue());
        for (var e : collection) {
            PaperCard c = e.getKey();
            if (!printings.has(c.getName())) printings.add(c.getName(), card(c, null));
        }
        JsonObject o = new JsonObject();
        o.addProperty("type", "campaignCards");
        o.addProperty("campaign", id);
        o.add("owned", owned);
        o.add("printings", printings);
        return o;
    }

    // ---------- A deck ----------

    /** getDeck: a deck's cards, tags and comment, and the tokens its cards make. */
    private JsonObject getDeck(String id) {
        if (Campaign.key(id) != null) return getCampaignDeck(id);
        DeckCatalog.Entry e = catalog.entries().get(id);
        if (e == null) throw new IllegalArgumentException("Unknown deck: " + id);
        JsonObject o = new JsonObject();
        o.addProperty("type", "deck");
        o.addProperty("id", id);
        o.addProperty("name", e.name());
        o.addProperty("source", e.source());
        String kind = DeckFiles.isMine(id) ? DeckFiles.kindOf(id) : e.format();
        o.addProperty("kind", kind == null ? e.format() : kind);
        o.addProperty("editable", DeckFiles.isMine(id));
        addDeck(o, e.deck(), e.formats());
        return o;
    }

    /**
     * getDeck with `deck`, a decklist ({ name, sections, tags, comment }, sections as checkDeck's):
     * the deck as getDeck answers for a listed deck, with no id and not editable.
     */
    private static JsonObject decklistDeck(JsonObject list) {
        String name = str(list, "name");
        Deck d = build(new Deck(name == null ? "" : name.trim()), DeckSections.parse(list));
        DeckCatalog.setTags(d, list);
        setComment(d, list);
        String kind = DeckCatalog.formatOf(d);
        JsonObject o = new JsonObject();
        o.addProperty("type", "deck");
        o.addProperty("name", d.getName());
        o.addProperty("kind", kind);
        o.addProperty("editable", false);
        addDeck(o, d, List.of(kind));
        return o;
    }

    /** What getDeck says of a deck beyond its name and kind: formats, tags, comment, sections and tokens. */
    private static void addDeck(JsonObject o, Deck d, List<String> deckFormats) {
        // The formats the deck is for: its folder's kind, else its own.
        JsonArray formats = new JsonArray();
        for (String code : deckFormats) formats.add(code);
        o.add("formats", formats);
        // The deck's Forge tags and comment, as its file has them: what they mean is the app's.
        o.add("tags", DeckCatalog.tagsJson(d));
        if (d.getComment() != null) o.addProperty("comment", d.getComment());
        o.add("sections", sectionsJson(d));
        // The tokens its cards make, each with Forge's default printing's picture.
        o.add("tokens", TokenImages.deckTokens(d));
    }

    /** tokenPrintings: every printing of a token, for the deck editor's token art picker. */
    private static JsonObject tokenPrintings(String script) {
        if (script == null || !script.matches("[a-z0-9_]+")) throw new IllegalArgumentException("Not a token: " + script);
        JsonObject o = new JsonObject();
        o.addProperty("type", "tokenPrintings");
        o.addProperty("script", script);
        o.addProperty("name", TokenImages.name(script));
        o.add("printings", TokenImages.printings(script));
        return o;
    }

    /** A deck's Commander, Main and Sideboard sections for the client: each card with its count. */
    static JsonObject sectionsJson(Deck d) {
        JsonObject sections = new JsonObject();
        for (String s : DeckSections.SECTIONS) {
            JsonArray list = new JsonArray();
            CardPool p = d.get(DeckSection.valueOf(s));
            if (p != null) {
                List<Map.Entry<PaperCard, Integer>> rows = new ArrayList<>();
                p.forEach(rows::add);
                rows.sort(Comparator.comparing((Map.Entry<PaperCard, Integer> r) -> r.getKey().getName()).thenComparing(r -> r.getKey().getEdition()).thenComparingInt(r -> r.getKey().getArtIndex()));
                for (var r : rows) {
                    JsonObject c = card(r.getKey(), null);
                    c.addProperty("count", r.getValue());
                    list.add(c);
                }
            }
            sections.add(s, list);
        }
        return sections;
    }

    /** Puts the client's sections into a deck, each card found in Forge's card database. */
    static Deck build(Deck d, List<DeckSections.Line> lines) {
        CardDb db = StaticData.instance().getCommonCards();
        Map<String, CardPool> pools = new LinkedHashMap<>();
        for (String s : DeckSections.SECTIONS) pools.put(s, new CardPool());
        for (DeckSections.Line l : lines) pools.get(l.section()).add(resolve(db, l), l.count());
        for (var p : pools.entrySet()) d.putSection(DeckSection.valueOf(p.getKey()), p.getValue());
        return d;
    }

    /** The printing a client's card line names: its set and art, else its set, else Forge's default printing. */
    static PaperCard resolve(CardDb db, DeckSections.Line l) {
        PaperCard c = l.set() == null ? null : l.art() > 0 ? db.getCard(l.name(), l.set(), l.art()) : db.getCard(l.name(), l.set());
        if (c == null && l.set() != null) c = db.getCard(l.name(), l.set());
        if (c == null) c = db.getCard(l.name());
        if (c == null) throw new IllegalArgumentException("Forge has no card named " + l.name() + ".");
        return c;
    }

    /**
     * Each card line's printing as Scryfall knows it, for the editor's prices: `printings`, by the
     * line's key ("name|set|art"), each `{ name, set, number, count }`,
     * `set` and `number` Scryfall's set code and collector number, left out where Forge has none.
     */
    private void addPrintings(JsonObject o, List<DeckSections.Line> lines) {
        CardDb db = StaticData.instance().getCommonCards();
        JsonObject byKey = new JsonObject();
        for (DeckSections.Line l : lines) {
            JsonObject p = DeckCatalog.scryfallPrinting(resolve(db, l));
            p.addProperty("count", l.count());
            String key = l.name() + "|" + (l.set() == null ? "" : l.set()) + "|" + l.art();
            if (byKey.has(key)) p.addProperty("count", l.count() + byKey.getAsJsonObject(key).get("count").getAsInt());
            byKey.add(key, p);
        }
        o.add("printings", byKey);
    }

    /**
     * Forge's own answer for each format: its deck rules for each kind of deck, then its sanctioned
     * card pools. The app's own formats' checks are the app's.
     */
    private static JsonObject check(Deck d) {
        JsonArray checks = new JsonArray();
        for (var r : DECK_RULES.entrySet()) {
            // Forge's deck rules and card pool, as the menu's format tiles judge decks (DeckCatalog).
            String rules = DeckCatalog.deckRulesProblem(r.getValue(), KIND_NAMES.get(r.getKey()), d);
            JsonObject entry = checkEntry(r.getKey(), KIND_NAMES.get(r.getKey()), "deck", rules);
            entry.add("main", mainSize(r.getValue()));
            checks.add(entry);
        }
        for (GameFormat f : forge.model.FModel.getFormats().getSanctionedList()) {
            checks.add(checkEntry(f.getName(), f.getName(), "cards", f.getDeckConformanceProblem(d)));
        }
        JsonObject o = new JsonObject();
        o.addProperty("type", "deckCheck");
        JsonObject counts = new JsonObject();
        for (String s : DeckSections.SECTIONS) counts.addProperty(s, d.get(DeckSection.valueOf(s)).countAll());
        o.add("counts", counts);
        // The tokens the deck's cards make (TokenImages), for its token art: each with Forge's default picture.
        o.add("tokens", TokenImages.deckTokens(d));
        // The commanders' colour identity, for searching cards that fit it.
        byte id = 0;
        for (PaperCard c : d.get(DeckSection.Commander).toFlatList()) id |= c.getRules().getColorIdentity().getColor();
        if (!d.get(DeckSection.Commander).isEmpty()) o.addProperty("identity", letters(ColorSet.fromMask(id)));
        o.add("checks", checks);
        // The deck's facts (DeckFacts.facts), for the app's own checks.
        o.add("rules", DeckFacts.facts("check", d, DeckCatalog.formatOf(d), null));
        return o;
    }

    /** The main deck's size under Forge's deck rules: { min, max }, max left out when there is none. */
    static JsonObject mainSize(DeckFormat f) {
        JsonObject o = new JsonObject();
        o.addProperty("min", f.getMainRange().getMinimum());
        if (f.getMainRange().getMaximum() != Integer.MAX_VALUE) o.addProperty("max", f.getMainRange().getMaximum());
        return o;
    }

    private static JsonObject checkEntry(String format, String name, String rules, String problem) {
        JsonObject c = new JsonObject();
        c.addProperty("format", format);
        c.addProperty("name", name);
        c.addProperty("rules", rules);
        c.addProperty("legal", problem == null);
        if (problem != null) c.addProperty("problem", problem.trim());
        return c;
    }

    // ---------- Printings and decklists ----------

    /** Every printing Forge has of a card, newest set first. */
    private static JsonObject printings(String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Which card?");
        List<PaperCard> all = new ArrayList<>(StaticData.instance().getCommonCards().getAllCards(name));
        if (all.isEmpty()) throw new IllegalArgumentException("Forge has no card named " + name + ".");
        var editions = StaticData.instance().getEditions();
        all.sort(Comparator.comparing((PaperCard c) -> {
            var e = editions.get(c.getEdition());
            return e == null || e.getDate() == null ? new java.util.Date(0) : e.getDate();
        }).reversed().thenComparing(PaperCard::getEdition).thenComparingInt(PaperCard::getArtIndex));
        JsonArray list = new JsonArray();
        for (PaperCard c : all) {
            JsonObject o = card(c, null);
            var e = editions.get(c.getEdition());
            if (e != null) {
                o.addProperty("setName", e.getName());
                if (e.getDate() != null) o.addProperty("released", new java.text.SimpleDateFormat("yyyy-MM-dd").format(e.getDate()));
            }
            list.add(o);
        }
        JsonObject o = new JsonObject();
        o.addProperty("type", "printings");
        o.addProperty("name", all.get(0).getName());
        o.add("cards", list);
        return o;
    }

    /** A decklist read by Forge's importer (DeckText), as a deck's sections and the lines Forge couldn't use. */
    private static JsonObject importDeck(String text, String kind) {
        DeckFiles.folderOf(kind);
        DeckText.Imported in = DeckText.read(text, !kind.equals("constructed"));
        JsonObject o = new JsonObject();
        o.addProperty("type", "deckImport");
        if (in.name() != null) o.addProperty("name", in.name());
        o.add("sections", sectionsJson(in.deck()));
        JsonArray problems = new JsonArray();
        for (DeckText.Problem p : in.problems()) {
            JsonObject q = new JsonObject();
            q.addProperty("code", p.code());
            q.addProperty("line", p.line());
            if (p.message() != null) q.addProperty("message", p.message());
            problems.add(q);
        }
        o.add("problems", problems);
        return o;
    }

    /** The deck as text, by Forge (DeckText): `printings` keeps each card's set. */
    private static JsonObject exportDeck(JsonObject m) {
        String name = str(m, "name");
        Deck d = build(new Deck(name == null ? "" : name.trim()), DeckSections.parse(m));
        boolean printings = m.has("printings") && m.get("printings").isJsonPrimitive() && m.get("printings").getAsBoolean();
        JsonObject o = new JsonObject();
        o.addProperty("type", "deckExport");
        o.addProperty("text", DeckText.write(d, printings));
        return o;
    }

    // ---------- Save and delete ----------

    private JsonObject save(JsonObject m) {
        String id = str(m, "id"), from = str(m, "from"), name = str(m, "name"), kind = str(m, "kind");
        if (id != null && !DeckFiles.isMine(id)) throw new IllegalArgumentException("Only your own decks can be saved over. Copy this one to edit it.");
        DeckFiles.folderOf(kind);
        List<DeckSections.Line> lines = DeckSections.parse(m);
        Path target = DeckFiles.target(decks, id, kind, name);
        Path old = id == null ? null : DeckFiles.file(decks, id);
        boolean replace = m.has("replace") && m.get("replace").isJsonPrimitive() && m.get("replace").getAsBoolean();
        if (Files.exists(target) && !target.equals(old) && !replace) {
            throw new Refused("There's already a deck named " + name.trim() + ".", "deckExists");
        }
        // Keep what the deck's file has beyond its cards (its comment, tags, AI hints, other sections).
        String base = id != null ? id : from;
        DeckCatalog.Entry e = base == null ? null : catalog.entries().get(base);
        if (base != null && e == null) throw new IllegalArgumentException("Unknown deck: " + base);
        Deck d = e == null ? new Deck(name.trim()) : new Deck(e.deck(), name.trim());
        build(d, lines);
        // tags and comment: the deck's Forge tags and comment, as the app gives them. Left out, the file's stay.
        DeckCatalog.setTags(d, m);
        setComment(d, m);
        try {
            Files.createDirectories(target.getParent());
            DeckSerializer.writeDeck(d, target.toFile());
            if (old != null && !old.equals(target)) Files.deleteIfExists(old);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Couldn't save the deck: " + ex.getMessage());
        }
        catalog.reload();
        JsonObject o = new JsonObject();
        o.addProperty("type", "deckSaved");
        o.addProperty("id", DeckFiles.id(decks, target));
        return o;
    }

    /** comment: the deck's Forge comment, as the app gives it; null or "" clears it. Left out, the file's stays. */
    static void setComment(Deck d, JsonObject m) {
        if (!m.has("comment")) return;
        String c = m.get("comment").isJsonNull() ? null : m.get("comment").getAsString();
        if (c != null && c.length() > 2000) throw new IllegalArgumentException("A deck's comment is at most 2,000 characters.");
        d.setComment(c == null || c.isBlank() ? null : c);
    }

    /**
     * checkDeck: Forge's checks of the deck (check), with its Scryfall printings, and with `lines` the
     * deck as it would be saved with the message's `name`, `tags` and `comment`, line by line
     * (DeckCatalog.deckLines, as `lines`), for the app to judge.
     */
    private JsonObject checkWithPrecon(JsonObject m) {
        List<DeckSections.Line> lines = DeckSections.parse(m);
        Deck d = build(new Deck("check"), lines);
        JsonObject o = check(d);
        addPrintings(o, lines);
        if (m.has("lines") && m.get("lines").isJsonPrimitive() && m.get("lines").getAsBoolean()) {
            String name = str(m, "name");
            d.setName(name == null ? "" : name.trim());
            DeckCatalog.setTags(d, m);
            setComment(d, m);
            o.add("lines", DeckCatalog.deckLines(null, null, d));
        }
        return o;
    }

    private JsonObject delete(String id) {
        Path f = DeckFiles.file(decks, id);
        try { Files.deleteIfExists(f); }
        catch (IOException ex) { throw new IllegalArgumentException("Couldn't delete the deck: " + ex.getMessage()); }
        catalog.reload();
        JsonObject o = new JsonObject();
        o.addProperty("type", "deckDeleted");
        o.addProperty("id", id);
        return o;
    }

    // ---------- Campaign decks ----------

    /**
     * A deck from an Adventure save, for the editor: as getDeck, with `campaign` saying which save and
     * slot, the save's version (for saveCampaignDeck), the character, whether Adventure is open, and
     * how many of each card the character owns.
     */
    private JsonObject getCampaignDeck(String id) {
        if (campaign == null) throw new IllegalArgumentException("This host has no Adventure saves.");
        Campaign.Key k = Campaign.key(id);
        Campaign.Slot s = campaign.slot(k.slot());
        Campaign.DeckRef d = s.decks().stream().filter(x -> x.index() == k.index()).findFirst().orElse(null);
        Deck deck = d != null ? d.deck() : new Deck("Deck " + (k.index() + 1));
        JsonObject o = new JsonObject();
        o.addProperty("type", "deck");
        o.addProperty("id", id);
        o.addProperty("name", deck.getName());
        o.addProperty("source", "Campaign");
        o.addProperty("kind", deck.has(DeckSection.Commander) && !deck.get(DeckSection.Commander).isEmpty() ? "commander" : "adventure");
        o.addProperty("editable", false);
        o.add("sections", sectionsJson(deck));
        o.add("campaign", campaignJson(s, k.index()));
        return o;
    }

    private JsonObject campaignJson(Campaign.Slot s, int index) {
        JsonObject c = new JsonObject();
        c.addProperty("save", s.id());
        c.addProperty("index", index);
        c.addProperty("version", s.version());
        c.addProperty("label", s.label());
        c.addProperty("character", s.character());
        c.addProperty("portrait", Campaign.portraitUrl(s));
        c.addProperty("adventureOpen", campaign.adventureOpen());
        JsonObject owned = new JsonObject();
        Campaign.byName(s.collection()).forEach(owned::addProperty);
        c.add("owned", owned);
        return c;
    }

    /** saveCampaignDeck: the deck in its save's slot (Campaign.saveDeck), then the deck again with the save's new version. */
    private JsonObject saveCampaign(JsonObject m) {
        if (campaign == null) throw new IllegalArgumentException("This host has no Adventure saves.");
        Campaign.Key k = Campaign.key(str(m, "id"));
        if (k == null) throw new IllegalArgumentException("Not a campaign deck.");
        String name = str(m, "name");
        if (name == null || name.isBlank() || name.length() > 100) throw new IllegalArgumentException("Name the deck.");
        long version = m.has("version") && m.get("version").isJsonPrimitive() ? m.get("version").getAsLong() : -1;
        Deck d = build(new Deck(name.trim()), DeckSections.parse(m));
        try { campaign.saveDeck(k.slot(), k.index(), name, d, version); }
        catch (IOException ex) { throw new IllegalArgumentException("Couldn't save the deck in the Adventure save: " + ex.getMessage()); }
        catalog.reload();
        JsonObject o = getCampaignDeck(str(m, "id"));
        o.addProperty("type", "deckSaved");
        return o;
    }

    /** closeAdventure: our Adventure saves its game and quits (Campaign.closeAdventure). */
    private JsonObject closeAdventure() {
        if (campaign == null) throw new IllegalArgumentException("This host has no Adventure saves.");
        campaign.closeAdventure();
        JsonObject o = new JsonObject();
        o.addProperty("type", "adventureClosed");
        return o;
    }

    /** A refusal with its own error code. */
    static final class Refused extends IllegalArgumentException {
        final String code;
        Refused(String message, String code) { super(message); this.code = code; }
    }

    // ---------- Cards ----------

    private static GameFormat poolFormat(String name) {
        for (GameFormat f : forge.model.FModel.getFormats().getSanctionedList()) if (f.getName().equals(name)) return f;
        // A format of DeckFormats' with Forge's card pool outside the sanctioned list (Premodern, Duel Commander, PreDH).
        for (DeckFormats.Format f : DeckFormats.ALL) if (name.equals(f.gameFormat())) return forge.model.FModel.getFormats().get(name);
        return null;
    }

    /** A card for the client: { name, set, art, number, img, type, cost, text, pt, mv, colors, identity, group, rarity }. */
    static JsonObject card(PaperCard c, CardQuery.Facts f) {
        CardRules r = c.getRules();
        JsonObject o = new JsonObject();
        o.addProperty("name", c.getName());
        o.addProperty("set", c.getEdition());
        o.addProperty("art", c.getArtIndex());
        // A printing with a flavor name from its edition (Godzilla Series cards, custom editions).
        if (c.hasFlavorName()) o.addProperty("flavorName", c.getDisplayName());
        if (!forge.item.IPaperCard.NO_COLLECTOR_NUMBER.equals(c.getCollectorNumber())) o.addProperty("number", c.getCollectorNumber());
        // Forge's image key for this printing, for /img (CardImages).
        o.addProperty("img", c.getImageKey(false));
        o.addProperty("type", f != null ? f.typeLine() : r.getType().toString());
        String cost = r.getManaCost().getSimpleString();
        o.addProperty("cost", r.getManaCost().isNoCost() ? "" : cost);
        // For the card's text plate where there's no image (Alchemy's rebalanced cards aren't on Scryfall).
        String text = r.getOracleText();
        if (text != null && !text.isBlank()) o.addProperty("text", text.replace("\\n", "\n"));
        if (r.getPower() != null && r.getToughness() != null && !r.getPower().isEmpty()) o.addProperty("pt", r.getPower() + "/" + r.getToughness());
        else if (r.getInitialLoyalty() != null && !r.getInitialLoyalty().isEmpty()) o.addProperty("pt", r.getInitialLoyalty());
        o.addProperty("mv", r.getManaCost().getCMC());
        o.addProperty("colors", f != null ? f.colors() : letters(r.getColor()));
        o.addProperty("identity", f != null ? f.identity() : letters(r.getColorIdentity()));
        o.addProperty("group", f != null ? f.group() : group(r.getType()));
        o.addProperty("rarity", c.getRarity().name());
        return o;
    }

    /** The card's group in the deck list (an app's deck list), from its types. */
    static String group(CardType t) {
        if (t.isLand() && !t.isCreature()) return "land";
        if (t.isCreature()) return "creature";
        if (t.isPlaneswalker()) return "planeswalker";
        if (t.isBattle()) return "battle";
        if (t.isInstant()) return "instant";
        if (t.isSorcery()) return "sorcery";
        if (t.isArtifact()) return "artifact";
        if (t.isEnchantment()) return "enchantment";
        return "other";
    }

    static String letters(ColorSet cs) {
        StringBuilder b = new StringBuilder();
        if (cs.hasWhite()) b.append('W');
        if (cs.hasBlue()) b.append('U');
        if (cs.hasBlack()) b.append('B');
        if (cs.hasRed()) b.append('R');
        if (cs.hasGreen()) b.append('G');
        return b.toString();
    }

    private static String str(JsonObject m, String key) {
        JsonElement v = m.get(key);
        return v != null && v.isJsonPrimitive() ? v.getAsString() : null;
    }
}
