package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

public class MatchSubmissionException extends RuntimeException {

    public enum Reason {
        ALREADY_SUBMITTED,
        ROSTER_NOT_LOCKED,
        ROSTER_UNAVAILABLE,
        ARCHIVE_FAILED,
        PERSISTENCE_FAILED
    }

    private final Reason reason;

    public MatchSubmissionException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
