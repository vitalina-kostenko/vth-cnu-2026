package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

public class Match {
    private static final int MAX_MAP_NAME_LENGTH = 30;

    private final MatchId id;
    private final RosterId rosterId;
    private final String mapName;
    private final MatchResult result;
    private final int roundMargin;
    private final PlayerPerformance performance;

    private Match(MatchId id, RosterId rosterId, String mapName, MatchResult result,
                  int roundMargin, PlayerPerformance performance) {
        this.id = id;
        this.rosterId = rosterId;
        this.mapName = mapName;
        this.result = result;
        this.roundMargin = roundMargin;
        this.performance = performance;
    }

    public static Match record(MatchId id, RosterId rosterId, String mapName, MatchResult result,
                               int roundMargin, PlayerPerformance performance) {
        if (id == null || rosterId == null || result == null || performance == null) {
            throw new DomainException("INVALID_MATCH", "Match id, roster, result and performance are required");
        }
        if (mapName == null || mapName.isBlank()) {
            throw new DomainException("INVALID_MAP_NAME", "Map name is required");
        }
        if (mapName.length() > MAX_MAP_NAME_LENGTH) {
            throw new DomainException("INVALID_MAP_NAME", "Map name must be at most " + MAX_MAP_NAME_LENGTH + " characters");
        }
        if (roundMargin < 0) {
            throw new DomainException("INVALID_ROUND_MARGIN", "Round margin cannot be negative");
        }
        return new Match(id, rosterId, mapName.trim(), result, roundMargin, performance);
    }

    public MatchId id() { return id; }
    public RosterId rosterId() { return rosterId; }
    public String mapName() { return mapName; }
    public MatchResult result() { return result; }
    public int roundMargin() { return roundMargin; }
    public PlayerPerformance performance() { return performance; }
}
