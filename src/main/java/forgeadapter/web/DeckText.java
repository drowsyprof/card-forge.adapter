package forgeadapter.web;

import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckImportController;
import forge.deck.DeckRecognizer;
import forge.deck.DeckSection;
import forge.gui.interfaces.ICheckBox;
import forge.gui.interfaces.IComboBox;

import java.util.ArrayList;
import java.util.List;

/**
 * Decklists as text, read and written by Forge: its deck importer (DeckImportController, the
 * desktop editor's Import dialog, with its date filter off and no format constraint) and its text
 * export (Deck.generateTextExport, the editor's Copy to clipboard). The variant with printings
 * writes each card as "4 Lightning Bolt (M11) 149", MTG Arena's form, which Forge's importer reads
 * back to the same printing (DeckRecognizer's card, set and collector number request). Forge's
 * .dck card lines ("Lightning Bolt|M11|[149]") are not used: its importer doesn't read them.
 */
final class DeckText {
    private DeckText() { }

    static final int MAX_TEXT = 100_000;

    /** A line of the decklist that Forge didn't put in the deck, or put somewhere else: its code and Forge's text. */
    record Problem(String code, String line, String message) { }

    record Imported(Deck deck, String name, List<Problem> problems) { }

    /**
     * The code the client gets for one of Forge's token types (DeckRecognizer.TokenType), or null
     * for a token that isn't a problem: a card that went in, a section heading, a comment.
     * No Forge objects: takes the type's name.
     */
    static String problemCode(String tokenType) {
        return switch (tokenType) {
            case "UNKNOWN_CARD" -> "unknownCard";
            case "UNSUPPORTED_CARD" -> "unsupportedCard";
            case "UNSUPPORTED_DECK_SECTION" -> "unsupportedSection";
            case "CARD_FROM_NOT_ALLOWED_SET", "CARD_FROM_INVALID_SET" -> "notAllowed";
            case "LIMITED_CARD" -> "limited";
            case "WARNING_MESSAGE" -> "warning";
            case "UNKNOWN_TEXT" -> "unknownText";
            default -> null;
        };
    }

    /** Reads a decklist with Forge's importer, allowing the sections of the kind of deck (with Commander as Forge finds it). */
    static Imported read(String text, boolean commanders) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Paste a decklist first.");
        if (text.length() > MAX_TEXT) throw new IllegalArgumentException("That decklist is too long.");
        DeckImportController c = new DeckImportController(new Box(), new Combo<>(), new Combo<>(), false);
        List<DeckSection> sections = new ArrayList<>(List.of(DeckSection.Main, DeckSection.Sideboard));
        if (commanders) sections.add(DeckSection.Commander);
        c.setAllowedSections(sections);
        // Lines in Windows' form would keep their \r in Forge's card names.
        String lines = text.replace("\r\n", "\n").replace('\r', '\n');
        List<DeckRecognizer.Token> tokens = c.parseInput(lines);
        List<Problem> problems = new ArrayList<>();
        for (DeckRecognizer.Token t : tokens) {
            String code = problemCode(t.getType().name());
            if (code == null) continue;
            String status = c.getTokenStatusMessage(t);
            problems.add(new Problem(code, c.getTokenMessage(t), status == null || status.isBlank() ? null : status));
        }
        Deck d = c.accept();
        String name = d == null || d.getName() == null || d.getName().isBlank() ? null : d.getName();
        return new Imported(d == null ? new Deck() : d, name, problems);
    }

    /** The deck as text: Forge's own export, or with each card's printing. */
    static String write(Deck d, boolean printings) {
        if (!printings) return d.generateTextExport();
        String nl = System.lineSeparator();
        StringBuilder b = new StringBuilder();
        if (d.getName() != null && !d.getName().isBlank()) b.append("Deck: ").append(d.getName()).append(nl).append(nl);
        for (DeckSection s : DeckSection.values()) {
            CardPool p = d.get(s);
            if (p == null || p.isEmpty()) continue;
            b.append(s).append(':').append(nl);
            List<java.util.Map.Entry<forge.item.PaperCard, Integer>> rows = new ArrayList<>();
            p.forEach(rows::add);
            rows.sort(java.util.Map.Entry.comparingByKey());
            for (var r : rows) b.append(line(r.getValue(), r.getKey().getName(), r.getKey().getEdition(), r.getKey().getCollectorNumber())).append(nl);
            b.append(nl);
        }
        return b.toString();
    }

    /** One card line with its printing: "4 Lightning Bolt (M11) 149", without the number when Forge has none. No Forge objects. */
    static String line(int count, String name, String set, String number) {
        StringBuilder b = new StringBuilder().append(count).append(' ').append(name);
        if (set != null && !set.isBlank()) {
            b.append(" (").append(set).append(')');
            if (number != null && !number.isBlank() && !number.equals(forge.item.IPaperCard.NO_COLLECTOR_NUMBER)) b.append(' ').append(number);
        }
        return b.toString();
    }

    /** The importer's date filter: off. */
    private static final class Box implements ICheckBox {
        public boolean isSelected() { return false; }
        public void setSelected(boolean b0) { }
        public boolean isEnabled() { return true; }
        public void setEnabled(boolean b0) { }
        public boolean isVisible() { return false; }
        public void setVisible(boolean b0) { }
        public String getToolTipText() { return null; }
        public void setToolTipText(String s0) { }
    }

    /** The importer's month and year lists, which only the date filter reads. */
    private static final class Combo<E> implements IComboBox<E> {
        private final List<E> items = new ArrayList<>();
        public void setSelectedItem(E item) { }
        public void setSelectedIndex(int index) { }
        public void addItem(E item) { items.add(item); }
        public void removeAllItems() { items.clear(); }
        public int getSelectedIndex() { return 0; }
        public E getSelectedItem() { return items.isEmpty() ? null : items.get(0); }
        public boolean isEnabled() { return true; }
        public void setEnabled(boolean b0) { }
        public boolean isVisible() { return false; }
        public void setVisible(boolean b0) { }
        public String getToolTipText() { return null; }
        public void setToolTipText(String s0) { }
    }
}
