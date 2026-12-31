# Parking Garage Management System

Spring Boot (Java 21) REST API with a one-page web UI for managing a parking garage: floors, bays and spots, plus car check-in and check-out with timestamps. Data is held in memory; the app starts with 20 sample spots (2 floors x 2 bays x 5 spots).

## Run

```
mvn spring-boot:run          # then open http://localhost:8080
docker build -t parking-garage-system . && docker run -p 8080:8080 parking-garage-system
```

- Swagger UI: http://localhost:8080/swagger-ui.html (spec at `/v3/api-docs`, committed copy in [openapi/](openapi/parking-garage.openapi.json))

- Requires Java 21 and Maven 3.8+.

## Brief coverage

| Requirement                            | Where                                      |
|----------------------------------------|--------------------------------------------|
| JSON REST API and a UI that uses it    | `web/` controllers, `static/index.html`    |
| Floors, bays, spots with unique IDs    | `/api/floors`, `/api/bays`, `/api/spots`   |
| All spots with status; only available  | `/api/spots`, `/api/spots/available`       |
| Update a spot's status                 | `PATCH /api/spots/{spotId}/status`         |
| Check a car in and out, with times     | `/api/cars/check-in`, `/check-out`         |
| Spot and car minimum fields            | `ParkingSpot`, `Car` models                |
| Security and deployment talking points | "Production" sections, `Dockerfile`, CI    |
| AI use                                 | "How AI was used"                          |

Spot IDs look like `F1-A-001` (floor, bay, number).

## API

| Method | Path                                 | Purpose                     |
|--------|--------------------------------------|-----------------------------|
| GET    | `/api/floors`, `/api/bays`           | List the layout             |
| POST   | `/api/floors`, `/api/bays`           | Create                      |
| DELETE | `/api/floors/{id}`, `/api/bays/{id}` | Delete (409 if not empty)   |
| GET    | `/api/spots`                         | All spots, `?status=`       |
| GET    | `/api/spots/available`               | Only available spots        |
| GET    | `/api/spots/{spotId}`                | One spot                    |
| POST   | `/api/spots`                         | Create a spot               |
| PATCH  | `/api/spots/{spotId}/status`         | Mark OCCUPIED / AVAILABLE   |
| DELETE | `/api/spots/{spotId}`                | Delete a spot               |
| POST   | `/api/cars/check-in`                 | Park (optional `spotId`)    |
| POST   | `/api/cars/check-out`                | Leave, frees the spot       |
| GET    | `/api/cars`, `/api/cars/history`     | Parked cars, visit history  |
| POST   | `/api/admin/reset`                   | Free every spot (demo only) |

Check-in and check-out times come from the server clock (UTC).

Errors share one JSON shape: 400 bad input, 404 not found, 409 state conflict (garage full, spot taken, duplicate car), 403 feature switched off.

### Rules

- Licence plate: 2 to 10 letters or digits (spaces and hyphens ignored), with at most 4 digits in a row. `KA01NG1234` is valid, `KA01NG1223234` is not.
- A car can be parked once at a time. Check-in without `spotId` takes the first free spot (floor, bay, number).
- A spot holding a car cannot be set to AVAILABLE; check the car out instead. Floors with bays, bays with spots and occupied spots cannot be deleted.
- Concurrent check-ins never get the same spot (synchronized service).

## Test

| Command                         | What it runs                        |
|---------------------------------|-------------------------------------|
| `mvn test`                      | Unit, API, contract                 |
| `mvn verify`                    | Same plus JaCoCo coverage           |
| `mvn test -Pui-tests`           | Cucumber browser scenarios (Chrome) |
| `mvn verify -Pperf`             | JMeter load test (app running)      |
| `npx newman run postman/*.json` | Postman collection (app running)    |

Browser options: `-Dbrowser=chrome|firefox|safari`, `-Dheadless=false`. Subset: `-Dcucumber.filter.tags="@smoke"` (also `@accessibility`).

Browser tests are Cucumber only: `src/test/resources/features/garage_page.feature` -> `ui/steps/UiSteps.java` -> page object `ui/pages/GaragePage.java`.

### Coverage

`mvn verify` runs 143 tests (unit, API, contract) and writes the JaCoCo report to `target/site/jacoco/index.html`. CI uploads it and prints the totals in the run summary.

| Measure      | Covered |
|--------------|---------|
| Lines        | 98.3%   |
| Instructions | 97.7%   |
| Branches     | 97.4%   |

The business rules (`service`) are at 99.9%. The uncovered lines are `main()`, the sample-data start-up hook and the catch-all 500 handler. The browser scenarios are not counted here (they need Chrome).

The browser tests are written and compile, but could not be run locally (binary driver download). Also, run in CI through GHA.

CI: [.github/workflows/ci.yml](.github/workflows/ci.yml) builds, runs the tests, then browser tests, Postman, JMeter and a Docker build in parallel, plus an optional SonarQube job.


## Decisions

- **In-memory storage**: fits a first version; storage sits behind one service, so moving to a database changes one class. Data is lost on restart and only one instance can run.
- **All rules in `GarageService`**: one place to read and test.
- **Plain HTML/JS UI**: nothing to build; every value is escaped.
- **OpenAPI contract tests**: the spec cannot drift from the real behaviour.
- Assumptions: one garage, no pricing, times in UTC, "manage" floors and bays means create, list, delete.

## Production: security

In priority order:

1. Switch off or protect reset (`app.reset-enabled=false`), turn off sample data (`app.sample-data=false`), hide Swagger UI.
2. Authentication: OAuth2/JWT for other internal systems, SSO for staff.
3. Authorisation by scope: read, operate (check-in/out), admin (layout, reset).
4. Licence plates are personal data: retention policy, masked in logs, audit log, secrets in a vault.


## Production: deployment and scaling

- Pipeline: build, tests, image to a registry, DEV, TEST, manual approval, PROD. Azure App Service or AKS, `/actuator/health` for probes, config through environment variables, rolling or blue/green with rollback to the previous image tag.
- Database (Azure SQL / MSSQL). Replace `synchronized` with a conditional update or optimistic locking, and a unique index for one open ticket per plate.
- Publish check-in/check-out events. Page the history endpoint.
- Monitoring: Application Insights for error rate and p95 alerts, occupancy metrics, structured logs.

## How AI was used

- An AI assistant generated the project skeleton and drafted the tests, JMeter plan, Postman collection and pipeline.
- I made the design decisions: chose the rules and edge cases, and set the plate rule.
- Takeaway: AI speeds delivery, but "it compiled" is not "it works". Run it and review every change.
