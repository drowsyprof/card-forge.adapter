package forgeadapter;

import forge.item.PaperCard;
import forge.model.FModel;

/**
 * Starts Forge headless and reports whether each named card is in its card database,
 * including custom cards from the data folder's custom/cards. AI-WEAK marks cards Forge's AI
 * is told not to play (AI:RemoveDeck:All in the card script).
 * Usage: mvn -q exec:java -Dexec.mainClass=forgeadapter.FindCard -Dexec.args="'Card One' 'Card Two'"
 * Arguments ending in .dck are read as Forge deck files, and every card in them is checked.
 */
public final class FindCard {
    public static void main(String[] args) throws Exception {
        ForgeRuntime.start(ForgeRuntime.defaultRes());
        int missing = 0;
        java.util.List<String> names = new java.util.ArrayList<>();
        for (String a : args) {
            if (!a.endsWith(".dck")) { names.add(a); continue; }
            for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of(a))) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\d+\\s+([^|]+)").matcher(line.trim());
                if (m.find()) names.add(m.group(1).trim());
            }
        }
        names = new java.util.ArrayList<>(new java.util.LinkedHashSet<>(names));
        for (String name : names) {
            PaperCard card = FModel.getMagicDb().getCommonCards().getCard(name);
            if (card == null) { System.out.println("MISSING  " + name); missing++; }
            else {
                // Forge marks some cards as ones its AI can't play well.
                boolean aiWeak = card.getRules().getAiHints().getRemAIDecks();
                System.out.println((aiWeak ? "AI-WEAK  " : "found    ") + name + "  [" + card.getEdition() + "] " + card.getRules().getType() + "  " + card.getRules().getColor().getSymbolsString());
            }
        }
        System.exit(missing == 0 ? 0 : 1);
    }
}
