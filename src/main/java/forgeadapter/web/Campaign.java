package forgeadapter.web;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.item.PaperCard;
import forge.localinstance.properties.ForgeConstants;
import forgeadapter.campaign.AdventureSaveFile;
import forgeadapter.campaign.AvatarAtlas;
import forgeadapter.campaign.Ownership;
import forgeadapter.campaign.SaveData;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The player's Adventure saves (Forge's campaign), read and written outside Adventure: each save's
 * character, collection and decks, so an app can play a campaign deck in any game and edit it
 * as Adventure's own deck editor does (docs/adapter-protocol.md, Campaign decks). A save's id is its world and file ("Shandalar/1_save_slot"); a deck's is
 * "campaign:" + the save's id + "/" + its slot. The file format is in forgeadapter.campaign.
 *
 * <p>Writing a save Adventure has open would be undone by Adventure's next save, so a save is only
 * written while no Adventure of ours runs (AdventureOpen) and only if the file
 * hasn't changed since the deck was opened. Each write keeps a backup of the save beside it.
 * Depends on AdventurePlayer.load and save's keys (Forge 2.0.17 (ef8103c8f1)): see AdventureSaveFile and SaveData.
 */
final class Campaign {
    static final String PREFIX = "campaign:";
    private static final int BACKUPS = 5;

    record DeckRef(int index, String name, Deck deck) { }

    /** One save: its character (race and avatar index pick the portrait) and its non-empty decks. */
    record Slot(String id, Path file, String label, String character, int race, boolean female, int avatar,
                long version, int selected, int deckCount, List<DeckRef> decks, CardPool collection) {
        String deckId(int index) { return PREFIX + id + "/" + index; }
    }

    private final Path root;
    private Map<String, Slot> slots;
    private String signature;

    Campaign(Path root) { this.root = root; }

    /** Forge's Adventure saves, or the folder FORGE_ADAPTER_ADVENTURE_SAVES names (a copy, for testing a host without touching the real saves). */
    static Campaign forge() {
        String other = System.getenv("FORGE_ADAPTER_ADVENTURE_SAVES");
        return new Campaign(Path.of(other != null && !other.isBlank() ? other : ForgeConstants.USER_ADVENTURE_DIR));
    }

    // ---------- Reading ----------

    /** Every save in every world, read again when a save file has changed. */
    synchronized Map<String, Slot> slots() {
        List<Path> files = files();
        StringBuilder sig = new StringBuilder();
        for (Path f : files) {
            try { sig.append(f).append('@').append(Files.getLastModifiedTime(f).toMillis()).append(';'); }
            catch (IOException e) { /* gone */ }
        }
        if (slots != null && sig.toString().equals(signature)) return slots;
        Map<String, Slot> out = new LinkedHashMap<>();
        for (Path f : files) {
            try { Slot s = read(f); out.put(s.id(), s); }
            catch (IOException | RuntimeException e) { System.err.println("Couldn't read the Adventure save " + f + ": " + e); }
        }
        slots = out;
        signature = sig.toString();
        return out;
    }

    Slot slot(String id) {
        Slot s = slots().get(id);
        if (s == null) throw new IllegalArgumentException("There's no Adventure save " + id + ".");
        return s;
    }

    /** The save and slot of a campaign deck id, or null when it isn't one. */
    record Key(String slot, int index) { }

    static Key key(String deckId) {
        if (deckId == null || !deckId.startsWith(PREFIX)) return null;
        String rest = deckId.substring(PREFIX.length());
        int slash = rest.lastIndexOf('/');
        if (slash < 0) return null;
        try { return new Key(rest.substring(0, slash), Integer.parseInt(rest.substring(slash + 1))); }
        catch (NumberFormatException e) { return null; }
    }

    DeckRef deck(String deckId) {
        Key k = key(deckId);
        if (k == null) throw new IllegalArgumentException("Not a campaign deck: " + deckId);
        for (DeckRef d : slot(k.slot()).decks()) if (d.index() == k.index()) return d;
        throw new IllegalArgumentException("That campaign deck is empty or gone.");
    }

