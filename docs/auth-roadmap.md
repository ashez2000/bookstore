# Bookstore Auth Roadmap
Minimal authentication with Spring Security and JWT. Users register and log in with email and password, receive a JWT, and send it to `orders`. Objectives, in order:
1. Register and log in with email and password, and get a signed JWT (new `auth` service).
2. Require a valid JWT on `POST /api/orders` and tie each order to the user.
Each task below is one commit. Do them in order. A task is done when its "Done when" line holds and the build is green.

## Progress
Update the checkbox when a task's commit lands. `[~]` means deferred.
- [x] A1. `auth` module skeleton
- [x] A2. Users table and registration
- [x] A3. Login and JWT issuing
- [x] A4. Secure `orders` as a resource server
- [x] A5. Store the user id on orders
- [x] A6. Docs
- [x] A7. Roles and admin-only book creation
- [x] A8. Secure `books` and `payments`
- [ ] A9. Refresh tokens and logout
- [ ] A10. RS256 and JWKS

## Target design
| Piece           | Where                  | Purpose                                              |
|-----------------|------------------------|------------------------------------------------------|
| `auth` service  | new module, port 8083  | Owns users, hashes passwords, issues JWTs            |
| `auth` database | existing PostgreSQL    | `users` table, managed by Flyway                     |
| Resource server | `orders`               | Validates the JWT and reads the user id from `sub`   |

Endpoints (`auth`):
| Method | Path                 | Body                  | Result                          |
|--------|----------------------|-----------------------|---------------------------------|
| POST   | `/api/auth/register` | `{email, password}`   | 201, `{id, email}`              |
| POST   | `/api/auth/login`    | `{email, password}`   | 200, `{accessToken, expiresIn}` |

Decisions (change them if you disagree):
- **Separate `auth` service.** It matches the one-service-one-database layout. Password handling stays out of `orders`.
- **Symmetric signing (HS256).** One shared secret, `app.jwt.secret`, read from the environment (`JWT_SECRET`). `auth` signs with `NimbusJwtEncoder`, `orders` verifies with `NimbusJwtDecoder`. No key pairs or JWKS endpoint for now.
- **Access token only.** Lifetime 1 hour (`app.jwt.ttl`). No refresh tokens, no logout, no revocation.
- **Claims.** `sub` = user id, `email`, `iat`, `exp`.
- **Passwords.** `BCryptPasswordEncoder`. Email is stored lowercase and is unique.
- **No roles in phases 1 and 2.** Authenticated or not. Roles arrive in A7.
- **Only `orders` is secured until A8.** `books` and `payments` are called by the `orders` saga over HTTP and stay open until then. They must not be exposed publicly in the meantime.
- **Phases 4 to 7 build on the minimal setup.** They are done after A6, in order. A10 replaces the shared secret from A3 and A4.
- **Service credential (A8).** `orders` calls `books` and `payments` with its own token, not the user's. `auth` exposes `POST /api/auth/service-token` (`{clientId, clientSecret}`, client id `orders`, secret from `SERVICE_CLIENT_SECRET`). The token has `sub=orders`, `roles=["ROLE_SERVICE"]` and lives 5 minutes (`app.jwt.service-ttl`). `orders` caches it and refreshes it 30 seconds before it expires. If `auth` is unreachable, the saga step fails as "service unavailable". Internal endpoints require `ROLE_SERVICE`. Book reads stay public. `DELETE /api/books/{id}` requires `ROLE_ADMIN`. Reads of `payments` allow `ROLE_SERVICE` or `ROLE_ADMIN`.
- **Stateless.** No sessions, CSRF disabled for the JSON APIs.

Current state:
- No Spring Security dependency and no user model exist.
- `POST /api/orders` is open and orders carry no owner.
- Services are modules of the root `pom.xml`, each with its own `application.yml` and Flyway migrations. `docker/postgres/init.sql` creates the databases.

Not built in A1 to A6: roles, service-to-service auth, refresh tokens, RS256. They are tasks A7 to A10. Other items are noted in "Later".

