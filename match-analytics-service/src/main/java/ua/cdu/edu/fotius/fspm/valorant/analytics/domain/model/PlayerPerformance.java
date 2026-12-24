package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

public record PlayerPerformance(PlayerId playerId, int kills, int deaths, int assists,
                                int combatScore, int deltaRR, String tierStatus) {
    public PlayerPerformance {
        if (playerId == null) {
            throw new DomainException("INVALID_PLAYER_ID", "PlayerId is required");
        }
        if (kills < 0 || deaths < 0 || assists < 0 || combatScore < 0) {
            throw new DomainException("INVALID_STATS", "Kills, deaths, assists and combat score cannot be negative");
        }
        if (tierStatus == null || tierStatus.isBlank()) {
            throw new DomainException("INVALID_TIER_STATUS", "Tier status is required");
        }
    }
}
