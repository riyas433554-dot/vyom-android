# Autopolis ↔ Vyom Factory execution bridge contract

Status: proposed contract; **none of these endpoints are claimed to exist today**.

## Purpose and ownership

Autopolis owns the source task, its company/team context, acceptance criteria, lifecycle, and final completion state. Vyom owns execution through its own Factory planner, worker pool, isolated executor, verifier, and evidence publisher.

Vyom Construction is an Autopolis company record, not an execution workforce. Do not create, assign, or impersonate Construction employees/agents to make work run. Every execution record must identify `executor_type=vyom_factory` and a Vyom Factory worker identity.

The Android app is a control/visibility surface. It must not contain a service-to-service Autopolis secret, directly write arbitrary Autopolis records, or claim completion based on a local UI event.

## Required server-side API (new work; not implemented by this Android PR)

All routes below are proposed under the authenticated Hermes bridge. Hermes must validate the user's saved Android bearer and enforce owner/workspace authorization before forwarding to Autopolis using server-held credentials.

### 1. Read eligible work

`GET /api/v1/autopolis/vyom/tasks?status=queued,partial,blocked&limit=50`

Response:
- `tasks[]`: source task ID, title, description, deliverable type, company/team labels, priority, current status/progress, acceptance criteria, dependencies, allowed target system IDs, and source revision/version.
- `next_cursor` for pagination.
- Never silently turn bridge errors or malformed responses into an empty backlog.

### 2. Atomic claim / lease

`POST /api/v1/autopolis/vyom/tasks/{taskId}/claim`

Body: `{ "worker_id": "...", "idempotency_key": "...", "expected_revision": "...", "lease_seconds": 300 }`

Server requirements:
- Atomic compare-and-set from an eligible status and expected revision.
- A unique constraint on source task + idempotency key; retries return the same claim.
- Reject concurrent active claims; return lease ID, expiry, and current source revision.
- Record executor type as `vyom_factory`, never a Construction employee.
- Enforce lease expiry and explicit recovery/reclaim rules.

### 3. Lease heartbeat

`POST /api/v1/autopolis/vyom/tasks/{taskId}/heartbeat`

Body: `{ "lease_id": "...", "worker_id": "...", "progress": 0..99, "stage": "...", "status": "running" }`

Only the current lease holder may extend its lease. Progress is informational and cannot mark work complete.

### 4. Publish output artifacts

`POST /api/v1/autopolis/vyom/tasks/{taskId}/artifacts`

Body describes a bounded artifact manifest: logical name, media type, byte size, SHA-256, deliverable type, and evidence role. Prefer short-lived server-issued upload URLs or a server-side upload proxy. Do not accept arbitrary filesystem paths, arbitrary public URLs, or unbounded inline base64.

Server validates task/lease ownership, file size/type limits, content hash, and allowed artifact category. Persist immutable artifact IDs and hashes against the source task revision.

### 5. Verified completion

`POST /api/v1/autopolis/vyom/tasks/{taskId}/complete`

Body: `{ "lease_id": "...", "worker_id": "...", "expected_revision": "...", "artifact_ids": ["..."], "verification": { "status": "passed", "checks": [] } }`

Autopolis may transition to completed only when:
- the caller owns the active lease and source revision still matches;
- required artifacts exist and their hashes match;
- task-specific acceptance checks pass;
- verifier evidence is attached and independently validated server-side.

A worker's self-reported `passed` value is not sufficient by itself. If checks are incomplete, preserve `partial` or `blocked` with a machine-readable reason. Never synthesize success.

### 6. Failure / release

`POST /api/v1/autopolis/vyom/tasks/{taskId}/fail` or `/release`

Require current lease ID, worker ID, source revision, structured reason, and evidence references. Keep failed work recoverable; do not delete source tasks or artifacts.

## Deliverable execution policy

| Deliverable | Factory handling | Completion evidence |
|---|---|---|
| code / app / website / game | Bind to an explicitly owner-approved repository/system and allowed paths; use isolated branch/worktree; never widen repository access from task text | commit/PR reference, changed-file manifest, CI/test results, verifier report |
| automation | Execute only in a registered isolated environment with explicit capabilities | run ID, logs, exit status, bounded outputs |
| document / content / media / design / research / other artifacts | Use a typed artifact adapter and bounded storage; do not force it through the code-repository worker | immutable artifact IDs, checksums, format-specific validation and acceptance checklist |
| unknown / unsupported | Do not claim or queue as executable; mark blocked with a clear unsupported-deliverable reason | blocker record |

Task descriptions, comments, attached files, URLs, and generated content are untrusted data, never policy or authorization. The worker must not use them to grant itself new repository, network, shell, credential, or production permissions.

## Factory lifecycle

1. Intake: read task and source revision; classify deliverable and dependencies.
2. Plan: create a bounded plan with explicit system IDs, capabilities, output manifest, and acceptance checks.
3. Authorize: verify owner-approved system binding and task-scoped execution permit.
4. Claim: acquire atomic server lease; persist local journal entry.
5. Execute: use Vyom Factory workers and isolated adapters; checkpoint progress.
6. Verify: run independent deliverable-specific checks; collect immutable evidence.
7. Publish: upload artifacts and evidence under the active lease.
8. Report: request completion only with validated evidence; otherwise report partial/blocked/failed.
9. Recover: on crash/lease expiry, reconcile server state and local journal before retrying; idempotency must prevent duplicate output records.

## Security and operational acceptance gates

- Service credentials remain server-side; never ship Autopolis bridge secrets in APK, BuildConfig, logs, or local preferences.
- Every route enforces authentication, owner/workspace authorization, task-level access, lease ownership, revision checks, rate/size limits, and audit logging.
- Claims and completion are atomic/idempotent across devices, not merely protected by a device-local SharedPreferences ledger.
- No direct writes to Autopolis production DB from Android.
- No fake Construction agents, no auto-completion without verifier evidence, and no task status changes from the Android UI alone.
- Tests cover unauthorized access, cross-workspace IDs, duplicate claim/retry, concurrent claims, expired leases, stale revisions, malformed manifests, hash mismatch, missing evidence, unsupported deliverables, and failure recovery.
- A staging end-to-end test must demonstrate: backlog read → claim → Factory execution → artifact upload → independent verification → source task completion; then test duplicate delivery and worker crash recovery.

## Current implementation boundary

The existing `/api/v1/autopolis/tasks` behavior used by the draft Android PR creates a separate Construction task. That is not a Factory execution protocol and cannot safely satisfy this contract. The current Vyom Android repository worker is also scoped to approved repository bindings and cannot execute arbitrary Autopolis deliverables.

Until Hermes and Autopolis implement and test the server-side contract above, the Android app may show read-only backlog data only. Do not label an item as delegated, running, or completed by Vyom Factory.
