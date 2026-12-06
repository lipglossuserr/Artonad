# Artonad - Dev2 Sprint 2 Handover

## Owner
Dev2 - Platform, Security and Automation

## Branch
dev2/sprint2-platform

## Implemented
- Existing public signup and login preserved.
- ADMIN, TOURIST, RESPONDER and COORDINATOR roles.
- Admin-only professional account creation.
- Role-based endpoint authorization.
- Response rule configuration.
- Notification inbox and mark-as-read.
- Notification ownership enforcement.
- Durable transactional event consumer.
- Duplicate notification prevention.
- Retry and dead-letter handling.
- Chronological incident timeline.
- Overdue assignment detection and escalation.

## API Endpoints

POST /api/v1/auth/login
POST /api/v1/auth/signup
POST /api/v1/admin/users
GET /api/v1/notifications/me
PATCH /api/v1/notifications/{id}/read
GET /api/v1/incidents/{id}/timeline

Refer to contract/openapi.yaml for request and response schemas.

## Migration Ledger

V1-V4: Existing Sprint 1 migrations
V5: Dev2 - Roles and response rules
V6: Dev1 - Emergency domain
V7: Dev2 - Notifications and escalation
V8: Dev5 - Resource inventory
V9: Dev6 - Analytics

V7 requires V6.
Do not apply V7 before V6 is available.

## Dev2 Database Tables

response_rule
notification
escalation
notification_event_retry

## Dev1 Dependencies

Confirm the actual V6 schema for:
- assignment
- domain_event
- incident_log
- responders.user_id

Confirm assignment status values, acknowledgement deadlines,
event recipient semantics and audit JSON keys.

Test fixtures are not production migrations.

## Automation

Enable only after successful domain integration:

ARTONAD_AUTOMATION_ENABLED=true

Notification polling: 10 seconds
Escalation polling: 30 seconds
Event retry delay: 30 seconds
Maximum recorded failures: 5
Maximum batch size: 50

Permanently failing events remain stored for investigation.
No automatic responder reassignment is performed.

## Test Results

Latest targeted Maven run: 2026-12-05.

| Test class | Passed |
|---|---:|
| AuthApiRegressionTest | 20 |
| EscalationDatabaseTest | 13 |
| DomainEventConsumerTest | 13 |
| DomainEventDatabaseTest | 13 |
| NotificationApiSecurityTest | 13 |
| NotificationRepositoryTest | 8 |
| NotificationServiceTest | 4 |
| SchedulerConfigurationTest | 2 |
| Sprint2RouteSecurityTest | 35 |
| **Total** | **121** |

0 failures, 0 errors, 0 skipped. Targeted tests use isolated PostgreSQL/PostGIS fixtures and route-security test controllers; not full merged-backend or Flyway compatibility tests. Scheduler configuration tests verify registration, not timed production execution. Concurrency tests simulate the shared lock order, not Dev1's real acceptance service.

OpenAPI is a v2.2-S2 target; validate the revised file before publishing and obtain owner confirmation before merge.

## Integration Checklist

- Confirm V6 physical schema compatibility.
- Switch existing GET /responders to Dev1 ResponderProfileService.listAll(); inspect DTO and adjust controller/service tests as necessary.
- Confirm Dev5 resource and Dev6 reporting DTOs, errors and fixtures against OpenAPI.
- Verify clean database migration sequence.
- Verify upgrade from existing Sprint 1 database.
- Enable automation after schema verification.
- Test actual assignment-to-notification workflow.
- Test overdue escalation with real assignments.
- Test concurrent acknowledgement and escalation.
- Run full repository regression tests.
- Verify mobile and web integration.

## Known Limitations

- FCM push notifications are not implemented.
- Dead-letter recovery interface is not implemented.
- Isolated fixture tests do not establish V6 compatibility.
- Full shared-backend integration remains pending.

## Security

Do not commit environment secrets, JWT secrets,
database credentials, backup files or local startup logs.

## Shared API and permissions

All paths below are relative to `/api/v1`. All protected routes require `Authorization: Bearer <token>`. Staff means ADMIN or COORDINATOR. Ownership must also be enforced in the owning service; route guards alone are not ownership checks.

