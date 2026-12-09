# Proposed Autopolis ↔ Vyom direct execution API

Status: **proposal only**. These endpoints do not currently exist in the inspected Autopolis bridge. The Vyom Inbox points to this document so the owner can review the required server-side work. Do not treat the names below as live routes.

## Ownership

- Autopolis owns the original task, acceptance criteria, dependency graph, source revision and final completion state.
- Vyom itself owns planning, execution, tool use, recovery and evidence submission.
- Vyom Factory is not the mission executor. Vyom Construction is not a workforce and must not receive synthetic agents.
- The Android APK is an untrusted client. It must not hold an Autopolis service-to-service token or directly mutate arbitrary task rows.
- Vyom mission discovery and claims exclude the Vyom Construction company/team. Vyom never creates or impersonates Construction agents.

## Task discovery contract

Proposed route:

- GET /api/v1/autopolis/vyom/tasks

Return a bounded page of eligible tasks. Each task should include:
- stable numeric source task ID and monotonic task_revision;
- title, full description, deliverable type and acceptance criteria;
- priority, dependency task IDs and blocker state;
- company ID, team ID and owner-approved target system/repository binding;
- allowed repository paths or artifact workspace;
- exact base commit/revision for code deliverables;
- required inputs, attachment references and expected artifact types;
- current claim/lease state and last execution result.

Do not make Vyom infer a writable repository or allowed path from task prose.

## Atomic lifecycle

Proposed routes:

1. POST /api/v1/autopolis/vyom/tasks/:id/claim
   - Require an idempotency key, expected task revision and Vyom agent identity.
   - Atomically claim only eligible, unclaimed tasks.
   - Return a lease ID, expiry, source revision and complete task contract.

2. POST /api/v1/autopolis/vyom/tasks/:id/heartbeat
   - Extend a valid lease.
   - Reject expired, revoked or revision-mismatched leases.

3. POST /api/v1/autopolis/vyom/tasks/:id/artifacts
   - Accept typed artifact metadata and immutable object-storage references.
   - Verify task ID, lease ID, revision, size, media type, checksum and ownership.
   - Do not trust an APK-supplied arbitrary URL as proof of upload.

4. POST /api/v1/autopolis/vyom/tasks/:id/verify
   - Record independent verifier identity, test results, checksums and acceptance-criteria evidence.
   - A model's own final message is not verification.

5. POST /api/v1/autopolis/vyom/tasks/:id/complete
   - Complete the original source task only if the lease is active, task revision matches, required artifacts exist and independent verification passed.
   - Use an idempotency key to prevent duplicate completion.

6. POST /api/v1/autopolis/vyom/tasks/:id/fail and /release
   - Record a structured blocker/failure or release the lease safely.
   - Preserve the original task and all execution evidence.

## Security and recovery

- Authenticate Vyom server-to-server with a dedicated bridge credential. Keep it only in Hermes/Autopolis server environment variables, never in Android, chat, Inbox or logs.
- Keep owner lifecycle authorization on the server. Do not expose the lifecycle admin token to the APK.
- Enforce task/repository/path scope server-side; never accept a client-supplied owner/repository/path as authorization.
- Record worker identity as Vyom itself, not a Factory worker or Construction agent.
- On app/server restart, Vyom must reconcile task ID, task revision, lease ID and artifact state before retrying.
- Expired leases must be reclaimable after a bounded timeout. Duplicate claims and duplicate artifact submissions must be idempotent.
- Unsupported deliverable types must remain blocked with an explicit reason; never mark them complete with placeholder artifacts.

## Configuration checklist

These are server-side or local configuration names, not values to paste into Inbox:

| Name | Where | When needed |
|---|---|---|
| AUTOPOLIS_VYOM_BRIDGE_URL | Hermes server | HTTPS base URL for the Autopolis bridge |
| AUTOPOLIS_VYOM_BRIDGE_TOKEN | Hermes + Autopolis servers | Server-to-server bridge authentication |
| AUTOPOLIS_LIFECYCLE_ADMIN_TOKEN | Autopolis server | Owner-authorized task lifecycle operations |
| AUTOPOLIS_GITHUB_TOKEN | Autopolis server only if its backend performs GitHub operations | Optional backend GitHub integration; not required if Vyom performs GitHub work with its own scoped credential |
| AUTOPOLIS_LLM_API_KEY | Autopolis server only if Autopolis's own agent-run path needs an LLM | Not a substitute for Vyom's model credential |

Vyom's own model provider key and its scoped GitHub credential belong in Vyom's encrypted Android credential settings if execution is performed directly by the app. Do not copy Autopolis server secrets into the app.

## Current verified gap

The inspected bridge currently offers read-only backlog discovery and a legacy POST that creates a separate Vyom Construction task. It does not implement the direct task lifecycle above. Until the server contract is implemented and verified, the Android app may sync and display the backlog, but it must not claim or complete source tasks.
