package forgeadapter.campaign;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.util.Date;
import java.util.Map;
import java.util.Set;
import java.util.zip.DeflaterOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Reading and writing Adventure saves without Forge's classes, the portrait sheet, and owning cards. */
class CampaignFilesTest {
    /** A save as Forge writes one, made with our stand-ins written under Forge's class names. */
    private static byte[] save(String character, String[] deck0) throws Exception {
        SaveData player = new SaveData();
        player.forgeUid = 42L;
        player.putString("name", character);
        player.putStrings("deck_0", deck0);
        player.putString("deck_name_0", "Main");
        SaveData main = new SaveData();
        main.forgeUid = 42L;
        main.putData("player", player);
        main.put("world", new byte[]{1, 2, 3});
        SaveHeader h = new SaveHeader();
        h.name = "Thorgi│[%99][GOLD]• [WHITE]Waste Map";
        h.preview = new byte[]{9, 8, 7};
        h.saveDate = new Date(1000);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DeflaterOutputStream def = new DeflaterOutputStream(b);
        SaveStreams.Out out = new SaveStreams.Out(def, 42L);
        out.writeObject(h);
        out.writeObject(main);
        out.flush();
        def.finish();
        return b.toByteArray();
    }

    @Test
    void readsTheCharacterAndDecksAndLeavesTheRestAsItWas() throws Exception {
        AdventureSaveFile f = AdventureSaveFile.read(new ByteArrayInputStream(save("Thorgi", new String[]{"4 Lightning Bolt|M10"})));
        assertEquals("Thorgi", f.player().getString("name"));
        assertArrayEquals(new String[]{"4 Lightning Bolt|M10"}, f.player().getStrings("deck_0"));
        assertEquals(new Date(1000), f.header().saveDate());

        f.player().putStrings("deck_0", new String[]{"2 Shock|M19"});
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        f.write(b);
        AdventureSaveFile g = AdventureSaveFile.read(new ByteArrayInputStream(b.toByteArray()));
        assertArrayEquals(new String[]{"2 Shock|M19"}, g.player().getStrings("deck_0"));
        assertEquals("Main", g.player().getString("deck_name_0"));
        assertEquals("Thorgi│[%99][GOLD]• [WHITE]Waste Map", g.header().name());
    }

    @Test
    void writesForgesClassNamesAndUids() throws Exception {
        AdventureSaveFile f = AdventureSaveFile.read(new ByteArrayInputStream(save("Thorgi", new String[]{""})));
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        f.write(b);
        String raw = new String(new java.util.zip.InflaterInputStream(new ByteArrayInputStream(b.toByteArray())).readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(raw.contains(SaveStreams.FORGE_HEADER));
        assertTrue(raw.contains(SaveStreams.FORGE_DATA));
        assertFalse(raw.contains("forgeadapter"), "none of the adapter's class names may reach the file");
    }

    @Test
    void anythingElseIsNotASave() {
        assertThrows(java.io.IOException.class, () -> {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DeflaterOutputStream def = new DeflaterOutputStream(b);
            new ObjectOutputStream(def).writeObject("hello");
            def.finish();
            AdventureSaveFile.read(new ByteArrayInputStream(b.toByteArray()));
        });
    }

    @Test
    void picksThePortraitAsAdventureDoes() {
        AvatarAtlas a = AvatarAtlas.parse("""
            avatar.png
            size: 160,368
            format: RGBA8888
            Dwarf_m\s
              xy: 0, 16
              size: 16, 16
            Dwarf_m
              xy: 16, 16
              size: 16, 16
            Elf_f
              xy: 0, 32
              size: 16, 16
            """);
        assertEquals(2, a.count("Dwarf_m"));
        assertEquals(new AvatarAtlas.Region(16, 16, 16, 16), a.pick("Dwarf_m", 1));
        assertEquals(new AvatarAtlas.Region(16, 16, 16, 16), a.pick("Dwarf_m", -1567978935), "a negative index wraps, as HeroListData.getAvatar does");
        assertNull(a.pick("Kor_m", 0));
    }

    @Test
    void aDeckMayUseOwnedCardsAndAnyBasicLands() {
        var r = Ownership.check(Map.of("Shock", 2, "Mountain", 3), Map.of("Shock", 3, "Mountain", 10), Set.of("Mountain"));
        assertEquals(java.util.List.of("Shock: the deck has 3, you own 2"), r.problems());
        assertEquals(Map.of("Mountain", 7), r.basicsToAdd());
        assertTrue(Ownership.check(Map.of("Shock", 2), Map.of("Shock", 2), Set.of()).ok());
    }

    @Test
    void aSavesNameLosesAdventuresMarkup() {
        assertEquals("Thorgi · Waste Map", Ownership.label("Thorgi│[%99][GOLD]• [WHITE]Waste Map"));
    }

    @Test
    void writingASaveKeepsItsPermissions(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path f = dir.resolve("1_save_slot.sav");
        java.nio.file.Files.write(f, save("Thorgi", new String[]{""}));
        org.junit.jupiter.api.Assumptions.assumeTrue(f.getFileSystem().supportedFileAttributeViews().contains("posix"));
        var perms = java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--");
        java.nio.file.Files.setPosixFilePermissions(f, perms);
        AdventureSaveFile.read(f).write(f);
        assertEquals(perms, java.nio.file.Files.getPosixFilePermissions(f));
    }
}