| Method / path | Access |
|---|---|
| POST `/auth/login` | Public |
| POST `/auth/signup` | Public |
| POST `/admin/users` | ADMIN |
| POST `/incidents` | TOURIST |
| GET `/incidents` | ADMIN, COORDINATOR |
| GET `/incidents/{id}` | TOURIST, ADMIN, RESPONDER, COORDINATOR |
| GET `/responders` | ADMIN, COORDINATOR |
| POST `/responders` | ADMIN |
| GET `/zones` | ADMIN, COORDINATOR |
| GET `/notifications/me` | TOURIST, ADMIN, RESPONDER, COORDINATOR |
| PATCH `/notifications/{id}/read` | TOURIST, ADMIN, RESPONDER, COORDINATOR |
| GET `/incidents/{id}/timeline` | ADMIN, COORDINATOR |
| GET `/responders/me` | RESPONDER |
| GET `/responders/{id}` | ADMIN, COORDINATOR, RESPONDER |
| PATCH `/responders/me/availability` | RESPONDER |
| PATCH `/responders/me/location` | RESPONDER |
| GET `/incidents/{id}/recommendations` | ADMIN, COORDINATOR |
| POST `/incidents/{id}/assignments` | ADMIN, COORDINATOR |
| GET `/incidents/{id}/assignments` | ADMIN, COORDINATOR |
| GET `/assignments/me` | RESPONDER |
| GET `/assignments/{id}` | ADMIN, COORDINATOR, RESPONDER |
| POST `/assignments/{id}/decision` | RESPONDER |
| PATCH `/assignments/{id}/status` | RESPONDER |
| POST `/assignments/{id}/cancel` | ADMIN, COORDINATOR |
| POST `/assignments/{id}/reassign` | ADMIN, COORDINATOR |
| POST `/resources` | TOURIST, ADMIN, RESPONDER, COORDINATOR |
| GET `/resources` | ADMIN, COORDINATOR |
| GET `/resources/me` | TOURIST, ADMIN, RESPONDER, COORDINATOR |
| PATCH `/resources/{id}/availability` | TOURIST, ADMIN, RESPONDER, COORDINATOR |
| PATCH `/resources/{id}/verification` | ADMIN |
| GET `/analytics/summary` | ADMIN, COORDINATOR |
| GET `/analytics/responder-workload` | ADMIN, COORDINATOR |

Resource verification is stretch; device endpoints/FCM are deferred. Resource availability and notifications require ownership; responder assignment decisions/progress require the assigned responder. Incident reads require service-level authorization. Unknown routes are denied, with legacy compatibility exceptions.

## Client configuration and authentication

- Local base URL: `http://localhost:8080/api/v1`.
- Android emulator: `http://10.0.2.2:8080/api/v1`.
- Physical phone: reachable host LAN IP and port 8080, or verified deployed HTTPS URL. Firewall/network access must be checked.
- Login returns `{token,role,userId,name}`. JWT `sub` is the numeric account ID as a string; `role` is uppercase; expiry 24 hours. BCrypt passwords; never share secrets or password hashes.
- Signup always creates TOURIST and returns 201 text/plain. ADMIN creates RESPONDER/COORDINATOR with POST /admin/users. Password 8–72 characters and at most 72 UTF-8 bytes.
- Environment variable names: `ARTONAD_JWT_SECRET`, `ARTONAD_AUTOMATION_ENABLED`. Keep existing database configuration; do not change deployed settings without review.
- Shared demonstration fixture IDs and account links are pending Dev1, Dev5 and Dev6 handovers. IDs in OpenAPI are illustrative. Dev2 isolated fixture is `backend/src/test/resources/fixtures/dev2_domain_fixture.sql`, not a production seed.

## Integration and automation notes

V7 is present but not applied to the normal development database. Do not start the normal backend with the incomplete migration chain; V6 must be available and verified first. Use existing startup configuration and set `ARTONAD_AUTOMATION_ENABLED=true` only after integration. No automatic reassignment or FCM.

Read-only diagnostics after V6/V7 have been applied:

```sql
SELECT event_id, type, occurred_at FROM domain_event WHERE processed_at IS NULL ORDER BY event_id;
SELECT event_id, failure_count, next_retry_at, dead_lettered_at FROM notification_event_retry ORDER BY event_id;
SELECT assignment_id, status, ack_deadline_at, overdue_at FROM assignment WHERE status = 'PENDING';
```

Pending: provider commit IDs, seed commands, deployed URL, owner approvals, clean/upgrade migration tests and collective mobile/web smoke tests. No claim of full CI or deployment verification.

## Responder Integration Verification - December 5, 2026

