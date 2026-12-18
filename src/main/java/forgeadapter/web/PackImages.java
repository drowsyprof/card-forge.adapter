package forgeadapter.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pictures of booster packs, from Forge's list of them (res/lists/booster-images.txt, the list its
 * ImageFetcher and Download Quest Images read). A line is a file name ("KTK_1.jpg", "LEA.jpg"),
 * fetched from Forge's asset repository, or a whole URL. A set with several wrappers has one file
 * per wrapper, numbered from 1, as BoosterPack's image key numbers them.
 *
 * <p>The client gets a picture as an /img URL with Forge's booster image key ("b:KTK_1.jpg"), which
 * CardImages serves from Forge's cache (pics/boosters), fetching it through Forge's ImageFetcher.
 * The key keeps the file's extension so the fetcher saves it under that name, as Forge's quest
 * image download does. Forge's lists of fat pack, box, tournament pack and precon pictures point at
 * a server that no longer has them, and Forge's own download leaves them out, so we do too.
 */
final class PackImages {
    private PackImages() { }

    private static final Pattern NUMBERED = Pattern.compile("(.+)_(\\d+)");
    private static volatile Map<String, List<String>> bySet;

    /**
     * Forge's booster picture lines by set code: each set's files, the numbered wrappers in order.
     * Set codes are upper case, as Forge's are.
     */
    static Map<String, List<String>> parse(List<String> lines) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String file = line.substring(line.lastIndexOf('/') + 1);
            int dot = file.lastIndexOf('.');
            if (dot <= 0) continue;
            String base = file.substring(0, dot);
            Matcher m = NUMBERED.matcher(base);
            String set = (m.matches() ? m.group(1) : base).toUpperCase(java.util.Locale.ROOT);
            out.computeIfAbsent(set, k -> new ArrayList<>()).add(file);
        }
        for (List<String> files : out.values()) files.sort(PackImages::byNumber);
        return out;
    }

    private static int byNumber(String a, String b) {
        return Integer.compare(number(a), number(b));
    }

    private static int number(String file) {
        Matcher m = NUMBERED.matcher(file.substring(0, file.lastIndexOf('.')));
        return m.matches() ? Integer.parseInt(m.group(2)) : 0;
    }

    /** The /img URL for a picture file of Forge's list. */
    static String url(String file) {
        return "/img?key=" + URLEncoder.encode(forge.ImageKeys.BOOSTER_PREFIX + file, StandardCharsets.UTF_8);
    }

    /** The /img URL of a set's booster picture (its first wrapper), or null if Forge lists none. */
    static String forSet(String code) {
        List<String> files = code == null ? null : sets().get(code.toUpperCase(java.util.Locale.ROOT));
        return files == null || files.isEmpty() ? null : url(files.get(0));
    }

    /**
     * The /img URL for a Forge booster image key without its extension ("b:KTK_3", as BoosterPack
     * gives it), or null if Forge lists no such picture.
     */
    static String forKey(String key) {
        if (key == null || !key.startsWith(forge.ImageKeys.BOOSTER_PREFIX)) return null;
        String base = key.substring(forge.ImageKeys.BOOSTER_PREFIX.length());
        Matcher m = NUMBERED.matcher(base);
        List<String> files = sets().get((m.matches() ? m.group(1) : base).toUpperCase(java.util.Locale.ROOT));
        if (files == null) return null;
        for (String f : files) if (f.substring(0, f.lastIndexOf('.')).equalsIgnoreCase(base)) return url(f);
        return null;
    }

    /** Whether a key ("b:KTK_1.jpg") names a picture in Forge's list. */
    static boolean listed(String key) {
        if (key == null || !key.startsWith(forge.ImageKeys.BOOSTER_PREFIX)) return false;
        String file = key.substring(forge.ImageKeys.BOOSTER_PREFIX.length());
        for (List<String> files : sets().values()) if (files.contains(file)) return true;
        return false;
    }

    private static Map<String, List<String>> sets() {
        Map<String, List<String>> s = bySet;
        if (s != null) return s;
        synchronized (PackImages.class) {
            if (bySet != null) return bySet;
            List<String> lines = List.of();
            try {
                Path list = Path.of(forge.localinstance.properties.ForgeConstants.IMAGE_LIST_QUEST_BOOSTERS_FILE);
                if (Files.isRegularFile(list)) lines = Files.readAllLines(list, StandardCharsets.UTF_8);
            } catch (Exception e) {
                System.err.println("Couldn't read Forge's list of booster pictures: " + e.getMessage());
            }
            bySet = parse(lines);
            return bySet;
        }
    }
}
