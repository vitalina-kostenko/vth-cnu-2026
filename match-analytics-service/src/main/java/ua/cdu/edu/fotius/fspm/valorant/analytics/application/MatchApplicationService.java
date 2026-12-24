package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.micronaut.http.client.exceptions.HttpClientResponseException;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import ua.cdu.edu.fotius.fspm.valorant.analytics.application.MatchSubmissionException.Reason;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryEntry;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchResult;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerPerformance;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RosterId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RankCalculatorClient;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RosterServiceClient;

@Singleton
public class MatchApplicationService {

    private static final Logger log = LoggerFactory.getLogger(MatchApplicationService.class);

    private final MatchRepository matchRepository;
    private final RankCalculatorClient rankClient;
    private final RosterServiceClient rosterClient;

    @Inject
    public MatchApplicationService(MatchRepository matchRepository,
                                   RankCalculatorClient rankClient,
                                   RosterServiceClient rosterClient) {
        this.matchRepository = matchRepository;
        this.rankClient = rankClient;
        this.rosterClient = rosterClient;
    }

    public MatchSubmissionResult submitMatch(SubmitMatchCommand cmd, String token) {
        String rosterId = cmd.rosterId();

        verifyRosterIsLocked(rosterId, token);

        var rankRes = rankClient.calculateRating(new RankCalculatorClient.RankCalculationRequest(
            cmd.isWin(), cmd.roundMargin(), cmd.kills(),
            cmd.deaths(), cmd.assists(), cmd.combatScore(), cmd.isAfk()
        ));
        log.info("submitMatch - rank calc: deltaRR={}, tierStatus={}", rankRes.deltaRR(), rankRes.tierStatus());

        Match match = Match.record(
            MatchId.generate(),
            new RosterId(rosterId),
            cmd.mapName(),
            MatchResult.of(cmd.isWin()),
            cmd.roundMargin(),
            new PlayerPerformance(new PlayerId(cmd.playerId()), cmd.kills(), cmd.deaths(), cmd.assists(),
                cmd.combatScore(), rankRes.deltaRR(), rankRes.tierStatus())
        );

        archiveRoster(rosterId, token);

        try {
            matchRepository.save(match);
        } catch (Exception e) {
            try {
                rosterClient.unarchiveRoster(rosterId, token);
                log.info("submitMatch - compensated: roster {} unarchived", rosterId);
            } catch (Exception ignored) {
                log.warn("submitMatch - compensation failed for roster {}: {}", rosterId, ignored.getMessage());
            }
            throw new MatchSubmissionException(Reason.PERSISTENCE_FAILED, "Failed to persist match: " + e.getMessage());
        }

        log.info("submitMatch - match recorded: matchId={}", match.id().value());
        return new MatchSubmissionResult(match.id().value(), rankRes.deltaRR(), rankRes.tierStatus());
    }

    public List<MatchHistoryEntry> getHistory(String playerId) {
        return matchRepository.findHistoryByPlayerId(new PlayerId(playerId));
    }

    private void verifyRosterIsLocked(String rosterId, String token) {
        RosterServiceClient.RosterResponse roster;
        try {
            roster = rosterClient.getRoster(rosterId, token);
        } catch (HttpClientResponseException e) {
            if (e.getStatus().getCode() == 404) {
                throw new MatchSubmissionException(Reason.ROSTER_UNAVAILABLE, "Roster not found for roster " + rosterId);
            }
            throw new MatchSubmissionException(Reason.ROSTER_UNAVAILABLE,
                "Could not verify roster status for roster " + rosterId + ": " + e.getMessage());
        } catch (Exception e) {
            throw new MatchSubmissionException(Reason.ROSTER_UNAVAILABLE,
                "Could not verify roster status for roster " + rosterId + ": " + e.getMessage());
        }

        if ("ARCHIVED".equals(roster.status())) {
            log.warn("submitMatch - roster {} is ARCHIVED (already submitted), rejecting", rosterId);
            throw new MatchSubmissionException(Reason.ALREADY_SUBMITTED, "Match already submitted for roster " + rosterId);
        }
        if (!"LOCKED".equals(roster.status())) {
            log.warn("submitMatch - roster {} is {} (not LOCKED), rejecting", rosterId, roster.status());
            throw new MatchSubmissionException(Reason.ROSTER_NOT_LOCKED,
                "Roster must be LOCKED before match submission (current status: " + roster.status() + ")");
        }
    }

    private void archiveRoster(String rosterId, String token) {
        try {
            rosterClient.archiveRoster(rosterId, token);
            log.info("submitMatch - roster {} archived", rosterId);
        } catch (HttpClientResponseException e) {
            if (e.getStatus().getCode() == 409) {
                log.warn("submitMatch - roster {} already archived (409), client inconsistent", rosterId);
                throw new MatchSubmissionException(Reason.ALREADY_SUBMITTED, "Match already submitted for roster " + rosterId);
            }
            log.warn("submitMatch - failed to archive roster {}: {}", rosterId, e.getMessage());
            throw new MatchSubmissionException(Reason.ARCHIVE_FAILED,
                "Failed to archive roster " + rosterId + ": " + e.getMessage());
        } catch (Exception e) {
            log.warn("submitMatch - failed to archive roster {}: {}", rosterId, e.getMessage());
            throw new MatchSubmissionException(Reason.ARCHIVE_FAILED,
                "Failed to archive roster " + rosterId + ": " + e.getMessage());
        }
    }
}
