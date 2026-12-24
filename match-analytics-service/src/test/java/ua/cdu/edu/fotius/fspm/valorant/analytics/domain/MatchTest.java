package ua.cdu.edu.fotius.fspm.valorant.analytics.domain;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.*;

class MatchTest {

    private static PlayerPerformance perf() {
        return new PlayerPerformance(new PlayerId("p-001"), 22, 12, 5, 310, 20, "MAINTAINED");
    }

    @Test
    @DisplayName("GIVEN valid data WHEN match recorded THEN aggregate holds the values")
    void recordsValidMatch() {
        var m = Match.record(MatchId.generate(), new RosterId("r-101"), "Ascent", MatchResult.WIN, 5, perf());
        assertEquals("Ascent", m.mapName());
        assertEquals(MatchResult.WIN, m.result());
        assertEquals(20, m.performance().deltaRR());
    }

    @Test
    @DisplayName("GIVEN blank map name WHEN match recorded THEN DomainException")
    void rejectsBlankMap() {
        var ex = assertThrows(DomainException.class,
            () -> Match.record(MatchId.generate(), new RosterId("r-101"), " ", MatchResult.LOSS, 5, perf()));
        assertEquals("INVALID_MAP_NAME", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN negative stats WHEN performance created THEN DomainException")
    void rejectsNegativeStats() {
        assertThrows(DomainException.class,
            () -> new PlayerPerformance(new PlayerId("p-001"), -1, 0, 0, 0, 0, "MAINTAINED"));
    }

    @Test
    @DisplayName("GIVEN blank ids WHEN value objects created THEN DomainException")
    void rejectsBlankIds() {
        assertThrows(DomainException.class, () -> new RosterId(" "));
        assertThrows(DomainException.class, () -> new PlayerId(null));
    }
}
