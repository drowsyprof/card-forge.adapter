package forgeadapter.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The parts of Forge's Planar Conquest that Forge leaves to its own screens (the mobile GUI's
 * forge.screens.planarconquest), with no Forge objects, so they can be tested: the plane map's grid,
 * the Chaos Wheel's spin, what follows a battle, and the cost of unlocking a plane.
 */
final class ConquestRules {
    private ConquestRules() { }

    /** A plane's grid: regions stacked from the first (the bottom of Forge's map), each rows by cols. */
    record Grid(int regions, int rows, int cols) {
        /** The event's index on the plane, as ConquestPlane.getEventIndex numbers them (by column within a region). */
        int index(int region, int row, int col) {
            return region * rows * cols + col * rows + row;
        }

        int events() { return regions * rows * cols; }

        boolean contains(int region, int row, int col) {
            return region >= 0 && region < regions && row >= 0 && row < rows && col >= 0 && col < cols;
        }

        /**
         * The squares next to one, as ConquestLocation.getNeighbors finds them: above (the next
         * region's first row past the top of a region), below, left and right. Each is {region, row, col}.
         */
        List<int[]> neighbors(int region, int row, int col) {
            List<int[]> out = new ArrayList<>();
            if (row < rows - 1) out.add(new int[]{region, row + 1, col});
            else if (region < regions - 1) out.add(new int[]{region + 1, 0, col});
            if (row > 0) out.add(new int[]{region, row - 1, col});
            else if (region > 0) out.add(new int[]{region - 1, rows - 1, col});
            if (col > 0) out.add(new int[]{region, row, col - 1});
            if (col < cols - 1) out.add(new int[]{region, row, col + 1});
            return out;
        }

        /**
         * How Forge's map shows a square (ConquestMultiverseScreen.PlaneGrid.draw): `conquered`, `open`
         * (next to a conquered square, or the plane's first square: the planeswalker can go there) or
         * `fog` (out of reach). conquered is by event index.
         */
        String status(boolean[] conquered, int region, int row, int col) {
            if (conquered[index(region, row, col)]) return "conquered";
            if (region == 0 && row == 0 && col == 0) return "open";
            for (int[] n : neighbors(region, row, col)) if (conquered[index(n[0], n[1], n[2])]) return "open";
            return "fog";
        }
    }

    /**
     * The angle the Chaos Wheel stops at, as ConquestChaosWheel's spin animation ends: the wheel starts
     * at initial degrees, turning at velocity and slowing by accel (negative) each second until it
     * stops (PhysicsObject: no change of direction), kept within one turn, and drawn turned the other
     * way. Forge's ChaosWheelOutcome.getWheelOutcome reads the outcome from this rotation.
     */
    static float wheelRotation(float initial, float velocity, float accel) {
        float pos = initial + velocity * velocity / (2f * Math.abs(accel));
        while (pos > 360f) pos -= 360f;
        return -pos;
    }

    /** A spin of the Chaos Wheel with ConquestChaosWheel's random start, speed and slowing (Aggregates.randomInt is inclusive). */
    static float spinWheel(Random random) {
        float initial = (1 + random.nextInt(8)) * 45f - 22.5f;
        float velocity = 360 + random.nextInt(361);
        float accel = -(50 + random.nextInt(51));
        return wheelRotation(initial, velocity, accel);
    }

    /**
     * What the map screen does once a battle is over and won (ConquestMultiverseScreen.onActivate), in
     * order. A chaos battle won gives three boosters from its own pool (`chaosBoosters`). An event
     * conquered for the first time at its tier gives its badge with planeswalk emblems (`badge`), the
     * region's commander when the region is all conquered (`commander`), then the Chaos Wheel
     * (`wheel`); one conquered before goes straight to the wheel. A loss gives nothing.
     */
    static List<String> afterBattle(boolean won, boolean chaos, boolean firstAtTier) {
        if (!won) return List.of();
        if (chaos) return List.of("chaosBoosters");
        return firstAtTier ? List.of("badge", "commander", "wheel") : List.of("wheel");
    }

    /**
     * What each of the Chaos Wheel's outcomes gives (ConquestMultiverseScreen.spinChaosWheel), by
     * Forge's ChaosWheelOutcome name: `booster` (one booster from the plane), `booster2` (two),
     * `shards`, `shards2` (twice as many), `emblems` (bonus planeswalk emblems) or `chaos` (a chaos
     * battle). Planeswalk gives emblems unless every plane is already unlocked, when it says so
     * (`allPlanes`) and brings a chaos battle instead.
     */
    static List<String> wheelGives(String outcome, boolean allPlanesUnlocked) {
        return switch (outcome) {
            case "BOOSTER" -> List.of("booster");
            case "DOUBLE_BOOSTER" -> List.of("booster2");
            case "SHARDS" -> List.of("shards");
            case "DOUBLE_SHARDS" -> List.of("shards2");
            case "PLANESWALK" -> allPlanesUnlocked ? List.of("allPlanes", "chaos") : List.of("emblems");
            case "CHAOS" -> List.of("chaos");
            default -> throw new IllegalArgumentException("Unknown Chaos Wheel outcome: " + outcome);
        };
    }

    /**
     * The planeswalk emblems unlocking another plane costs (ConquestPlaneswalkScreen.PlaneswalkButton):
     * the first unlock's cost, and more for each plane unlocked after the starting one.
     */
    static int unlockCost(int firstUnlock, int increase, int unlockedPlanes) {
        return firstUnlock + increase * (unlockedPlanes - 1);
    }

    /**
     * The rarities a pull from the Aether tries, from the one the odds gave down to the filter's own
     * (ConquestAEtherScreen.pullFromTheAEther lowers the rarity when nothing of it is left). Codes are
     * Forge's CardRarity names: MythicRare, Rare, Uncommon, Common.
     */
    static List<String> pullRarities(String rolled, String minimum) {
        List<String> order = List.of("MythicRare", "Rare", "Uncommon", "Common");
        int from = order.indexOf(rolled), to = order.indexOf(minimum);
        if (from < 0 || to < 0) return List.of(rolled);
        if (from > to) return List.of(rolled);
        return order.subList(from, to + 1);
    }
}