Integration branch: dev2/sprint2-integration
Dev2 checkpoint: 83dd6ff
Reviewed Dev1 commit: a912355

### Completed

- Integrated Dev1 responder profile implementation.
- Preserved original Dev2 V5 migration.
- Resolved V5 add/add merge conflict.
- Updated GET /api/v1/responders to use ResponderProfileService.
- Preserved legacy responder fields and added userId,
  capabilityCodes, status and locationUpdatedAt.
- Updated responder controller unit tests.
- Added authenticated responder list HTTP integration test.
- Verified effective availability with active assignments.
- Verified migration upgrade through V7 in Testcontainers.
- OpenAPI specification validation passed.

### Combined Test Results

| Test group | Passed |
|---|---:|
| Original Dev2 targeted regression suite | 121 |
| Responder and capability unit tests | 9 |
| Dev1 migration and responder API tests | 23 |
| Dev2 responder HTTP integration test | 1 |
| Total | 154 |

Failures: 0
Errors: 0
Skipped: 0
Build: SUCCESS
Duration: 52.175 seconds

### Remaining Collective Integration Dependencies

- Dev1 final dispatch and cancellation implementation.
- Confirmation of cancellation reason semantics.
- Actual dispatch-to-notification event workflow.
- Dev5 V8 and Dev6 V9 integration.
- Mobile and web integration.
- Full repository regression and deployment verification.

The 154 tests represent the selected combined regression suite,
not final acceptance of every Sprint 2 module.
Regular development databases were not migrated by this verification.

## Sprint 2 Demo Preparation

### Environment

Required configuration:

- DB_URL
- DB_USER
- DB_PASSWORD
- ARTONAD_JWT_SECRET
- ARTONAD_AUTOMATION_ENABLED

Docker Compose forwards ARTONAD_AUTOMATION_ENABLED
to the backend. Default is false.

Enable automation only after the domain implementation
and migrations have been verified.

The existing PostgreSQL 18 external volume is
artonad_pg18_data. Preserve existing volumes.
Use a separate disposable database for destructive
fixture preparation and acceptance testing.

Local JVM startup must explicitly select the intended
database. PostgreSQL 18 uses host port 5434.
Docker backend uses db:5432 internally.

### Demo identities

- ADMIN: admin1, provided by V4.
- TOURIST: tourist1, provided by V3.
- COORDINATOR: coordinator1, provided by S2 fixtures.
- RESPONDER: responderN, where N is the responder ID.

Use local demonstration credentials only.
Confirm actual IDs and successful login during integration.
Create a second tourist for ownership-negative tests.

### Fixture preparation order

1. Verify migrations V1-V9 after collective integration.
2. Prepare zone/resort and responder data in a disposable database.
3. Execute backend/dev-data/s2_fixtures.sql after responder data.
4. Confirm responder account links and capabilities.
5. Apply approved Dev5 resource fixtures.
6. Apply approved Dev6 reporting fixtures.
7. Record actual account, responder, incident and resource IDs.
8. Verify logins and enable automation.

Do not execute destructive responder reseeding against
a shared or existing operational database.
TRUNCATE CASCADE can remove dependent assignment records.

Dev2 test fixtures are isolated test data, not production seeds.
Demo identities and final fixture results require owner confirmation.

### Response rule defaults

FIRE and DROWNING:
- Search radius: 5 km.
- Acknowledgement timeout: 5 minutes.
- Escalation level: 1.

### Client connectivity

Web: http://localhost:8080/api/v1
Android emulator: http://10.0.2.2:8080/api/v1
Physical phone: reachable host LAN address or deployed HTTPS URL.

Current CORS permits localhost:5173 and 127.0.0.1:5173.
Add other explicitly approved origins only when required.

## Platform Readiness Audit - December 6, 2026

Completed:

- Docker automation environment forwarding.
- Compose configuration validation with automation on and off.
- CI push trigger for dev2/sprint2-integration.
- Local environment, backup and log file exclusion.
- Correct JWT environment variable documentation.
- Existing Maven wrapper executable permission confirmed.
- Existing PostgreSQL 18 external volume confirmed.
- OpenAPI endpoint and example inventory reviewed.
- Existing local frontend CORS configuration reviewed.

Compose validation used temporary placeholder credentials.
No normal database migrations, seed executions or Docker
restarts were performed during this audit.

Full CI, actual startup, scheduler execution and deployment
verification remain pending.