## Tasks
### Phase 1: `auth` service
**A1. `auth` module skeleton**
- Add module `auth` to the root `pom.xml`, copying the structure of `payments` (package `com.github.ashez2000.bookstore.auth`, `AuthApplication`, `application.yml` with port 8083 and `spring.application.name: auth`).
- Dependencies: `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-boot-starter-security`, `spring-boot-starter-oauth2-resource-server` (brings the Nimbus JOSE classes used for encoding), `spring-boot-starter-validation`, Flyway, PostgreSQL driver. Reuse whatever the other services inherit from the root pom.
- Add `CREATE DATABASE auth;` to `docker/postgres/init.sql`. For an existing volume, create it by hand (`docker compose exec postgres psql -U <user> -c "CREATE DATABASE auth"`) or recreate the volume.
- Add the `auth` datasource to `application.yml` like the other services.
- Done when: `mvn -q package -DskipTests` passes and `auth` starts on 8083 with `/actuator/health` `UP`.
- Commit: `Add auth module skeleton`

**A2. Users table and registration**
- Migration `V1__create_users.sql`: `users(id uuid pk, email varchar unique not null, password_hash varchar not null, created_at timestamptz not null)`.
- `User` entity, `UserRepository.findByEmail`, `AuthService.register`.
- `SecurityConfig`: `PasswordEncoder` bean (BCrypt), stateless, CSRF off, permit `/api/auth/**` and `/actuator/health`, deny the rest.
- `POST /api/auth/register` with validation (`@Email`, password 8 to 72 characters). A duplicate email returns 409. The response never contains the hash.
- Done when: registering returns 201, registering the same email again returns 409, and the database row holds a BCrypt hash (`$2a$...`).
- Commit: `Add user registration`

**A3. Login and JWT issuing**
- `JwtConfig`: `JwtEncoder` bean built from `app.jwt.secret` (at least 32 bytes, fail on startup otherwise) and `app.jwt.ttl`.
- `POST /api/auth/login`: look up by lowercase email, check with `PasswordEncoder.matches`, issue the JWT with the HS256 header. A wrong email or wrong password returns the same 401 with the same message.
- Config: `app.jwt.secret: ${JWT_SECRET}`, `app.jwt.ttl: 1h`. Add a dev default to `start.sh` or `docker-compose.yml`, not to a committed `application.yml`.
- Done when: login returns a token, and decoding it (for example at jwt.io) shows `sub`, `email` and `exp` one hour ahead. A wrong password returns 401.
- Commit: `Add login and JWT issuing`

### Phase 2: Protect `orders`
**A4. Secure `orders` as a resource server**
- Add `spring-boot-starter-security` and `spring-boot-starter-oauth2-resource-server` to `orders`.
- `SecurityConfig`: stateless, CSRF off, permit `/actuator/health`, require authentication on `/api/**`, `oauth2ResourceServer(jwt)`.
- `JwtDecoder` bean: `NimbusJwtDecoder.withSecretKey(...).macAlgorithm(MacAlgorithm.HS256)` using the same `app.jwt.secret`.
- The saga callbacks `orders` receives from other services, if any, must stay reachable. Check `ReplyListener` and `HttpSagaTransport`: they are in-process today, so no extra rule should be needed.
- Update existing tests: use `spring-security-test` (`jwt()` request post-processor) where they call the controller.
- Done when: `POST /api/orders` without a token returns 401, with a token from `auth` returns the normal result, and with a tampered or expired token returns 401.
- Commit: `Require JWT on orders API`

**A5. Store the user id on orders**
- Migration `V<next>__add_order_user_id.sql`: add nullable `user_id uuid` to `orders`. Existing rows stay null.
- `OrderController` reads `@AuthenticationPrincipal Jwt jwt`, passes `UUID.fromString(jwt.getSubject())` to `OrderService`, which sets `Order.userId`. The client does not send it.
- Done when: an order created with a token has that user's id in the `orders` table.
- Commit: `Record the user on each order`

### Phase 3: Docs
**A6. Docs**
- Add a short "Auth" section to `README.md`: the new service and port, the two endpoints, `JWT_SECRET`, and a curl example (register, login, create order with `Authorization: Bearer <token>`).
- Mark all tasks in the Progress list.
- Done when: the README steps work from a clean checkout.
- Commit: `Document auth`

