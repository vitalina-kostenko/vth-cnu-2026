# Lab 1, steps 03-05: architecture reverse engineering and refactoring

## 1. Bounded Contexts

| Context | Module | Responsibility | Owned data |
|---|---|---|---|
| **Roster** | `roster-service` | `Roster` aggregate: 5 agent slots, states `DRAFT -> LOCKED -> ARCHIVED`, captain, HATEOAS links, JWT | `roster_db` |
| **Match Analytics** | `match-analytics-service` | Accepts a match result, orchestrates rating calculation and roster archiving, stores the match, serves player history | `analytics_db` |
| **Rank Calculator** | `rank-calculator-service` | Stateless calculation of `deltaRR` and `tierStatus` from match statistics | none |

The services talk to each other only over REST and share no tables.

## 2. MatchSubmitted scenario: sequence diagram

```mermaid
sequenceDiagram
    autonumber
    actor UI as Frontend SPA
    participant MC as MatchController
    participant AS as MatchApplicationService
    participant RS as roster-service
    participant RC as rank-calculator-service
    participant MR as MatchRepository (analytics_db)

    UI->>MC: POST /api/v1/matches/submit (Bearer JWT)
    MC->>MC: check Authorization header (else 401)
    MC->>AS: submitMatch(command, token)
    AS->>RS: GET /api/v1/rosters/{id}
    RS-->>AS: roster (status)
    alt status = ARCHIVED
        AS-->>MC: ALREADY_SUBMITTED
        MC-->>UI: 409 Conflict
    else status != LOCKED
        AS-->>MC: ROSTER_NOT_LOCKED
        MC-->>UI: 400 Bad Request
    else status = LOCKED
        AS->>RC: POST /internal/v1/calculate-rating
        RC-->>AS: deltaRR, tierStatus
        AS->>AS: Match.record(...) domain validation
        AS->>RS: POST /api/v1/rosters/{id}/archive
        RS-->>AS: 204 (roster ARCHIVED)
        AS->>MR: save(match), transaction over matches + match_players
        alt DB failure
            AS->>RS: POST /api/v1/rosters/{id}/unarchive (compensation)
            AS-->>MC: PERSISTENCE_FAILED
            MC-->>UI: 500 Internal Server Error
        else success
            MR-->>AS: ok
            AS-->>MC: matchId, deltaRR, tierStatus
            MC-->>UI: 200 OK
        end
    end
```

### Role of each service in the chain

- **match-analytics-service** is the orchestrator. `MatchController` handles HTTP and checks the token, `MatchApplicationService` drives the whole scenario, `JdbiMatchRepository` stores the match, `RosterServiceClient` and `RankCalculatorClient` call the neighbouring services.
- **roster-service** is the source of truth about the roster: it returns the status, performs the `LOCKED -> ARCHIVED` transition and the reverse `unarchive` used for compensation.
- **rank-calculator-service** is a pure rating function; it knows nothing about rosters or databases.

## 3. Step 04: where the invariants are protected (Roster Service)

- Aggregate: `roster-service/.../domain/model/Roster.java` (methods `addAgent`, `removeMemberByAgent`, `lockIn`, `archive`; state checks `ROSTER_NOT_IN_DRAFT`, `SLOT_OCCUPIED`, `ROSTER_FULL`, `DUPLICATE_AGENT`).
- Exception handler: `RosterController.handleDomainError` (`@Error(exception = DomainException.class)`) maps the domain error code to an HTTP status: `SLOT_OCCUPIED` and `ROSTER_ALREADY_ARCHIVED` give **409 Conflict**, `FORBIDDEN*` gives 403, `NOT_FOUND*` gives 404, everything else (`ROSTER_NOT_IN_DRAFT`, `ROSTER_FULL`, `DUPLICATE_AGENT`) gives **400 Bad Request**. The response body is `ErrorDto(code, message)`.

## 4. Step 05: refactoring Match Analytics

The package layout follows `roster-service`:

```
analytics/
├── domain/
│   ├── exception/DomainException
│   ├── model/        Match, MatchId, RosterId, PlayerId, MatchResult, PlayerPerformance, MatchHistoryEntry
│   └── repository/   MatchRepository
├── application/      MatchApplicationService, SubmitMatchCommand, MatchSubmissionResult, MatchSubmissionException
└── infrastructure/
    ├── client/       RosterServiceClient, RankCalculatorClient
    ├── persistence/  JdbiMatchRepository
    └── rest/         MatchController
```

- **Domain**: plain Java classes without DB or HTTP annotations; validation rules live in the constructors and in `Match.record`.
- **Application**: `MatchApplicationService` holds the orchestration (roster check, rating calculation, archiving, persistence, compensation); no extra "port" interfaces for the clients (YAGNI).
- **Persistence**: all database access is in `JdbiMatchRepository`.
- **REST**: the controller only checks the Bearer token, maps DTOs to commands and translates `MatchSubmissionException` into HTTP statuses.
- The public API contract is unchanged: same URLs, DTOs, response codes and error messages.
