package forgeadapter.campaign;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adventure's portrait sheet (res/adventure/common/sprites/heroes/avatar.atlas, libGDX's text
 * atlas format): each region's name, place and size, in file order, which is the order
 * HeroListData.getAvatar indexes them in. No libGDX: the sheet's PNG is cut with plain Java.
 */
public final class AvatarAtlas {
    public record Region(int x, int y, int width, int height) { }

    private final Map<String, List<Region>> regions;

    private AvatarAtlas(Map<String, List<Region>> regions) { this.regions = regions; }

    /** Reads the atlas text: a header, then for each region its name and indented "xy" and "size". */
    public static AvatarAtlas parse(String text) {
        Map<String, List<Region>> out = new LinkedHashMap<>();
        String name = null;
        int x = -1, y = -1;
        boolean header = true;
        for (String raw : text.split("\\R")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            int colon = line.indexOf(':');
            if (colon < 0) {
                // A name line: the sheet's file name first, then each region's name.
                if (header && line.endsWith(".png")) continue;
                header = false;
                name = line;
                x = y = -1;
                continue;
            }
            if (name == null) continue;
            String key = line.substring(0, colon).trim();
            String[] v = line.substring(colon + 1).split(",");
            if (key.equals("xy") && v.length == 2) { x = num(v[0]); y = num(v[1]); }
            else if (key.equals("size") && v.length == 2 && x >= 0) {
                out.computeIfAbsent(name, k -> new ArrayList<>()).add(new Region(x, y, num(v[0]), num(v[1])));
            }
        }
        return new AvatarAtlas(out);
    }

    /** The region HeroListData.getAvatar picks: the index wrapped into the name's regions, negative ones too. */
    public Region pick(String name, int index) {
        List<Region> list = regions.get(name);
        if (list == null || list.isEmpty()) return null;
        int i = index % list.size();
        if (i < 0) i += list.size();
        return list.get(i);
    }

    public int count(String name) {
        List<Region> list = regions.get(name);
        return list == null ? 0 : list.size();
    }

    private static int num(String s) { return Integer.parseInt(s.trim()); }
}