    private List<Path> files() {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(root)) return out;
        try (var worlds = Files.list(root)) {
            for (Path w : worlds.filter(Files::isDirectory).sorted().toList()) {
                try (var saves = Files.list(w)) {
                    out.addAll(saves.filter(p -> p.getFileName().toString().endsWith(".sav") && Files.isRegularFile(p)).sorted(Comparator.comparing(Campaign::order)).toList());
                }
            }
        } catch (IOException e) {
            System.err.println("Couldn't list the Adventure saves: " + e);
        }
        return out;
    }

    /** Numbered slots first, then the quick and auto saves. */
    private static String order(Path p) {
        String n = p.getFileName().toString();
        if (n.startsWith("quick_save")) return "~1";
        if (n.startsWith("auto_save")) return "~2";
        return String.format("%05d", slotNumber(n));
    }

    private static int slotNumber(String fileName) {
        try { return Integer.parseInt(fileName.substring(0, fileName.indexOf('_'))); }
        catch (RuntimeException e) { return 99999; }
    }

    private static String slotLabel(String fileName) {
        if (fileName.startsWith("quick_save")) return "Quick save";
        if (fileName.startsWith("auto_save")) return "Auto save";
        int n = slotNumber(fileName);
        return n == 99999 ? fileName.replaceFirst("\\.sav$", "") : "Slot " + n;
    }

    private Slot read(Path f) throws IOException {
        AdventureSaveFile save = AdventureSaveFile.read(f);
        SaveData p = save.player();
        String world = f.getParent().getFileName().toString();
        String stem = f.getFileName().toString().replaceFirst("\\.sav$", "");
        String name = nonNull(p.getString("name"), "Adventurer");
        String header = Ownership.label(save.header().name());
        // Adventure names a save after its character first: leave that out, the character is shown already.
        if (header.startsWith(name + " · ")) header = header.substring(name.length() + 3);
        else if (header.equals(name)) header = "";
        String label = slotLabel(f.getFileName().toString()) + (header.isEmpty() ? "" : " · " + header);
        int count = deckCount(p);
        List<DeckRef> decks = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Deck d = deck(p, i);
            if (d != null && !d.getMain().isEmpty()) decks.add(new DeckRef(i, d.getName(), d));
        }
        return new Slot(world + "/" + stem, f, label, name, nonNull(p.getInt("heroRace"), 0), Boolean.TRUE.equals(p.getBool("isFemale")),
            nonNull(p.getInt("avatarIndex"), 0), Files.getLastModifiedTime(f).toMillis(), nonNull(p.getInt("selectedDeckIndex"), 0),
            count, decks, pool(p.getStrings("cards")));
    }

    /** How many deck slots the save has: deckCount, or for older saves the slots with a name. */
    private static int deckCount(SaveData p) {
        Integer n = p.getInt("deckCount");
        if (n != null) return n;
        int i = 0;
        while (p.containsKey("deck_name_" + i)) i++;
        return i;
    }

    private static Deck deck(SaveData p, int i) {
        String name = p.getString("deck_name_" + i);
        if (name == null) return null;
        Deck d = new Deck(name.isBlank() ? "Deck " + (i + 1) : name);
        d.getMain().addAll(pool(p.getStrings("deck_" + i)));
        CardPool side = pool(p.getStrings("sideBoardCards_" + i));
        if (!side.isEmpty()) d.getOrCreate(DeckSection.Sideboard).addAll(side);
        CardPool cmd = pool(p.getStrings("commanderCards_" + i));
        if (!cmd.isEmpty()) d.getOrCreate(DeckSection.Commander).addAll(cmd);
        return d;
    }

    private static CardPool pool(String[] lines) {
        if (lines == null) return new CardPool();
        List<String> l = new ArrayList<>();
        for (String s : lines) if (s != null && !s.isBlank()) l.add(s);
        return CardPool.fromCardList(l);
    }

    /** How many of each card, by name, the collection has. */
    static Map<String, Integer> byName(CardPool pool) {
        Map<String, Integer> out = new HashMap<>();
        for (var e : pool) out.merge(e.getKey().getName(), e.getValue(), Integer::sum);
        return out;
    }

    private static <T> T nonNull(T v, T otherwise) { return v == null ? otherwise : v; }

    // ---------- Adventure open ----------

    /** Whether an Adventure the adapter started is running (AdventureOpen). */
    boolean adventureOpen() { return forgeadapter.campaign.AdventureOpen.isOpen(root); }

    /**
     * Has the Adventure the adapter started save its game and quit (its /adventure/save-and-quit), then waits
     * until it has gone, so a save can be written without Adventure undoing it. Nothing to do when
     * Adventure isn't running. Refuses with Adventure's reason (adventureBusy during a duel).
     */
    void closeAdventure() {
        if (!adventureOpen()) return;
        int port = forgeadapter.campaign.AdventureOpen.port(root);
        if (port == 0) throw new DeckEditing.Refused("Adventure is open, but it can't be asked to close. Close it yourself, then save.", "adventureUnreachable");
        com.google.gson.JsonObject answer;
        try {
            var http = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(5)).build();
            var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + "/adventure/save-and-quit"))
                .timeout(java.time.Duration.ofSeconds(90)).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build();
            answer = JsonParser.parseString(http.send(req, java.net.http.HttpResponse.BodyHandlers.ofString()).body()).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            throw new DeckEditing.Refused("Adventure didn't answer. Close it yourself, then save.", "adventureUnreachable");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DeckEditing.Refused("Stopped waiting for Adventure.", "adventureUnreachable");
        }
        if (!answer.has("ok") || !answer.get("ok").getAsBoolean()) {
            String code = answer.has("code") ? answer.get("code").getAsString() : "adventureUnreachable";
            String message = answer.has("message") ? answer.get("message").getAsString() : "Adventure didn't close.";
            throw new DeckEditing.Refused(message, code);
        }
        // Adventure quits once it has answered: wait for its process to end.
        for (int i = 0; i < 300 && adventureOpen(); i++) {
            try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        if (adventureOpen()) throw new DeckEditing.Refused("Adventure saved but is still closing. Try again in a moment.", "adventureOpen");
        synchronized (this) { slots = null; }
    }

    // ---------- Writing ----------

    /**
     * Saves deck slot `index` of a save with these cards, if the character owns them: each card at
     * most as many times as the collection has it (by name, across the deck's sections), basic lands
     * freely, those beyond the owned ones added to the collection as unsellable, as Adventure's
     * editor does. Each card is put in the deck as a printing the collection has. Returns the save's
     * new version.
     */
    synchronized long saveDeck(String slotId, int index, String name, Deck wanted, long version) throws IOException {
        if (adventureOpen()) throw new DeckEditing.Refused("Adventure is open. Close it to change its decks here; its next save would undo the change.", "adventureOpen");
        Slot s = slot(slotId);
        if (Files.getLastModifiedTime(s.file()).toMillis() != version) {
            throw new DeckEditing.Refused("The save changed since you opened this deck. Open the deck again.", "saveChanged");
        }
        if (index < 0 || index >= s.deckCount()) throw new IllegalArgumentException("The save has no deck slot " + (index + 1) + ".");
        AdventureSaveFile save = AdventureSaveFile.read(s.file());
        SaveData p = save.player();
        CardPool owned = pool(p.getStrings("cards"));

        Map<String, Integer> want = new HashMap<>();
        Set<String> basics = new HashSet<>();
        for (var sec : wanted) for (var e : sec.getValue()) {
            want.merge(e.getKey().getName(), e.getValue(), Integer::sum);
            if (e.getKey().getRules().getType().isBasicLand()) basics.add(e.getKey().getName());
        }
        Ownership.Result r = Ownership.check(byName(owned), want, basics);
        if (!r.ok()) throw new DeckEditing.Refused("The deck has cards the character doesn't own. " + String.join("; ", r.problems()) + ".", "notOwned");

        CardPool left = new CardPool();
        left.addAll(owned);
        CardPool added = new CardPool();
        Map<DeckSection, CardPool> out = new LinkedHashMap<>();
        for (DeckSection sec : List.of(DeckSection.Commander, DeckSection.Main, DeckSection.Sideboard)) {
            CardPool want2 = wanted.get(sec), got = new CardPool();
            if (want2 != null) for (var e : want2) take(left, added, e.getKey(), e.getValue(), got);
            out.put(sec, got);
        }
        if (!added.isEmpty()) {
            owned.addAll(added);
            p.putStrings("cards", lines(owned));
        }
        String deckName = name == null || name.isBlank() ? "Deck " + (index + 1) : name.trim();
        p.putString("deck_name_" + index, deckName);
        p.putStrings("deck_" + index, lines(out.get(DeckSection.Main)));
        p.putStrings("sideBoardCards_" + index, lines(out.get(DeckSection.Sideboard)));
        if (!out.get(DeckSection.Commander).isEmpty() || p.containsKey("commanderCards_" + index)) p.putStrings("commanderCards_" + index, lines(out.get(DeckSection.Commander)));
        // The deck Adventure has selected is also saved on its own (AdventurePlayer.save's "deckName" and the rest).
        if (s.selected() == index) {
            p.putString("deckName", deckName);
            p.putStrings("deckCards", lines(out.get(DeckSection.Main)));
            p.putStrings("sideBoardCards", lines(out.get(DeckSection.Sideboard)));
            if (!out.get(DeckSection.Commander).isEmpty() || p.containsKey("commanderCards")) p.putStrings("commanderCards", lines(out.get(DeckSection.Commander)));
        }
        backup(s.file());
        save.write(s.file());
        synchronized (this) { slots = null; }
        return Files.getLastModifiedTime(s.file()).toMillis();
    }

    /** Takes n of a card from the owned ones left: that printing first, then any printing of it, then (a basic land) a new unsellable copy. */
    private static void take(CardPool left, CardPool added, PaperCard card, int n, CardPool into) {
        int exact = Math.min(left.count(card), n);
        if (exact > 0) { left.remove(card, exact); into.add(card, exact); n -= exact; }
        if (n > 0) {
            List<Map.Entry<PaperCard, Integer>> same = new ArrayList<>();
            for (var e : left) if (e.getKey().getName().equals(card.getName())) same.add(Map.entry(e.getKey(), e.getValue()));
            for (var e : same) {
                int k = Math.min(e.getValue(), n);
                if (k <= 0) continue;
                left.remove(e.getKey(), k);
                into.add(e.getKey(), k);
                n -= k;
            }
        }
        if (n > 0) {
            PaperCard free = card.getNoSellVersion();
            added.add(free, n);
            into.add(free, n);
        }
    }

    private static String[] lines(CardPool p) { return p.toCardList("\n").split("\n"); }

    /** A copy of the save beside it before it is written; the newest few are kept. */
    private static void backup(Path file) throws IOException {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        String base = file.getFileName().toString();
        Files.copy(file, file.resolveSibling(base + ".forge-adapter-" + stamp + ".bak"), StandardCopyOption.REPLACE_EXISTING);
        try (var all = Files.list(file.getParent())) {
            List<Path> old = all.filter(x -> x.getFileName().toString().startsWith(base + ".forge-adapter-") && x.getFileName().toString().endsWith(".bak"))
                .sorted(Comparator.comparing(Path::toString).reversed()).toList();
            for (int i = BACKUPS; i < old.size(); i++) Files.deleteIfExists(old.get(i));
        }
    }

    // ---------- Portraits ----------

    private AvatarAtlas atlas;
    private BufferedImage sheet;
    private JsonObject heroes;
    private final Map<String, byte[]> portraits = new HashMap<>();

    /** The character's portrait as Adventure draws it (HeroListData.getAvatar): a PNG at the sprite's own size, or null. */
    synchronized byte[] portrait(String slotId) {
        Slot s = slot(slotId);
        String key = s.race() + "/" + s.female() + "/" + s.avatar();
        if (portraits.containsKey(key)) return portraits.get(key);
        byte[] png = null;
        try {
            Path common = Path.of(ForgeConstants.ADVENTURE_COMMON_DIR);
            if (atlas == null) {
                atlas = AvatarAtlas.parse(Files.readString(common.resolve("sprites/heroes/avatar.atlas"), StandardCharsets.UTF_8));
                sheet = ImageIO.read(common.resolve("sprites/heroes/avatar.png").toFile());
                heroes = JsonParser.parseString(Files.readString(common.resolve("world/heroes.json"), StandardCharsets.UTF_8)).getAsJsonObject();
            }
            var list = heroes.getAsJsonArray("heroes");
            if (s.race() >= 0 && s.race() < list.size()) {
                JsonObject h = list.get(s.race()).getAsJsonObject();
                AvatarAtlas.Region r = atlas.pick(h.get(s.female() ? "femaleAvatar" : "maleAvatar").getAsString(), s.avatar());
                if (r != null) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    ImageIO.write(sheet.getSubimage(r.x(), r.y(), r.width(), r.height()), "png", b);
                    png = b.toByteArray();
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("Couldn't draw the Adventure portrait: " + e);
        }
        portraits.put(key, png);
        return png;
    }

    static String portraitUrl(Slot s) {
        return "/campaign/portrait?save=" + java.net.URLEncoder.encode(s.id(), StandardCharsets.UTF_8) + "&v=" + s.race() + "-" + (s.female() ? "f" : "m") + "-" + s.avatar();
    }
}
