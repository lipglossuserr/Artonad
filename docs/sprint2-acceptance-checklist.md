# Artonad Sprint 2 Acceptance Checklist

Status: Pending collective verification

## Platform and Security

- [x] Dev2 independent implementation.
- [x] Selected combined regression suite: 154 tests passed.
- [x] Responder profile integration.
- [x] OpenAPI structural validation at previous checkpoint.
- [x] Docker configuration validation.
- [x] Secret and local artifact exclusion.
- [ ] All four roles can authenticate against integrated backend.
- [ ] Public signup creates TOURIST only.
- [x] ADMIN can create professional accounts.
- [ ] Invalid or expired JWT returns 401.
- [x] Wrong-role access returns 403.
- [ ] Service-level ownership restrictions verified.
- [x] Clean migrations V1-V9 succeed.
- [x] Existing Sprint 1 database upgrade succeeds.
- [x] Full Maven regression suite passes.
- [ ] GitHub CI passes.

## Original Sprint 2 Backlog

Baseline: PBI-026 through PBI-038, 64 story points.

- [x] Responder-specific access.
- [x] Capability-aware responder profiles.
- [ ] Availability management.
- [x] Eligible responder recommendations.
- [x] Assignment creation.
- [x] Concurrent dispatch prevents double booking.
- [x] Staff assignment and reassignment.
- [x] Responder assignment inbox.
- [ ] Acceptance and decline.
- [ ] One-tap mobile acceptance.
- [x] Assignment notifications.
- [x] Consistent incident state.
- [ ] Real end-to-end dispatch demonstration.

Do not mark a PBI done until its relevant acceptance
criteria and integrated workflow are verified.

## Successful Emergency Workflow

- [x] Tourist submits real SOS.
- [ ] Incident appears on the staff dashboard.
- [x] Eligible recommendations are correctly ordered.
- [x] Coordinator dispatches a responder.
- [x] Responder receives assignment notification.
- [x] Responder accepts.
- [x] Responder progresses to EN_ROUTE.
- [x] Responder progresses to ON_SCENE.
- [x] Assignment becomes COMPLETED.
- [x] Incident becomes RESOLVED.
- [x] Responder becomes available when appropriate.
- [x] Reporter receives resolution notification.
- [x] Timeline reflects persisted audit events.
- [x] Analytics reflect actual records.

## Failure and Concurrency Scenarios

- [ ] Unavailable responder cannot be assigned.
- [ ] Wrong-capability responder cannot be assigned.
- [ ] No eligible responders returns an empty list.
- [ ] Concurrent assignment attempts cannot double book.
- [ ] Invalid transition returns conflict.
- [ ] Responder declines and staff assigns an alternative.
- [ ] Pending cancellation without reason succeeds.
- [ ] Accepted cancellation without reason is rejected.
- [x] Reassignment is atomic.
- [ ] Unauthorized incident access is rejected.
- [ ] Unauthorized assignment access is rejected.
- [ ] Duplicate actions do not corrupt state.

## Notification and Escalation

- [x] Automation enabled in demonstration environment.
- [x] Actual domain events reach notification consumer.
- [x] Notification recipients match the contract.
- [ ] Overdue assignment creates escalation history.
- [x] Staff receives overdue alert.
- [ ] Repeated polling does not duplicate notification.
- [ ] Acceptance versus escalation race is safe.
- [ ] Notification read state persists.
- [ ] Users cannot access another user's notifications.
- [x] Backend restart preserves operational records.

## Resource Inventory

- [x] V8 migration succeeds.
- [x] Resource registration succeeds.
- [ ] Owner can list and update own resources.
- [ ] Staff can list and filter resources.
- [ ] Invalid quantities are rejected.
- [ ] Unauthorized modifications are rejected.
- [ ] Concurrent quantity updates preserve constraints.
- [ ] Verified and pending fixtures demonstrated.

Resource verification mutation API is stretch for S2.

## Analytics

- [x] V9 migration succeeds.
- [ ] Summary metrics match known fixture totals.
- [x] Workload metrics match persisted assignments.
- [ ] Invalid date range returns HTTP 400.
- [ ] Date boundaries are correct.
- [ ] Empty results and null averages are handled.
- [ ] Non-staff access is rejected.

## Mobile and Web

- [ ] Physical phone connects to integrated backend.
- [ ] Staff web application connects successfully.
- [ ] ADMIN and COORDINATOR routing works.
- [ ] TOURIST and RESPONDER routing works.
- [ ] Login, logout and session expiry are handled.
- [ ] GPS permission and network failures are handled.
- [ ] Loading and empty states are visible.
- [ ] Duplicate submissions are prevented.
- [ ] Conflicts refresh actual server state.
- [ ] Notifications and progress update without reload.

## Release and Handover

- [ ] All owners provide reviewed commits or PRs.
- [ ] Shared demo account IDs confirmed.
- [ ] Resource and analytics fixture results confirmed.
- [ ] Updated contract acknowledged by API consumers.
- [ ] Final backend URL communicated.
- [ ] Reproducible demo setup verified.
- [ ] Final integration defects resolved.
- [ ] Backlog updated using actual test evidence.

## Deferred Scope

FCM, automatic reassignment, duplicate detection,
volunteer coordination, resource allocation, advanced
analytics and AI remain outside mandatory S2 completion.
