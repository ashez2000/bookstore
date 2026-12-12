# Bookstore Observability Roadmap
Minimal observability for the three services, using Spring Boot Actuator, Micrometer and Zipkin. Objectives, in order:
1. Expose health and metrics from every service (Actuator + Micrometer).
2. Trace one order across `orders`, `books` and `payments` and view it in Zipkin (Micrometer Tracing).
Each task below is one commit. Do them in order. A task is done when its "Done when" line holds and the build is green.
## Progress
Update the checkbox when a task's commit lands. `[~]` means deferred.
- [x] O1. Actuator and metrics endpoints
- [x] O2. Zipkin in docker compose
- [x] O3. Tracing dependencies and config
- [x] O4. Propagate trace context in the orders HTTP clients
- [x] O5. Trace ids in logs
- [x] O6. Docs
## Target design
| Piece              | Where                    | Purpose                                   |
|--------------------|--------------------------|-------------------------------------------|
| Actuator           | all services             | `/actuator/health`, `/actuator/metrics`   |
| Micrometer         | all services             | JVM, HTTP server, HTTP client, JDBC pool metrics |
| Micrometer Tracing | all services             | Spans and trace context propagation       |
| Zipkin             | docker compose, port 9411 | Stores and shows traces                   |
Decisions (change them if you disagree):
- **Brave bridge.** Micrometer Tracing with the Brave bridge and the Zipkin reporter. This is the shortest path to Zipkin. OpenTelemetry (OTLP) is a later option.
- **No metrics backend.** Metrics are read from `/actuator/metrics`. No Prometheus or Grafana for now.
- **Sample everything.** `management.tracing.sampling.probability: 1.0`. This is a toy and traffic is low.
- **Zipkin stays in memory.** No storage volume. Traces are lost on restart.
- **Spring-managed HTTP clients.** `orders` builds its `RestClient` from the injected `RestClient.Builder`, because only that builder carries the tracing interceptor.
Current state:
- `spring-boot-starter-actuator` is already in the root pom, but no `management.*` config exists, so only `health` is exposed over HTTP.
- `HttpClientConfig` in orders uses the static `RestClient.builder()`. Outgoing calls get no `traceparent`/`b3` header and the trace would stop at `orders`.
- Incoming requests in `books` and `payments` are traced automatically once the tracing dependencies are present.
Not built now: Prometheus, Grafana, log aggregation, custom business metrics, alerts, persistent trace storage. Noted in "Later".
## Tasks
### Phase 1: Actuator and Micrometer
**O1. Actuator and metrics endpoints**
- In each `application.yml`, add:
  ```yaml
  management:
    endpoints:
      web:
        exposure:
          include: health,info,metrics
    endpoint:
      health:
        show-details: always
    metrics:
      tags:
        application: ${spring.application.name}
  ```
- Check that `books` and `payments` set `spring.application.name`; add it if missing.
- Done when: for each service, `curl localhost:<port>/actuator/health` returns `UP` with a `db` component, and `/actuator/metrics/http.server.requests` returns data after one API call.
- Commit: `Expose actuator health and metrics`
### Phase 2: Tracing with Zipkin
**O2. Zipkin in docker compose**
- Add a `zipkin` service to `docker-compose.yml` using `openzipkin/zipkin`, port `9411:9411`. No volume.
- Done when: `docker compose up -d` starts it and `http://localhost:9411` shows the Zipkin UI.
- Commit: `Add Zipkin to docker compose`
**O3. Tracing dependencies and config**
- Add `spring-boot-starter-zipkin` to the root pom (shared by every service). It brings the Brave bridge and the Zipkin reporter.
- In each `application.yml`:
  ```yaml
  management:
    tracing:
      sampling:
        probability: 1.0
    zipkin:
      tracing:
        endpoint: ${ZIPKIN_URL:http://localhost:9411/api/v2/spans}
  ```
- Done when: a direct `GET /api/books` on `books` shows up in Zipkin as a trace with service name `books`.
- Commit: `Add Micrometer tracing with Zipkin`
**O4. Propagate trace context in the orders HTTP clients**
- In `HttpClientConfig`, inject `RestClient.Builder` and build both clients from it (`builder.clone().baseUrl(...).requestFactory(...)`). Drop the static `RestClient.builder()` call.
- Add `spring-boot-starter-restclient` to the orders pom. In Boot 4 the `RestClient.Builder` bean is not provided by the web starter, and `orders` fails to start without it.
- Done when: one `POST /api/orders` produces a single trace in Zipkin with spans from `orders`, `books` and `payments` (reserve, pay, confirm). Check the bad-pin scenario too: the trace includes the `release` call.
- Commit: `Orders: propagate trace context to downstream calls`
### Phase 3: Logs and docs
**O5. Trace ids in logs**
- Boot adds `[traceId-spanId]` to the log line automatically when tracing is on (the application name is already in the line). No config is needed. The field is empty for lines logged outside a request, such as Hibernate `show-sql` output.
- The happy path logs nothing at INFO, so to check, run with `--logging.level.org.springframework.web.servlet.DispatcherServlet=DEBUG`, which logs one line per request.
- Done when: the same `traceId` appears in the logs of `orders`, `books` and `payments` for one order, and matches the id shown in Zipkin.
- Commit: `Show trace ids in logs`
**O6. Docs**
- Root README: add a short "Observability" section: `docker compose up -d` starts Zipkin, UI at `http://localhost:9411`, the health and metrics URLs per service, and how to find a trace for an order.
- In `roadmap.md`, replace the bare "observability" mention in the "Later" list with a link to this file.
- Commit: `Document observability`
## Later (not planned)
- Prometheus endpoint (`micrometer-registry-prometheus`) plus Prometheus and Grafana in docker compose.
- Custom metrics: `orders.created` counter by final status, saga step timer, `books.stock.low` gauge.
- Observations on saga steps (`ObservationRegistry`) so each transition is its own span.
- OpenTelemetry (`spring-boot-starter-opentelemetry`, OTLP) with a collector instead of the Brave and Zipkin reporter.
- Lower the sampling rate and move Zipkin storage to a volume or database if it is ever deployed.
- Centralized logs (Loki or ELK). Reintroduce only when needed.
