package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LibraryTopTest {
    @Test
    void sendsTheTopCardWhenTheViewerMaySeeIt() {
        assertEquals(List.of("top"), LibraryTop.shown(List.of("top", "second"), c -> true));
    }

    @Test
    void sendsNothingWhenTheTopCardIsHidden() {
        assertEquals(List.of(), LibraryTop.shown(List.of("top", "second"), c -> !c.equals("top")));
    }

    @Test
    void neverSendsMoreThanTheTop() {
        assertEquals(List.of("top"), LibraryTop.shown(List.of("top", "second", "third"), c -> true));
    }

    @Test
    void anEmptyLibrarySendsNothing() {
        assertEquals(List.of(), LibraryTop.shown(List.of(), c -> true));
        assertEquals(List.of(), LibraryTop.shown(null, c -> true));
    }
}
