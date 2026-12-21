# Amana Banking – Critical APIs for Load Testing (before UAT)

*Based on a read of the source code in `amana-banking-backend-services` (21 Dec 2026). The gateway routes, the DB pool sizes and the thread settings live on the config server (`amana-config2`), which is not in this folder, so those are listed as things to check.*

---

## 1. Summary

The platform has **about 230 endpoints across 9 services**. Load testing should focus on **about 25 of them**: the ones customers use often and the ones that move money.

**The most important thing to know:** every logged-in request goes through the gateway, which calls `POST /api/v1/auth/authorize` on the auth service. **The authorize call is the hottest code path in the whole platform**, and the code shows it does more work than intended (finding F1). If authorize is slow, every API is slow.

**Request path for one logged-in call:**

```
Mobile app ─▶ API Gateway ─▶ auth-service /authorize ─▶ Keycloak (JWKS)  ◀── every request (F1)
              (decrypt, integrity,                     ─▶ DB: user, device
               captcha on some routes)                 ─▶ Redis: session, active device
                    │
                    ▼
              target service ─▶ other services (WebClient, no timeout – F2)
                              ─▶ Bank middleware (MwClient, 3 s connect / 10 s response timeout)
                              ─▶ DB, Redis, RabbitMQ
```

---

## 2. Priority list

**P1 = must test before UAT** · **P2 = should test** · **P3 = optional**

### P1 – Must test

