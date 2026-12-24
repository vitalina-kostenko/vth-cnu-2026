package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ua.cdu.edu.fotius.fspm.valorant.analytics.application.MatchSubmissionException.Reason;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RankCalculatorClient;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RosterServiceClient;

class MatchApplicationServiceTest {

    MatchRepository repo = mock(MatchRepository.class);
    RankCalculatorClient rank = mock(RankCalculatorClient.class);
    RosterServiceClient roster = mock(RosterServiceClient.class);
    MatchApplicationService service;

    SubmitMatchCommand cmd = new SubmitMatchCommand("r-101", "p-001", "Ascent", true, 5, 22, 12, 5, 310, false);

    @BeforeEach
    void setUp() {
        service = new MatchApplicationService(repo, rank, roster);
    }

    private void rosterStatus(String status) {
        when(roster.getRoster(anyString(), anyString()))
            .thenReturn(new RosterServiceClient.RosterResponse("r-101", "p-001", "Ascent", status, null, null));
    }

    @Test
    @DisplayName("GIVEN LOCKED roster WHEN submitted THEN rating calculated, roster archived, match saved")
    void happyPath() {
        rosterStatus("LOCKED");
        when(rank.calculateRating(any())).thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));

        var res = service.submitMatch(cmd, "Bearer t");

        assertEquals(25, res.deltaRR());
        assertEquals("PROMOTED", res.tierStatus());
        verify(roster).archiveRoster("r-101", "Bearer t");
        verify(repo).save(any(Match.class));
    }

    @Test
    @DisplayName("GIVEN ARCHIVED roster WHEN submitted THEN ALREADY_SUBMITTED and nothing persisted")
    void archivedRoster() {
        rosterStatus("ARCHIVED");
        var ex = assertThrows(MatchSubmissionException.class, () -> service.submitMatch(cmd, "Bearer t"));
        assertEquals(Reason.ALREADY_SUBMITTED, ex.getReason());
        verifyNoInteractions(rank, repo);
    }

    @Test
    @DisplayName("GIVEN DRAFT roster WHEN submitted THEN ROSTER_NOT_LOCKED")
    void draftRoster() {
        rosterStatus("DRAFT");
        var ex = assertThrows(MatchSubmissionException.class, () -> service.submitMatch(cmd, "Bearer t"));
        assertEquals(Reason.ROSTER_NOT_LOCKED, ex.getReason());
    }

    @Test
    @DisplayName("GIVEN DB failure WHEN submitted THEN roster is unarchived (compensation) and PERSISTENCE_FAILED")
    void compensatesOnPersistenceFailure() {
        rosterStatus("LOCKED");
        when(rank.calculateRating(any())).thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new RuntimeException("db down")).when(repo).save(any());

        var ex = assertThrows(MatchSubmissionException.class, () -> service.submitMatch(cmd, "Bearer t"));

        assertEquals(Reason.PERSISTENCE_FAILED, ex.getReason());
        verify(roster).unarchiveRoster("r-101", "Bearer t");
    }
}
