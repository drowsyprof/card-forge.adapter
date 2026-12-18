package forgeadapter.web;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Forge's variants that ride on top of a match's format: Archenemy, Archenemy Rumble, Planechase,
 * Vanguard, Momir Basic and MoJhoSto. A start message names them by code in `variants`. Which can be
 * played together is Forge's lobby's rule (GameLobby.applyVariant): it unticks the variants a new
 * one can't be played with, and we refuse the same pairs.
 *
 * Variants are named here by their Forge GameType's name ("Archenemy", "TwoHeadedGiant"...), which
 * WebHost turns into GameTypes: GameType's names load Forge's localizer, which tests don't have.
 */
final class Variants {
    private Variants() { }

    /** The codes a start message may list, and the Forge GameType each one is. */
    static final Map<String, String> CODES = new LinkedHashMap<>();
    static {
        CODES.put("archenemy", "Archenemy");
        CODES.put("rumble", "ArchenemyRumble");
        CODES.put("planechase", "Planechase");
        CODES.put("vanguard", "Vanguard");
        CODES.put("momir", "MomirBasic");
        CODES.put("mojhosto", "MoJhoSto");
    }

    private static final Set<String> COMMANDER_TYPES = Set.of("Commander", "Oathbreaker", "TinyLeaders", "Brawl", "DuelCommander");

    /** The code of a GameType, or null for one that isn't ours to name (Commander, Two-Headed Giant...). */
    static String code(String gameType) {
        for (var e : CODES.entrySet()) if (e.getValue().equals(gameType)) return e.getKey();
        return null;
    }

    /** The GameTypes these codes name. Throws on a code we don't know. */
    static Set<String> parse(Iterable<String> codes) {
        Set<String> v = new LinkedHashSet<>();
        for (String c : codes) {
            String t = CODES.get(c);
            if (t == null) throw new IllegalArgumentException("Unknown variant: " + c);
            v.add(t);
        }
        return v;
    }

    /**
     * Why these GameTypes can't be played together, or null when they can. The pairs are the ones
     * Forge's lobby unticks when either is ticked (GameLobby.applyVariant).
     */
    static String conflict(Collection<String> v) {
        List<String> clashes = new ArrayList<>();
        clash(v, clashes, "Archenemy", List.of("ArchenemyRumble", "TwoHeadedGiant"));
        clash(v, clashes, "ArchenemyRumble", List.of("TwoHeadedGiant"));
        // Two-Headed Giant plays with Commander (shared life and commander damage per team), not the other commander formats.
        clash(v, clashes, "TwoHeadedGiant", List.of("Vanguard", "Planechase", "Oathbreaker", "TinyLeaders", "Brawl", "DuelCommander"));
        clash(v, clashes, "Vanguard", List.of("MomirBasic", "MoJhoSto"));
        clash(v, clashes, "MomirBasic", List.of("MoJhoSto"));
        for (String auto : List.of("MomirBasic", "MoJhoSto")) clash(v, clashes, auto, COMMANDER_TYPES);
        if (v.stream().filter(COMMANDER_TYPES::contains).count() > 1) clashes.add("only one commander format at a time");
        return clashes.isEmpty() ? null : "These can't be played together: " + String.join("; ", clashes) + ".";
    }

    private static void clash(Collection<String> v, List<String> out, String a, Collection<String> others) {
        if (!v.contains(a)) return;
        for (String b : others) if (v.contains(b)) out.add(name(a) + " and " + name(b));
    }

    /** A GameType's name for players. */
    static String name(String gameType) {
        return switch (gameType) {
            case "ArchenemyRumble" -> "Archenemy Rumble";
            case "MomirBasic" -> "Momir Basic";
            case "TwoHeadedGiant" -> "Two-Headed Giant";
            case "TinyLeaders" -> "Tiny Leaders";
            case "DuelCommander" -> "Duel Commander";
            default -> gameType;
        };
    }

    /** The GameType that deals every seat's deck itself (Momir Basic, MoJhoSto), so no seat chooses one; or null. */
    static String dealer(Collection<String> v) {
        return v.contains("MoJhoSto") ? "MoJhoSto" : v.contains("MomirBasic") ? "MomirBasic" : null;
    }

    /**
     * Archenemy's teams, one number per seat: the archenemy alone on team 0 and everyone else together
     * on team 1, as Forge's lobby seats them (GameLobby.applyVariantTeams).
     */
    static int[] archenemyTeams(int seats, int archenemy) {
        if (seats < 2) throw new IllegalArgumentException("Archenemy needs at least two players.");
        if (archenemy < 0 || archenemy >= seats) throw new IllegalArgumentException("The archenemy must be one of the " + seats + " seats.");
        int[] teams = new int[seats];
        for (int i = 0; i < seats; i++) teams[i] = i == archenemy ? 0 : 1;
        return teams;
    }

    /** True when this seat plays a scheme deck: every seat in Archenemy Rumble, the archenemy in Archenemy. */
    static boolean hasSchemes(Collection<String> v, int seat, int archenemy) {
        return v.contains("ArchenemyRumble") || (v.contains("Archenemy") && seat == archenemy);
    }
}
