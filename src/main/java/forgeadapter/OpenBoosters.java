package forgeadapter;

import forge.StaticData;
import forge.item.PaperCard;
import forge.item.SealedTemplate;
import forge.model.CardBlock;
import forge.model.FModel;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Starts Forge on its res (an app's ready install folder: FORGE_ADAPTER_FORGE_INSTALL) and opens
 * the special boosters named in the arguments, printing one JSON line for each: its name and the
 * cards it opened, or `missing` when Forge has no such booster. With `--block <text>`, one line for
 * each of Forge's blocks whose name contains it. An app checks what it expects of them.
 * Usage: mvn -q exec:java -Dexec.mainClass=forgeadapter.OpenBoosters -Dexec.args="[--block text] [booster name]..."
 */
public final class OpenBoosters {
    private OpenBoosters() { }

    public static void main(String[] args) throws Exception {
        java.io.PrintStream out = System.out;
        System.setOut(System.err);
        ForgeRuntime.start(ForgeRuntime.defaultRes());
        com.google.gson.Gson gson = new com.google.gson.Gson();
        String block = null;
        java.util.List<String> boosters = new java.util.ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--block") && i + 1 < args.length) block = args[++i];
            else boosters.add(args[i]);
        }
        for (String name : boosters) {
            SealedTemplate t = StaticData.instance().getSpecialBoosters().get(name);
            java.util.Map<String, Object> o = new java.util.LinkedHashMap<>();
            o.put("booster", name);
            if (t == null) o.put("missing", true);
            else o.put("cards", new forge.item.generation.UnOpenedProduct(t).get().stream().map(PaperCard::getName).toList());
            out.println(gson.toJson(o));
        }
        if (block != null) {
            for (CardBlock b : FModel.getBlocks()) {
                if (!b.getName().contains(block)) continue;
                java.util.List<String> metas = new java.util.ArrayList<>();
                for (Object meta : b.getMetaSetNames()) metas.add(String.valueOf(meta));
                java.util.Map<String, Object> o = new java.util.LinkedHashMap<>();
                o.put("block", b.getName());
                o.put("sealedPacks", b.getCntBoostersSealed());
                o.put("metas", metas);
                out.println(gson.toJson(o));
            }
        }
        out.flush();
        System.exit(0);
    }
}
