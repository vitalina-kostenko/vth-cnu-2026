# 01. UML Activity Diagram: `POST /api/v1/matches/submit` (Swim Lanes)

> Lab 2, Part 1, task 1.1 (Lecture 4, Slide 33 — Task 01, Slide 20).

The diagram shows the end-to-end match submission scenario. The vertical swim lanes map to the
responsibilities of each component:

| Lane | Component | Responsibility in the scenario |
|---|---|---|
| **Frontend SPA (Client)** | `frontend/src/main.js` | Takes the URL from `_links.submit_match`, sends `POST` with the Bearer token, shows the result, re-reads the roster |
| **match-analytics-service** | `MatchController.submitMatch` | Orchestrator: token check, roster status check, rating calculation call, archiving, persistence, compensation |
| **roster-service** | `RosterController` + `JwtAuthenticationFilter` | Validates the JWT, returns the roster, archives / unarchives it |
| **rank-calculator-service** | `RankController` | Stateless calculation of `deltaRR` and `tierStatus` |
| **analytics_db** | PostgreSQL (`matches`, `match_players`) | Transactional persistence of the match |

![Activity Diagram: POST /matches/submit](01-matches-submit.png)

## REST calls between components

| # | From → To | Call | Purpose |
|---|---|---|---|
| 1 | Client → match-analytics | `POST /api/v1/matches/submit` (`Authorization: Bearer …`) | Submit match statistics |
| 2 | match-analytics → roster | `GET /api/v1/rosters/{id}` (`RosterServiceClient.getRoster`, `@Retryable` x3) | Fetch the roster and check its status |
| 3 | match-analytics → rank-calculator | `POST /internal/v1/calculate-rating` (`RankCalculatorClient`, `@Retryable` x3) | Calculate the rating |
| 4 | match-analytics → roster | `POST /api/v1/rosters/{id}/archive` | Archive the roster (before the DB write) |
| 5 | match-analytics → analytics_db | `INSERT matches` + `INSERT match_players` in one transaction | Persist the match |
| 6 | match-analytics → roster | `POST /api/v1/rosters/{id}/unarchive` | **Compensating rollback** if the DB write fails |
| 7 | Client → roster | `GET /api/v1/rosters/{id}` (`loadRoster()`) | Re-read the roster so that `_links` reflect the `ARCHIVED` state |

## Branches ([guard conditions])

| Condition | Checked in | Result |
|---|---|---|
| `[no Authorization: Bearer]` | match-analytics | **401 Unauthorized** |
| `[token invalid]` | roster-service (`JwtAuthenticationFilter`) | roster responds **401**. match-analytics turns the client error into **400** ("Could not verify roster status") |
| `[roster not found (404)]` | match-analytics after `GET` | **400 Bad Request** |
| `[status = ARCHIVED]` | match-analytics | **409 Conflict** (match already submitted) |
| `[status = DRAFT]` | match-analytics | **400 Bad Request** (roster must be LOCKED) |
| `[status = LOCKED]` | match-analytics | scenario continues |
| `[statistics invalid]` | rank-calculator (`@Valid`, `deaths > 24`) | **400**, nothing is written or archived |
| `[archive → 409]` | roster-service | **409 Conflict** (race: someone already submitted the match) |
| `[archive → other error]` | roster-service | **400 Bad Request**, nothing is written to the DB |
| `[analytics_db write failed]` | analytics_db | ROLLBACK → compensating `unarchive` → **500 Internal Server Error** |
| `[success]` | — | **200 OK** `{ matchId, deltaRR, tierStatus }` |

> **Step order (saga without an orchestrator):** the roster is archived **before** the DB write. If archiving
> fails, nothing reaches the DB. If the DB write fails, the compensating `unarchive` action returns the
> roster to its previous state, and the submission can be retried.

## Diagram source (Mermaid)

The image `01-matches-submit.png` is generated from this code with
`npx -p @mermaid-js/mermaid-cli mmdc -i 01-matches-submit.mmd -o 01-matches-submit.png -b white -s 3`.

