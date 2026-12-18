package forgeadapter.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Which cards a Download Card Images run covers, as Forge's own screen offers them
 * (forge-gui-mobile CardImageBrowserScreen): every set, one of Forge's formats, or chosen sets.
 * Read from a message's `scope`: {"kind":"all"}, {"kind":"format","format":"Modern"} or
 * {"kind":"sets","sets":["M11","ZEN"]} (Forge's set codes).
 */
record ImageScope(String kind, String format, List<String> sets) {
    static final ImageScope ALL = new ImageScope("all", null, List.of());

    /** The scope in a message, or ALL when it has none. Throws IllegalArgumentException for a bad one. */
    static ImageScope from(JsonObject m) {
        JsonElement e = m == null ? null : m.get("scope");
        if (e == null || e.isJsonNull()) return ALL;
        if (!e.isJsonObject()) throw new IllegalArgumentException("scope must be an object.");
        JsonObject o = e.getAsJsonObject();
        String kind = o.has("kind") && o.get("kind").isJsonPrimitive() ? o.get("kind").getAsString() : "all";
        switch (kind) {
            case "all" -> { return ALL; }
            case "format" -> {
                String f = o.has("format") && o.get("format").isJsonPrimitive() ? o.get("format").getAsString().trim() : "";
                if (f.isEmpty()) throw new IllegalArgumentException("Choose a format.");
                return new ImageScope("format", f, List.of());
            }
            case "sets" -> {
                List<String> codes = new ArrayList<>();
                if (o.has("sets") && o.get("sets").isJsonArray()) {
                    for (JsonElement s : o.getAsJsonArray("sets")) {
                        if (s.isJsonPrimitive() && !s.getAsString().isBlank() && !codes.contains(s.getAsString().trim())) codes.add(s.getAsString().trim());
                    }
                }
                if (codes.isEmpty()) throw new IllegalArgumentException("Choose at least one set.");
                return new ImageScope("sets", null, List.copyOf(codes));
            }
            default -> throw new IllegalArgumentException("Unknown scope: " + kind + ".");
        }
    }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("kind", kind);
        if (format != null) o.addProperty("format", format);
        if (kind.equals("sets")) {
            JsonArray a = new JsonArray();
            sets.forEach(a::add);
            o.add("sets", a);
        }
        return o;
    }
}
