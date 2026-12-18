package forgeadapter.web;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SetupFailureTest {
    @Test
    void aStartThatFailsIsReportedNotOnlyLogged() {
        List<String> told = new ArrayList<>();
        SetupFailure.guard(() -> { throw new IllegalStateException("Forge has no card Power Play"); }, told::add);
        assertEquals(List.of("Could not start the game: Forge has no card Power Play"), told);
    }

    @Test
    void aStartThatWorksReportsNothing() {
        List<String> told = new ArrayList<>();
        boolean[] ran = {false};
        SetupFailure.guard(() -> ran[0] = true, told::add);
        assertEquals(true, ran[0]);
        assertEquals(List.of(), told);
    }

    @Test
    void aFailureWithNoMessageIsNamedByItsKind() {
        assertEquals("Could not start the game: NullPointerException", SetupFailure.message(new NullPointerException()));
    }
}