### Phase 4: Roles
**A7. Roles and admin-only book creation**
- Migration in `auth`: add `role varchar not null default 'USER'` to `users`. Allowed values: `USER`, `ADMIN`.
- Registration always creates `USER`. The first admin is set by a migration or a manual SQL update, never through the API.
- `auth` adds a `roles` claim (for example `["ROLE_USER"]`) to the JWT.
- Every resource server maps that claim to authorities with a `JwtAuthenticationConverter` (`setAuthoritiesClaimName("roles")`, `setAuthorityPrefix("")`).
- Add Spring Security and the JWT resource server to `books` (reuse the A4 config and `JwtDecoder`). In this task only book creation is restricted: `POST /api/books` requires `ROLE_ADMIN`. Other `books` endpoints stay as they are until A8.
- Done when: a `USER` token gets 403 on `POST /api/books`, an `ADMIN` token gets 201, and no token gets 401.
- Commit: `Add roles and restrict book creation to admins`

### Phase 5: Service-to-service security
**A8. Secure `books` and `payments`**
- Decide first, then record the choice in "Decisions":
  - **Forward the user token.** `orders` copies the incoming `Authorization` header onto its calls to `books` and `payments`. It is simple and keeps the user identity. It fails if the saga ever runs without a request (retries, Kafka, background jobs), and a token can expire mid-saga.
  - **Service credential.** `orders` gets its own token (OAuth2 client credentials, or a long-lived JWT with `sub=orders` and `roles=["ROLE_SERVICE"]` issued by `auth`) and uses it for internal calls. It works without a user request and fits the planned Kafka transport.
  - Recommended: service credential, because the saga is built to leave the request thread later.
- `books` and `payments`: add the resource server. Require authentication on `/api/**`. Internal endpoints (reserve, confirm, release, charge) require `ROLE_SERVICE`. Public reads on `books` may stay open or need `ROLE_USER`. Permit `/actuator/health`.
- `orders`: add a `RestClient` interceptor in `HttpClientConfig` that attaches the chosen token. Keep building the client from the injected `RestClient.Builder` so tracing still works.
- Done when: calling `books` or `payments` internal endpoints without a token returns 401, with a user token returns 403, and a full order through `orders` still ends `CONFIRMED`.
- Commit: `Secure books and payments`

### Phase 6: Refresh tokens
**A9. Refresh tokens and logout**
- Shorten the access token lifetime to 15 minutes.
- Migration in `auth`: `refresh_tokens(id uuid pk, user_id uuid fk, token_hash varchar unique not null, expires_at timestamptz not null, revoked boolean not null default false, created_at timestamptz not null)`.
- Login returns `{accessToken, refreshToken, expiresIn}`. The refresh token is a random 256-bit value. Only its SHA-256 hash is stored. Lifetime 7 days (`app.jwt.refresh-ttl`).
- `POST /api/auth/refresh` `{refreshToken}`: if valid and not revoked, revoke it and return a new access and refresh token (rotation). If a revoked token is presented again, revoke all tokens of that user.
- `POST /api/auth/logout` `{refreshToken}`: revoke it. Access tokens stay valid until they expire (at most 15 minutes).
- Done when: refresh returns new tokens, reusing the old refresh token returns 401, and after logout the refresh token no longer works.
- Commit: `Add refresh tokens and logout`

### Phase 7: Asymmetric keys
**A10. RS256 and JWKS**
- `auth` holds an RSA key pair (2048 bit). Load it from a PEM path or env (`JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`). For local dev, generate on startup only when no key is configured, and log a warning. Give the key a `kid`.
- `auth` signs with RS256 (`NimbusJwtEncoder` with an `ImmutableJWKSet`). It exposes `GET /.well-known/jwks.json` with the public key only (permitted without auth).
- `orders`, `books`, `payments`: replace the HMAC decoder with `spring.security.oauth2.resourceserver.jwt.jwk-set-uri: http://localhost:8083/.well-known/jwks.json` (or `NimbusJwtDecoder.withJwkSetUri`). Remove `app.jwt.secret` from these three. Only `auth` keeps key material.
- Remove `JWT_SECRET` from `docker-compose.yml`, `start.sh` and the README.
- Key rotation is manual: publish both keys in the JWKS, switch the signing key, then remove the old one after the access token lifetime.
- Done when: all services accept tokens signed by `auth`, a token signed with another key is rejected with 401, and `grep -r app.jwt.secret` finds nothing outside `auth` history.
- Commit: `Switch JWT to RS256 with JWKS`

## Later
- Rate limiting and lockout on login.
- Email verification and password reset.
- Put an API gateway in front and validate tokens there.
- Automatic key rotation.