| # | API | Service | Why it is critical | Test type |
|---|-----|---------|--------------------|-----------|
| 1 | `POST /api/v1/auth/authorize` *(called by the gateway on every logged-in request)* | auth | Runs on **every** API call. Per request: Keycloak JWKS HTTP call (cache not working, F1), user DB read, device DB read, Redis reads/writes, user DB write every 10 s. | Load + stress (measure it through the other P1 APIs, and watch its own timing) |
| 2 | `POST /api/v1/auth/signin` | auth | Morning peak / after-salary-day peak. Keycloak password grant (password hashing is CPU-heavy on Keycloak), several DB reads/writes, device check, may trigger OTP SMS. Gateway also runs captcha / integrity checks on public routes. | Load + **spike** (many users signing in at 8–9 am) |
| 3 | `POST /api/v1/auth/refresh_token` | auth | Every open app calls it in the background. Keycloak call per request. | Load |
| 4 | `GET /api/v1/accounts/details/general` (+ `/savings`, `/terms`, `/facilities`) | accounts | First screen after login (dashboard). **Bank middleware call every time, no caching.** Also used inside every transfer for the balance check. | Load + stress (find the middleware's limit) |
| 5 | `GET /api/v1/accounts/for/*` (`own_acc_transfer`, `intra_bank_transfer`, `cefts_transfer`) | accounts | Opened at the start of every transfer screen. Middleware call. | Load |
| 6 | `POST /api/v1/fund_transfers/internal/initiate` + `/submit` | fund-transfer | Money movement. Submit = OTP verify (HTTP) → Redis lock → user details (HTTP) → limit checks (DB + Redis) → balance (HTTP → middleware) → **posting to middleware** → DB save → outbox → user details again → notification. About 6 network hops in a row. | Load + **concurrency** (same user on 2–3 devices: no double debit) |
| 7 | `POST /api/v1/fund_transfers/external/initiate` + `/submit` (CEFT) | fund-transfer | Same chain as above, plus the external CEFT network. Slowest money path. | Load + concurrency + **soak** (1–2 h) |
| 8 | `POST /api/v1/fund_transfers/own_ac/submit` | fund-transfer | Same lock + middleware posting. Very common. | Load + concurrency |
| 9 | `POST /api/v1/bill_payments/onetime/initiate` + `/complete`, `POST /api/v1/bill_payments/pay` | billPayments | Money movement, same lock pattern (`BillPaymentDebitGuard`). Peaks at month start / due dates. | Load + concurrency |
| 10 | `GET /api/v1/accounts/details/statement` | accounts | **No date-range limit and no paging** (F6). A 1-year statement is a very large response that the gateway must buffer, encrypt and send. Will hit the gateway's 256 KB buffer limit (F5). | Load with **small, medium and large date ranges** |

### P2 – Should test

| # | API | Service | Why |
|---|-----|---------|-----|
| 11 | `POST /internal/v1/otp/verify` (inside every submit), all `*/resend_otp` | auth | In every money flow. OTP SMS goes via RabbitMQ → `SmsListener` → SMS provider. If the listener runs with 1 consumer (Spring default), OTP SMS queue up during peaks (F8). |
| 12 | `POST /api/v1/auth/pin/challenge` + `/verify`, `POST /api/v1/auth/biometric/challenge` + `/verify` | auth | Alternative logins. Will be the most-used login once enabled. |
| 13 | `POST /api/v1/device_verification/verify` + `/resend_otp` | auth | Every new device / re-install. Spike after an app release. |
| 14 | `POST /api/v1/scheduled_transfers/initiate` + `/submit` | fund-transfer | Same submit chain. |
| 15 | `GET /api/v1/fund_transfers/account_profiles/list`, `GET /api/v1/bill_payments/profiles`, `GET /api/v1/bill_payments/billers`, `/categories` | fund-transfer, billPayments | Opened with every payment screen. Billers/categories have an in-memory cache, so they should be fast. Confirm this. |
| 16 | `GET /api/v1/profile`, `GET /api/v1/user_app_settingsdashboard` | auth | Loaded on app start. |
| 17 | `POST /api/v1/term_investments/create`, `POST /api/v1/accounts/savings/open/*` | accounts | Middleware + OTP. Lower volume, but long middleware calls. |
| 18 | `POST /api/v1/onboard/customer/*`, `POST /api/v1/auth/signup` | auth | Only if there is a launch / marketing campaign (sign-up spike). Rate-limited at the gateway. |
| 19 | `POST /api/v1/files/upload-request` + `/upload-complete` (+ file scanner) | common, file-scanner | Virus scanning is CPU-heavy. Low volume, but one big file should not block others. |

### P3 – Optional / low risk

- Reference data: `GET /api/v1/exchange_rates`, `/branches`, `/locations/branches_atms`, `/banks/list`, `/cefts-banks/list`, content pages. These are read-only and simple. One quick test is enough.
- Fund requests, friends/contacts, message-to-bank (customer side), logout, trusted devices.
- Admin / back-office: `manage-users/*`, `audit-trail/*`, `middleware-errors/*`, `transactions/search`, message-to-bank admin. Few users. Only check that `transactions/search` with a large `size` (it is not capped) does not overload the DB.

---

## 3. Code findings to fix or check before the load test

These are things in the code that are likely to cause problems under load. Fixing F1–F5 before testing will save time, because otherwise the first test run will just rediscover them.

| ID | Severity | Finding | Where | Suggested fix |
|----|----------|---------|-------|---------------|
| **F1** | 🔴 High | **The Keycloak public-key cache does not work.** `@Cacheable` is on a **private** method that is called from inside the same class. Spring's cache proxy cannot intercept that, so **every authorize call makes a blocking HTTP call to Keycloak's `/certs` endpoint** (and every sign-out). This adds Keycloak latency to *every* API call and multiplies Keycloak load. | `banking-services-auth/.../security/KeycloakAuthenticationService.java` line 254 (`@Cacheable` on `private PublicKey fetchPublicKeyFromKeycloak`), called at lines 214 and 244 | Keep the keys in a `ConcurrentHashMap<String, PublicKey>` field (reload when an unknown `kid` arrives), or move the method into a separate `@Component` and make it `public`. |
| **F2** | 🔴 High | **No timeouts on service-to-service calls.** All `WebClient.Builder` beans are plain `WebClient.builder()` and calls use `.block()`. If one service (for example auth) becomes slow, callers wait forever, Tomcat threads fill up, and the slowness spreads to every service. The gateway → auth `/authorize` call has no timeout either. (The bank middleware client `MwClient` *does* have timeouts: 3 s connect, 10 s response. Good.) | `*/config/WebClientConfig.java` / `AppConfig.java` in fund-transfer, billPayments, accounts, auth, common; `banking-api-gateway/.../WebClientConfig.java` | Add a `ReactorClientHttpConnector` with `responseTimeout` (e.g. 5–10 s) and `CONNECT_TIMEOUT_MILLIS`, like `MwClientFactory`. Consider a circuit breaker (Resilience4j is already in the gateway). |
| **F3** | 🟠 Medium | **Gateway prints to the console on every request.** 15 `System.out.println` calls across gateway filters (5 in `AuthorizationFilter`, 5 in `HttpMethodTransformationGetFilter`, …). Also `AuthorizationFilter` line 79 logs `gson.toJson(Mono.just(request.body()))` for every authorize call (serializes a Mono object, which is useless output). Console writes are synchronous and slow down the Netty event loop under load. | `banking-api-gateway/.../filters/*.java`, `AuthorizationFilter.java:79` | Remove them, or change them to `log.debug`. |
| **F4** | 🟠 Medium | **Gateway parses the RSA private key on every request** (`CryptographyHelper.loadPrivateKey()`), and the key is **hard-coded** in the source. | `banking-api-gateway/.../helpers/CryptographyHelper.java` | Parse once at startup. Load the key from Vault / env (Vault is already in this repo) and **rotate** it. |
| **F5** | 🟠 Medium | **Gateway buffer limit is the default 256 KB.** Request decryption and response encryption read the whole body into memory. Any response bigger than 256 KB (statement, long lists) fails with `DataBufferLimitException`. (This was reproduced on the todo test app.) | Gateway config (config server) | Set `spring.codec.max-in-memory-size` (e.g. 2–5 MB) **and** limit response sizes (F6). |
| **F6** | 🔴 High (security) / 🟠 load | **Statement API: no date-range limit, no paging, and no ownership check.** `GET /api/v1/accounts/details/statement` takes `accountNumber`, `fromDate` and `toDate` and sends them straight to the middleware. The controller does not use the caller's `cif`/`userId` (which the gateway adds), so **a logged-in customer may be able to read the statement of any account number**. Please verify this. | `banking-service-accounts/.../controller/AccountsDetailsController.java` lines 84–87, `AccountDetailsServiceImpl.java` line 74 | Check that the account belongs to the caller's CIF (as the transfer services do). Cap the range (e.g. 3–6 months) and add paging. |
| **F7** | 🟡 Check | **Debit lock waits by sleeping.** `DebitGuard.acquire()` loops with `Thread.sleep(50)` for up to **20 s**, holding a Tomcat thread. This is fine for normal traffic (the lock is per customer), but many retries from one customer, or a slow Redis, can hold many threads. | `fund-transfer-service/.../DebitGuard.java` line 163 (same in `BillPaymentDebitGuard`) | Lower `fund-transfer.debit-lock.wait-seconds` (e.g. 5 s). Watch thread usage in the concurrency test. |
| **F8** | 🟡 Check | **SMS listener concurrency.** No `concurrency` / `prefetch` setting found in the notification service code, so `SmsListener` may run with Spring's default of **1 consumer**. OTP SMS would then be sent one at a time, and OTPs arrive late during peaks. | `notification/.../listener/SmsListener.java`, config server | Set `concurrency` on the listener (e.g. `5-20`). Measure the time from OTP request to SMS sent. |
| **F9** | 🟡 Check | **DB pool and threads are not set in this repo.** HikariCP defaults to **10 connections**, while Tomcat defaults to **200 threads**. Under load, requests queue for a DB connection (30 s `connectionTimeout`). | Config server (`amana-config2`) | Check `spring.datasource.hikari.maximum-pool-size` and `server.tomcat.threads.max` for auth, fund-transfer, billPayments and accounts. Size them with the DB team. |
| **F10** | 🟡 Check | **Config server has DB debug logging on** (`logging.level.org.hibernate.orm.jdbc.bind=debug`, `show_sql=true`, `ddl-auto=update`). | `banking-config-server/src/main/resources/application.properties` lines 62–65 | Turn these off outside local development. |

---

## 4. What the load-test environment needs

These are needed before any of the P1 tests can run:

1. **Bank middleware: real UAT or a stub?**
   Transfers and bill payments **post real transactions** to the bank's middleware. Agree with the bank how much load their UAT middleware can take. To test *our* services alone, use a middleware stub (for example WireMock) that answers with fixed delays such as 300 ms or 1 s.

2. **One user per JMeter thread.**
   `ActiveDeviceGuard` allows only **one active device per customer** (Redis key `ACTIVE_DEVICE:<userId>`), and sessions are tied to a verified device. Each virtual user needs its **own test customer + device ID**, already device-verified. Use a CSV Data Set Config with e.g. 200 test users.

3. **OTP for transfers.**
   OTPs are stored as HMACs, so JMeter cannot read them from the DB. Options: a UAT-only setting that accepts a fixed OTP for test users, or a test-only endpoint that returns the last OTP for a test user. This needs a small code change, guarded so it **cannot** be enabled in production.

4. **Gateway protections in the test environment.**
   - App integrity: `app.integrity.enabled=false` in the load-test environment (the property exists)
   - reCAPTCHA: skip for the test platform (`RecaptchaProperties` supports skipped platforms), otherwise Google calls will fail or cost money
   - Certificate fingerprint check: disable or whitelist
   - Rate limiters on sign-in / sign-up: raise them, or the test will be throttled

5. **Transaction limits.**
   Daily and per-transaction limits (Redis counters in `LimitValidationService`) will stop repeated transfers quickly. Give test users a **high-limit test profile**, or reset the counters between runs.

6. **Payload encryption in JMeter.**
   Use the same JSR223 encrypt/decrypt scripts as the todo test (RSA-PKCS1 AES key + AES-256-GCM), with the **UAT gateway public key**. GET-type APIs are sent as encrypted POST (`HttpMethodTransformationGetFilter`, path-based routes on the config server).

7. **Monitoring during the test.**
   Prometheus is already in the gateway and config server. Watch:
   - Gateway: CPU, memory, `spring.cloud.gateway.requests`
   - auth-service: `/authorize` timing (http.server.requests), Hikari active/pending connections
   - Keycloak: CPU and `/certs` request count (should drop to almost zero after F1 is fixed)
   - Redis and RabbitMQ: queue depth on the SMS queue
   - Middleware: response times (`middleware.log` / MwClient)

---

## 5. Suggested test order

| Step | Test | Goal |
|------|------|------|
| 1 | **Baseline**: 1 user, all P1 APIs | Correct responses, encryption works, response times with no load |
| 2 | **Authorize test**: 50 → 200 users calling a cheap GET (e.g. `/api/v1/profile`) | Measure the gateway + authorize cost alone. Run before and after the F1 fix. |
| 3 | **Login spike**: 0 → 300 sign-ins in 60 s | Keycloak and auth DB limits |
| 4 | **Dashboard load**: sign-in → general details → accounts/for/* | Middleware limit for read calls |
| 5 | **Money flows**: initiate → submit for internal, external, own account, bill pay, at expected peak TPS | Throughput, error rate, no double debits |
| 6 | **Concurrency**: same customer submits 3 transfers at the same time | Only one debit succeeds while the lock is held, and the others get "transfer in progress" (code 3011) |
| 7 | **Statement sizes**: 1 month, 6 months, 1 year | Response size, gateway memory, 256 KB limit |
| 8 | **Soak**: realistic mix for 2 hours | Memory leaks, connection-pool leaks, outbox table growth |

**Suggested targets** (agree them with the business): 95% of read APIs < 1 s, 95% of money submits < 3 s (most of it middleware time), error rate < 1%, no double debits.

---

## 6. Not covered by this review

- Gateway route definitions, DB pool sizes, thread settings and rate-limiter values (they are on the config server, which is not in this folder)
- Real traffic numbers. The priorities above are based on what the code does, not on production statistics. If you have usage numbers for the current app, adjust P1/P2.
- Keycloak's own configuration (password hashing iterations, cluster size)
