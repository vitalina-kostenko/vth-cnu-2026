# ADR 004: Merge `rank-calculator-service` into `match-analytics-service`

**Status:** Proposed
**Date:** 2026-12-01
**Author:** Vitalina Kostenko, group ZKN-23
**Scope:** microservice boundaries, Cloud Run (cold start), `match-analytics-service`, `rank-calculator-service`
**Assignment option:** B (merge, coarser-grained services), Lab 2, Part 2.2

---

## Context

After deploying the three-service architecture to Google Cloud Run (`europe-west3`, `min-instances=0`),
the `POST /api/v1/matches/submit` scenario (see [01-matches-submit.md](01-matches-submit.md)) makes
**4 synchronous network calls** from `match-analytics-service`:

1. `GET  roster-service /api/v1/rosters/{id}`
2. `POST rank-calculator-service /internal/v1/calculate-rating`
3. `POST roster-service /api/v1/rosters/{id}/archive`
4. (on DB failure) `POST roster-service /api/v1/rosters/{id}/unarchive`

Call #2 is different from the others:

- **The logic is trivial.** `RatingPolicy.defaultCompetitivePolicy()` is a single pure function of
  about 15 lines (base RR + margin bonus, ACS/KD bonus, AFK penalty). It has no state,
  no database and no data of its own.
- **It wakes up a third container in a cascade.** If all services have "fallen asleep" (scale-to-zero),
  the user waits for the cold start of `match-analytics-service`, then `roster-service`, and then
  `rank-calculator-service` as well (JVM + Micronaut, roughly 3-6 s even with `--cpu-boost`).
  The frontend warm-up `prewarmCloudServices()` wakes only roster and analytics:
  `rank-calculator-service` is internal, and the browser never calls it.
- **It needs retries.** `RankCalculatorClient` carries `@Retryable(attempts = 3, delay = 1s, multiplier = 2)`
  and `read-timeout: 25s` only to survive the cold start of a service that computes a single formula.
- **The contract is duplicated.** `RankCalculationRequest` / `RankCalculationResponse` are described twice:
  in `RankController` and in `RankCalculatorClient`, plus in `open-api/openapi.yaml`. Any new match
  statistics field (for example `headshotPercent`) has to be changed in three places and
  in two deployments, in sync.

---

## Analysis by four criteria (Lecture 5, Slides 11-12)

### 1. DDD Bounded Contexts and rate of change (Volatility)

| Question | Conclusion |
|---|---|
| Does rank-calculator have its own ubiquitous language? | Partly. "RR", "tier", "MVP bonus" are terms of the **same** "Match Analytics" context. Rank-calculator has no entities or aggregates of its own: it receives `MatchStats` from analytics and returns `deltaRR`, which analytics then stores in `match_players.delta_rr`. |
| Who owns the data? | `match-analytics-service` (`analytics_db`). Rank-calculator has no data at all. |
| Rate of change | Formula changes almost always arrive **together** with changes to the match statistics (new request field → new DB field → new bonus in the formula). So both services change and are released together, which is a sign of a *distributed monolith*. |

**Conclusion:** `RatingPolicy` is a **domain policy (Domain Service / Policy)** inside the Match Analytics
context, not a separate Bounded Context. The service boundary here does not match a context boundary.

### 2. Scale Cube model (X, Y, Z)

- **X (cloning):** the merged service scales horizontally in the same way (`max-instances=3`).
  The calculation is CPU-light (microseconds), so there is no need to scale it separately. Its load
  correlates 100% with the load of `submit`.
- **Y (functional decomposition):** we deliberately **give up** one split along the Y axis. The split between
  roster and analytics stays, because they have different data, different databases and different rates of change.
- **Z (data partitioning):** not applicable. Rank-calculator has no data to shard.

**Conclusion:** the merge does not hurt scalability. A separate service offered independent scaling
that is not needed in practice.

### 3. Network cost, fault tolerance and cold start

| Metric (`submit` scenario) | Now (3 services) | After the merge (2 services) |
|---|---|---|
| Synchronous HTTP calls between services | 3 (+1 compensation) | **2** (+1 compensation) |
| Containers to wake up (worst case) | 3 | **2** |
| Chained cold starts before the response | analytics → roster → rank | analytics → roster |
| Failure points (network / timeout / 5xx) | 3 services | 2 services |
| Retry logic for the calculation | `@Retryable` x3, backoff up to ~7 s | not needed (in-JVM method call) |
| Calculation latency (warm) | ~20-80 ms (HTTPS inside the region) | < 1 ms |

The risk of cascading failure goes down: previously, if rank-calculator "went down", even a
valid LOCKED roster could not complete a match submission. Now the calculation cannot be
unavailable separately from analytics.

### 4. Cognitive load and operational complexity

