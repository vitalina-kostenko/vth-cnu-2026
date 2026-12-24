# 03. Observability: `GET /api/v1/health`

> Lab 2, Part 1, task 1.4 (Lecture 5, Slide 14 — Task 03; Lecture 4, Slide 18; Lecture 5, Slide 10).

## What was implemented

| Service | Port (local) | Class | DB check | Response |
|---|---|---|---|---|
| roster-service | 8080 | `roster/infrastructure/rest/HealthController` | `SELECT 1` → `roster_db` | `{"status":"UP","service":"roster-service","database":"UP"}` |
| match-analytics-service | 8081 | `analytics/infrastructure/rest/HealthController` | `SELECT 1` → `analytics_db` | `{"status":"UP","service":"match-analytics-service","database":"UP"}` |
| rank-calculator-service | 8082 | `rank/infrastructure/rest/HealthController` | none (stateless) | `{"status":"UP","service":"rank-calculator-service","database":"N/A"}` |

- The contract is described in `open-api/openapi.yaml`: path `/api/v1/health` (tag *Observability*, `security: []`)
  and the `HealthResponse` schema.
- If PostgreSQL is unavailable, the service responds with **503 Service Unavailable** and `status: DOWN`.
  The JDBC error text is only written to the log and is never returned to the client.
- In roster-service, `JwtAuthenticationFilter` lets `/api/v1/health` through without a token (like `/auth/login`).
  Otherwise the warm-up request sent from the page before login would get **401**.
- The frontend `prewarmCloudServices()` now calls `.../api/v1/health` (it used to call `.../health`).
- Tests: `HealthControllerTest` in each of the three modules (200 OK + body; for roster also that the endpoint is public).

## Local verification

```bash
make up-db
make run-roster      # tab 1
make run-analytics   # tab 2
make run-rank        # tab 3

curl -i http://localhost:8080/api/v1/health
curl -i http://localhost:8081/api/v1/health
curl -i http://localhost:8082/api/v1/health
```

Expected: `HTTP/1.1 200 OK` and JSON with `"status":"UP"`. To check the 503 case, stop the DB (`make down-db`) and
repeat `curl` for 8080/8081.

## Why `/health` "worked" in the cloud but not locally before the change

In the original code the frontend called `fetch(\`${ROSTER_SERVICE}/health\`)` and `fetch(\`${ANALYTICS_SERVICE}/health\`)`,
but **there was no `/health` handler in the services**: Micronaut answered `404 Not Found`.
That 404 showed up differently in each environment:

1. **In the cloud (Cloud Run, `min-instances=0`)** the goal of the warm-up is not to get an answer but to **wake the
   container**. Cloud Run starts an instance for *any* incoming HTTP request, before the application decides
   what to answer. So a request to the non-existent `/health` still started the JVM, Micronaut, Flyway and the SSL
   connection to Neon. The code `fetch(...).catch(() => {})` is fire-and-forget and ignores the status, so nobody
   noticed the 404. The effect (a warm instance before the first "real" request) was achieved: it **worked as a
   side effect**.
2. **Locally** the services run all the time (`make run-*`), so there is nothing to wake up. What remains is the
   "bare" result of the request: 404 (red rows in DevTools → Network). If a service is not running, the result is
   `ERR_CONNECTION_REFUSED`. Also, no health check existed as such, so
   `curl -i http://localhost:808x/health` returned 404.
3. If the frontend had simply been switched to `/api/v1/health` without backend changes, roster-service would have
   answered **401**, because `JwtAuthenticationFilter` covers `/api/v1/**` and the warm-up runs before login without a
   token. That is why the endpoint was added to the filter's exceptions.

After the change, `/api/v1/health` is a real endpoint with a contract, returns 200 both locally and in the cloud,
and additionally confirms PostgreSQL availability.
