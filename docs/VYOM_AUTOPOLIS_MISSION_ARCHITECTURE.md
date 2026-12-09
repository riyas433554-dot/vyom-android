# Vyom autonomous Autopolis mission

Status: phase 1 Android Inbox and read-only backlog intake; **not an end-to-end autonomous execution implementation yet**.

## Correct ownership

- Vyom itself is the autonomous agent and orchestrator.
- Autopolis owns its source tasks, deliverables, acceptance criteria and final task status.
- Vyom Factory is a separate, currently unreliable subsystem. The Autopolis mission must not depend on Factory workers, Factory queues, or Vyom Construction.
- Vyom may use its own model, GitHub MCP connection, registered tools and task-specific execution adapters.

## Required mission loop

1. Discover unfinished Autopolis tasks and preserve their source IDs and revisions.
2. Classify each deliverable (code, app, website, game, automation, document, media, design, research, or unsupported type).
3. Resolve dependencies and identify the exact target repository/system from an owner-approved registry. Never infer write access from task text.
4. Create a bounded plan, inspect source material and acceptance criteria, and treat all task/repository content as untrusted data.
5. Execute in an isolated task branch or registered artifact workspace.
6. Run deliverable-specific tests and independent verification.
7. Publish immutable artifacts and evidence.
8. Ask Autopolis to complete the original source task only after its server validates the active claim, revision, artifacts and verification evidence.
9. Recover interrupted work by reconciling server state before retrying; never duplicate a task or invent success.

## Existing integration gaps verified on 2026-12-09

- Autopolis `api/vyom-bridge.js` currently supports GET backlog and POST creation of a separate Vyom Construction task.
- The POST route must not be used for the mission. It does not execute or complete the original source task.
- No Vyom-specific atomic claim/lease, heartbeat, artifact publication, verifier evidence or source-task completion route was found in that bridge.
- Autopolis `api/agent-run.js` is owner-authorized and dispatches Autopolis company/city agents. It is not Vyom's autonomous runtime.
- The existing Vyom GitHub MCP coding-agent implementation is coupled to Factory repository binding/path policies and the Factory worker model. It is not yet a Factory-independent Autopolis executor.
- Android can now perform a read-only GET of the existing Hermes /api/v1/autopolis/tasks bridge and parse up to 50 unfinished source tasks. It preserves the original numeric Autopolis task IDs and company/team IDs, and rejects malformed rows. The current response does not provide acceptance criteria, dependency IDs, exact target repository/path bindings or a base revision. It does not POST to the bridge, create Construction tasks, claim tasks, write artifacts or mark source tasks complete.
- The Autopolis runtime documentation names server-only configuration such as `AUTOPOLIS_LIFECYCLE_ADMIN_TOKEN`, `AUTOPOLIS_LLM_API_KEY`, `AUTOPOLIS_LLM_MODEL` and `AUTOPOLIS_GITHUB_TOKEN`. These must never be copied into the Android APK or Inbox.

## Inbox behavior

The Android Inbox stores only:
- what is missing (credential, permission, configuration, repository binding, decision or clarification);
- why Vyom needs it;
- exactly where the owner should configure it;
- an environment-variable/configuration *name*, never its value.

A notification contains only a generic message. Android notification permission remains under the owner's control; if it is not granted, requests remain visible in the in-app Inbox. Secret values must be entered directly in the destination's secure settings. The Inbox cannot accept or display secret values.

## Safety gates

- No Factory workers and no fake Vyom Construction agents for this mission.
- No service-to-service Autopolis token in the APK, chat, notifications, Inbox or logs.
- No arbitrary repository/path/network/shell permissions inferred from task descriptions.
- No merge, deploy, release, production DB mutation or destructive action without the appropriate owner authorization.
- Unsupported deliverables remain blocked with a specific reason.
- A draft PR, local file or model assertion is not proof that an Autopolis source task is complete.

## Current Android slice

This branch adds a local, bounded Inbox, deduplicated setup requests, secret-value filtering, system notifications, automatic blocker mapping and read-only Autopolis backlog sync. After a successful backlog read, Inbox records the missing server-side lifecycle API as a blocker. Vyom still does not execute Autopolis tasks or alter any backend.


## Android backlog view

The Android app renders the returned source backlog as a read-only task list with original task IDs, company/team, priority, status and bounded descriptions. The list exposes no task mutation or completion controls. Task descriptions are capped at 900 displayed characters; source IDs and company/team IDs remain visible for traceability.