| What | Now | After |
|---|---|---|
| Gradle service modules | 3 | 2 |
| Cloud Run services / images in Artifact Registry | 3 / 3 | 2 / 2 |
| Deployment phases in `make deploy-cloud` | 4 steps (rank → roster → analytics → wiring) | 3 steps |
| Wiring env variables (`RANK_CALCULATOR_URL`) | required | not required |
| Contracts to keep in sync (`RankCalculationRequest`) | 3 copies | 0 external (internal method call) |
| Databases | 2 | 2 (unchanged) |

---

## Decision

1. **Move the domain policy** `RatingPolicy` into `match-analytics-service`:
   `ua.cdu.edu.fotius.fspm.valorant.analytics.domain.rating.RatingPolicy` (formula unchanged)
   together with its tests `RankCalculatorBDDTest` → `analytics/domain/rating/RatingPolicyTest`.
2. **Register the policy as a `@Singleton` bean** (continuing the DI topic of Lab 2): an interface
   `RatingPolicy` + an implementation `CompetitiveRatingPolicy` with weights in `application.yml`
   (`rating.base`, `rating.mvp-bonus`, `rating.afk-penalty`). `MatchController` (and, after the
   refactoring, `MatchApplicationService`) receives it through the constructor with `@Inject` instead of
   `RankCalculatorClient`.
3. **Keep a port for the calculation.** Analytics depends on the `RatingPolicy` interface, not on a
   concrete implementation. If the calculation becomes complex in the future (ML model, per-season MMR),
   a separate service can be brought back: it is enough to add an `HttpRatingPolicy` adapter that calls the
   remote service, and the domain code does not change.
4. **New contract:** `POST /internal/v1/calculate-rating` is **removed** from `open-api/openapi.yaml`.
   The public contract `POST /api/v1/matches/submit` **does not change** (`{ matchId, deltaRR, tierStatus }`),
   so the frontend needs no changes.
5. **Data storage unchanged:** `analytics_db.match_players.delta_rr` / `tier_status` are written
   in the same transaction as before.
6. **Infrastructure:** remove the `rank-calculator-service` module from `settings.gradle.kts`, the service from
   `SERVICES` in the `Makefile`, the step `[1/4] Deploying rank-calculator-service` from `deploy-cloud`,
   the env variable `RANK_CALCULATOR_URL` and the `RankCalculatorClient` client (with its `@Retryable`).

New `submit` call flow:

```
Client ──POST /matches/submit──▶ match-analytics-service
                                   ├─ GET  roster-service /rosters/{id}        (HTTP)
                                   ├─ ratingPolicy.calculate(stats)            (in-process)
                                   ├─ POST roster-service /rosters/{id}/archive (HTTP)
                                   └─ INSERT analytics_db (tx) / unarchive (compensation)
```

---

## Consequences (Trade-offs)

### Benefits (+)

- **+** One network hop and one cascading Cloud Run cold start fewer, so the first match
  submission after idle time becomes faster by several seconds.
- **+** A whole category of errors disappears: timeouts / 5xx / retry storms towards rank-calculator.
- **+** No duplicated DTOs and no synchronized releases of two services when the match statistics change.
- **+** Simpler deployment: 2 images, 3 phases instead of 4, fewer env variables, less Artifact Registry quota
  used (~100 MB per image).
- **+** The calculation is tested with plain unit tests, without an HTTP client or Mockito mocks of the client.

### Trade-offs / drawbacks (-)

- **-** Independent deployment of the formula is lost: bonuses can only be changed with an analytics
  release (partly compensated by the weights in `application.yml` and Cloud Run env variables).
- **-** Failure isolation from CPU-heavy logic is lost. If the formula ever becomes heavy
  (ML), it will compete for CPU with the transactional logic of analytics. The decision should then be
  revisited (the `RatingPolicy` port leaves a way back).
- **-** `match-analytics-service` becomes slightly bigger: +1 domain package, +1 bean, +weights config.
- **-** Other potential consumers (for example a future `leaderboard-service`) will not be able to call the
  calculation over HTTP. To recalculate a rating they will have to go through analytics.
- **-** The teaching demo of a "stateless engine service without a DB" disappears from the course architecture.

---

## Acceptance criteria

1. `make build` and `make test` pass. The `RatingPolicy` tests are moved and green.
2. `POST /api/v1/matches/submit` returns the same `{ matchId, deltaRR, tierStatus }` response for
   the same input as before the merge (regression test on 3-5 known statistics sets).
3. Two services are deployed to Cloud Run. `make teardown-cloud` removes 2 services and 2 images.
4. The time of the first `submit` after 15 minutes of idle time (cold start) is no worse than before the merge.

## Related decisions

- [01-matches-submit.md](01-matches-submit.md): Activity diagram of the current scenario (before the merge)
- [02-cloud-architecture.md](02-cloud-architecture.md): ADR 002, Cloud Run + Neon + Firebase
- [00-gcp-deploy-design.md](00-gcp-deploy-design.md): ADR 000, cold-start mitigation (`@Retryable`, `--cpu-boost`, pre-warm)
