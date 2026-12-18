package forgeadapter.campaign;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Whether a campaign deck uses only cards the character owns, as Adventure's deck editor allows:
 * each card at most as many times as the collection has it, counting every section of the deck;
 * basic lands freely, the copies beyond those owned to be added to the collection as unsellable
 * (AdventureDeckEditor.addChosenBasicLands). By card name. No Forge objects.
 */
public final class Ownership {
    private Ownership() { }

    /** problems: one line per card over what is owned; basicsToAdd: how many more of each basic land to add. */
    public record Result(List<String> problems, Map<String, Integer> basicsToAdd) {
        public boolean ok() { return problems.isEmpty(); }
    }

    public static Result check(Map<String, Integer> owned, Map<String, Integer> wanted, Set<String> basics) {
        List<String> problems = new ArrayList<>();
        Map<String, Integer> add = new LinkedHashMap<>();
        for (var e : wanted.entrySet()) {
            int have = owned.getOrDefault(e.getKey(), 0), need = e.getValue();
            if (need <= have) continue;
            if (basics.contains(e.getKey())) add.put(e.getKey(), need - have);
            else problems.add(e.getKey() + ": the deck has " + need + ", you own " + have);
        }
        return new Result(problems, add);
    }

    /** A save's name for the list: Adventure's colour markup ("[GOLD]", "[%99]") taken out, its separator a dot. */
    public static String label(String headerName) {
        if (headerName == null) return "";
        String plain = headerName.replaceAll("\\[[^\\]]*\\]", "");
        return java.util.Arrays.stream(plain.split("[│•·]")).map(String::trim).filter(t -> !t.isEmpty())
            .collect(java.util.stream.Collectors.joining(" · "));
    }
}