```mermaid
%%{init: {"flowchart": {"curve": "basis", "nodeSpacing": 30, "rankSpacing": 40}} }%%
flowchart TB
    subgraph CLIENT["Frontend SPA (Client)"]
        direction TB
        C0((Start))
        C1["User clicks SUBMIT MATCH"]
        C2{"[_links.submit_match present?]"}
        C3["POST _links.submit_match.href<br/>Authorization: Bearer &lt;JWT&gt;"]
        C4["Show result<br/>(+deltaRR, tierStatus)"]
        C5["Re-GET /api/v1/rosters/{id}<br/>(loadRoster: status ARCHIVED)"]
        C6["Show error card<br/>(401 / 400 / 409 / 500)"]
        CEND((End))
        CNO["Error: roster is not open<br/>for match submission"]
    end

    subgraph ANALYTICS["match-analytics-service"]
        direction TB
        A1{"[Authorization: Bearer ...<br/>present?]"}
        A401["401 Unauthorized"]
        A2["GET /api/v1/rosters/{id}<br/>(RosterServiceClient, @Retryable)"]
        A3{"[roster-service response]"}
        A400NF["400 Bad Request<br/>Roster not found / could not verify"]
        A4{"[roster status?]"}
        A409["409 Conflict<br/>Match already submitted"]
        A400D["400 Bad Request<br/>Roster must be LOCKED"]
        A5["POST /internal/v1/calculate-rating<br/>(RankCalculatorClient, @Retryable)"]
        A6{"[calculation succeeded?]"}
        AERR["Calculation error<br/>(400 from rank-calculator)"]
        A7["POST /api/v1/rosters/{id}/archive"]
        A8{"[archive result?]"}
        A409B["409 Conflict<br/>(already archived)"]
        A400A["400 Bad Request<br/>Failed to archive roster"]
        A9["BEGIN TRANSACTION"]
        A10{"[DB write succeeded?]"}
        A11["Compensation:<br/>POST /api/v1/rosters/{id}/unarchive"]
        A500["500 Internal Server Error<br/>Failed to persist match"]
        A200["200 OK<br/>{ matchId, deltaRR, tierStatus }"]
    end

    subgraph ROSTER["roster-service"]
        direction TB
        R1{"[JWT valid?]<br/>(JwtAuthenticationFilter)"}
        R401["401 Unauthorized<br/>(ErrorDto INVALID_TOKEN)"]
        R2["Load Roster aggregate"]
        R3["roster.archive()<br/>LOCKED → ARCHIVED"]
        R4["roster.unarchive()<br/>ARCHIVED → DRAFT"]
    end

    subgraph RANK["rank-calculator-service"]
        direction TB
        K1{"[stats valid?]<br/>(@Valid, deaths ≤ 24)"}
        K2["RatingPolicy.calculate()<br/>→ deltaRR, tierStatus"]
        K400["400 Bad Request"]
    end

    subgraph DB["analytics_db (PostgreSQL)"]
        direction TB
        D1["INSERT INTO matches"]
        D2["INSERT INTO match_players"]
        D3["COMMIT"]
        D4["ROLLBACK"]
    end

    C0 --> C1 --> C2
    C2 -- "[no]" --> CNO --> CEND
    C2 -- "[yes]" --> C3 --> A1
    A1 -- "[no]" --> A401 --> C6
    A1 -- "[yes]" --> A2 --> R1
    R1 -- "[no]" --> R401 --> A3
    R1 -- "[yes]" --> R2 --> A3
    A3 -- "[404 / 401 / network error]" --> A400NF --> C6
    A3 -- "[200 OK]" --> A4
    A4 -- "[ARCHIVED]" --> A409 --> C6
    A4 -- "[DRAFT / other]" --> A400D --> C6
    A4 -- "[LOCKED]" --> A5 --> K1
    K1 -- "[no]" --> K400 --> A6
    K1 -- "[yes]" --> K2 --> A6
    A6 -- "[no]" --> AERR --> C6
    A6 -- "[yes]" --> A7 --> R3 --> A8
    A8 -- "[409]" --> A409B --> C6
    A8 -- "[other error]" --> A400A --> C6
    A8 -- "[204]" --> A9 --> D1 --> D2 --> A10
    A10 -- "[yes]" --> D3 --> A200 --> C4 --> C5 --> CEND
    A10 -- "[no: SQL / connection]" --> D4 --> A11 --> R4 --> A500 --> C6
    C6 --> CEND
```
