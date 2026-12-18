package forgeadapter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AppDirsTest {
    @TempDir Path tmp;

    private AppDirs at(Path assets) throws Exception {
        Constructor<AppDirs> c = AppDirs.class.getDeclaredConstructor(Path.class);
        c.setAccessible(true);
        return c.newInstance(assets);
    }

    private Path forgeRes() throws Exception {
        Path res = Files.createDirectories(tmp.resolve("forge/res"));
        Files.createDirectories(res.resolve("cardsfolder"));
        Files.writeString(Files.createDirectories(res.resolve("blockdata")).resolve("blocks.txt"), "Forge blocks");
        Files.writeString(res.resolve("blockdata/other.txt"), "other");
        Files.writeString(Files.createDirectories(res.resolve("editions")).resolve("Alpha.txt"), "alpha");
        return res;
    }

    @Test
    void writesNoProfileSoForgeUsesItsOwnFolders() throws Exception {
        Path assets = Files.createDirectories(tmp.resolve("install"));
        Files.writeString(assets.resolve("forge.profile.properties"), "userDir=/somewhere/else/");
        at(assets).prepare(forgeRes());
        assertFalse(Files.exists(assets.resolve("forge.profile.properties")));
        assertTrue(Files.isSymbolicLink(assets.resolve("res/cardsfolder")));
    }

    @Test
    void aReadyInstallIsCheckedNotChanged() throws Exception {
        Path res = forgeRes();
        Path install = res.getParent();
        Constructor<AppDirs> c = AppDirs.class.getDeclaredConstructor(Path.class, boolean.class);
        c.setAccessible(true);
        AppDirs ready = c.newInstance(install, true);
        ready.prepare(res);
        assertFalse(Files.isSymbolicLink(res.resolve("cardsfolder")), "nothing is linked or written");
        AppDirs empty = c.newInstance(Files.createDirectories(tmp.resolve("empty")), true);
        assertThrows(java.io.IOException.class, () -> empty.prepare(res));
    }

    @Test
    void deletingTheMirrorLeavesForgesFiles() throws Exception {
        Path res = forgeRes();
        Path assets = tmp.resolve("install");
        at(assets).prepare(res);
        AppDirs.deleteTree(assets);
        assertFalse(Files.exists(assets));
        assertEquals("alpha", Files.readString(res.resolve("editions/Alpha.txt")));
        assertTrue(Files.isDirectory(res.resolve("cardsfolder")));
    }

    @Test
    void withoutSymlinksWindowsGetsJunctionsAndHardLinks() throws Exception {
        boolean windows = AppDirs.windows;
        AppDirs.LinkMaker symlinks = AppDirs.symlinks, junctions = AppDirs.junctions;
        java.util.List<Path> junctioned = new java.util.ArrayList<>();
        try {
            AppDirs.windows = true;
            AppDirs.symlinks = (l, t) -> { throw new java.nio.file.FileSystemException(l.toString(), null, "A required privilege is not held by the client"); };
            // A symlink stands in for the junction, which only Windows can make.
            AppDirs.junctions = (l, t) -> { junctioned.add(t); Files.createSymbolicLink(l, t); };
            Path res = forgeRes();
            Files.writeString(res.resolve("languages.txt"), "en");
            Path assets = tmp.resolve("install");
            at(assets).prepare(res);
            assertEquals(java.util.List.of(res.resolve("blockdata").toAbsolutePath(), res.resolve("cardsfolder").toAbsolutePath(), res.resolve("editions").toAbsolutePath()),
                junctioned.stream().sorted().toList());
            Path file = assets.resolve("res/languages.txt");
            assertFalse(Files.isSymbolicLink(file));
            assertTrue(Files.isSameFile(file, res.resolve("languages.txt")), "a hard link to Forge's file");
        } finally {
            AppDirs.windows = windows;
            AppDirs.symlinks = symlinks;
            AppDirs.junctions = junctions;
        }
    }

    @Test
    void onOtherSystemsAFailedSymlinkIsAnError() throws Exception {
        boolean windows = AppDirs.windows;
        AppDirs.LinkMaker symlinks = AppDirs.symlinks;
        try {
            AppDirs.windows = false;
            AppDirs.symlinks = (l, t) -> { throw new java.nio.file.FileSystemException(l.toString()); };
            assertThrows(java.nio.file.FileSystemException.class, () -> at(tmp.resolve("install")).prepare(forgeRes()));
        } finally {
            AppDirs.windows = windows;
            AppDirs.symlinks = symlinks;
        }
    }
}
