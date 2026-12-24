package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

public enum MatchResult {
    WIN, LOSS;

    public static MatchResult of(boolean isWin) {
        return isWin ? WIN : LOSS;
    }
}
