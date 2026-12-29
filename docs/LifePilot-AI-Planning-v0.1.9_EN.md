# LifePilot v0.1.9 · AI time recognition and scheduling

The baseline is v0.1.8. This proposal for v0.1.9 describes how to turn a note into a one-day preview. Tasks, schedules and outcomes remain unchanged until the user confirms.

### Scope and ownership

Today Qwen returns titles and users set deadlines manually. Scheduler.ts builds previews. Java checks time zones, overlaps and revisions on save. The proposed Java engine will serve both manual and natural-language planning.

![Call sequence from note to confirmation. Dashed lines indicate responses.](figures/Planning019-1_EN.png)

Figure 1   Call sequence from note to confirmation. Dashed lines indicate responses. · [Editable SVG](figures/Planning019-1_EN.svg)

### Component responsibilities

| Component | Input, behaviour and limits |
|---|---|
| React / Tauri | Show the note, evidence, changes and open questions. Rust validates commands and sessions. The UI receives no model key. |
| Java / Spring Boot | Capture the clock, check ownership and compute slots, capacity and conflicts. Hold no database locks during inference. |
| FastAPI / Qwen | Local Qwen3.5-4B extracts intent. Pydantic checks structure. Only the note and mode cross this boundary. No activity history, account or calendar is sent. |
| MySQL 8.4 | Store confirmed task and plan changes. The model has no database access. |

One structured call uses the existing adapter. Cloud fallback, agent actions and learning from personal history are outside this release.

## 02  Time semantics

A task can carry a window, a duration and a deadline simultaneously. The interpreter preserves each constraint separately.

![Normalise each phrase separately, then combine the constraints.](figures/Planning019-2_EN.png)

Figure 2   Normalise each phrase separately, then combine the constraints. · [Editable SVG](figures/Planning019-2_EN.svg)

| Signal | Input phrase | Normalisation |
|---|---|---|
| FIXED | Meeting from 3 to 4 pm | Reserve 15:00–16:00. Retain a start-only anchor and ask about missing duration. |
| DEADLINE | Submit before Friday | Constrain completion. Show the difference between “before Friday” and “by end of Friday”. Resolve ambiguity before booking. |
| WINDOW | Tomorrow morning | Intersect the configured morning window with availability for that date. |
| DURATION | An hour and a half | Convert to 90 minutes. A single-day duration must be 1–1,439 whole minutes. |
| RELATIVE | In two hours | Add 120 elapsed minutes to the reference instant and convert to workspace time. |
| FLEXIBLE | Read if time allows | Treat as optional. Schedule after required tasks. |
| TENTATIVE | Might go out later | Leave unreserved. Ask only if it affects the next action. |

### Date and zone boundaries

Use the workspace ZoneId for “today”. The proposed horizon covers today plus six days, with one selected day per confirmation. Flag out-of-range dates, overnight intervals and missing or repeated daylight-saving times. Never silently shift or split them.

## 03  Task interpretation

The model extracts tasks and supporting phrases. Java resolves dates against the reference clock and separates explicit values from estimates.

### Candidate example

The note reads “Finish the project report by 5 pm tomorrow. It should take about two hours.” The reference time is 10:00 on 30 December 2026 in Australia/Melbourne. This illustrative preview follows Java validation and has not been saved.

~~~json
{
  "id": "p1",
  "title": "Finish project report",
  "targetDate": "2026-12-31",
  "deadline": "2026-12-31T17:00:00+11:00",
  "durationMinutes": 120,
  "durationSource": "USER",
  "timeEvidence": [
    "by 5 pm tomorrow",
    "two hours"
  ],
  "needsClarification": false
}
~~~

| Field group | Validation and failure handling |
|---|---|
| Identity and source | Keep the eight-item limit. Temporary IDs distinguish same-title items. Locate evidence in the note. Unverified times cannot reserve slots. |
| Duration source | USER takes precedence over MODEL, then DEFAULT. Allow edits. Suggest 30 minutes if unknown and mark it as estimated. |
| Open questions | Conflicting times, missing meeting lengths and ambiguous dates affect only that item. Users may clarify, leave it unscheduled or remove it. |
| Manual edits | User edits override suggestions. Replanning preserves manual locks. Never overwrite existing tasks or merge entries by title alone. |

No open questions means a preview can be generated. Saving still requires explicit confirmation.

## 04  Scheduling engine and order

Reserve fixed constraints before ranking tasks. Identical inputs, reference time, workspace settings and plan revision must produce identical placements.

| Order | Component | Rule and output |
|---|---|---|
| 01 | Context | Read day, zone, availability, plan revision and task states. With no confirmed availability, return an ordered list only. |
| 02 | Reservations | Preserve existing entries, history and manual locks. Show both sides of a fixed overlap. Block conflicting writes. |
| 03 | Free intervals | Union blocked intervals and subtract them from availability. Exclude elapsed time today. Adjacent intervals may share an endpoint. |
| 04 | Eligibility | Skip closed, tentative, already scheduled and deferred items. Preserve confirmed step order. The goal consumes no slot unless selected. |
| 05 | Stable ranking | Rank urgent required deadlines, manual high priority, constrained windows, flexible work and optional items. Break ties by deadline, priority and original position. |
| 06 | Placement | Intersect free time with each window. Take the earliest continuous fit that meets the deadline. Update free intervals after placement. |
| 07 | Alternatives | Return placed, tentative, unplaced and conflicting items with reasons. Moving, shortening or splitting work requires approval. |

### Algorithm limits

Intervals are half-open [start, end). First fit is explainable and may miss a global optimum. A blocked prerequisite leaves dependent steps unscheduled.

### Components and output contract

ScheduleEngine works in minutes. PriorityStrategy ranks eligible candidates. ConflictDetector distinguishes fixed overlaps, narrow windows and fragmented time. Each unplaced item carries a reason and available actions.

Shortfall = max(0, remaining required minutes − free minutes). Deduct fixed events once. Report optional work separately and exclude it from the required shortfall.

## 05  Preview and conflict resolution

On 31 December 2026 the user is available from 09:00 to 12:00 and 14:00 to 17:00. An existing meeting occupies 15:00–16:00.

Prepare the presentation for two hours this morning. Finish the documents by 5 pm, allowing one hour. Study Java for half an hour if possible. I might go out this afternoon.

![Required work gets first choice. The meeting stays fixed. Study uses spare time. The possible outing reserves nothing.](figures/Planning019-3_EN.png)

Figure 3   Required work gets first choice. The meeting stays fixed. Study uses spare time. The possible outing reserves nothing. · [Editable SVG](figures/Planning019-3_EN.svg)

### Capacity check

Availability totals 360 minutes. The meeting leaves 300. New work takes 210, leaving 90. The document task has a deadline only, so its first free slot is 11:00–12:00.

### Overload and fragmentation

| Case | Response and choices |
|---|---|
| Too little time | Development needs 80 minutes and filing needs 40. A 90-minute gap leaves a 30-minute deficit. A keeps development and defers filing. B requires approval for a smaller 50-minute deliverable plus 40 minutes of filing. |
| Fragmented time | Two 45-minute gaps cannot fit one 60-minute task. Total capacity is sufficient. Propose a different day or ask for permission to split. |
| Fixed overlap | A new 15:30–16:30 booking overlaps the meeting by 30 minutes. Show both. Keep the original and allow editing or omitting the new booking. |

## 06  Confirmation, storage and fallback

Preview and persistence are separate. Selecting a suggestion, editing constraints or recalculating creates no task. Discarding a preview creates no plan revision.

### Transaction sequence

| Stage | Behaviour and failure boundary |
|---|---|
| Generate | Reuse short polling. Bind the preview to the session, workspace, reference date and plan revision. Ignore late responses after dismissal. |
| Review | Show evidence, estimates and reasons for omission. Revalidate relative dates after a day change, zone change or midnight. Never silently move a task. |
| Confirm | In one transaction Java locks the workspace and checks ownership, revision, eligibility, overlaps and the 100-entry limit. A stale draft requires a new preview. |
| Commit | Reuse stable row keys. Resolve temporary IDs, attach steps and append the plan revision. Any failure rolls back the batch. Outcome confirmation remains separate. |
| Retry | Return the original result for an identical batch. Reject different content under the same key. Receipt storage and retention remain implementation decisions. |

### Data and privacy

Reuse task.due_at, fixed_start, fixed_end, parent_id and plan_item times and estimated. Duration, source, windows and tentative flags begin as candidate fields. Validate upgrades, encrypted restores and rollback before persistence. This design introduces no SQL migration.

On timeout, invalid output or an offline model, retain the current note for manual entry. Keep notes and raw responses out of storage and logs. No automatic cloud fallback.

## 07  Acceptance cases and scope

These are target behaviours for v0.1.9. Results from v0.1.8 do not establish that the new cases pass.

| ID | Input or precondition | Expected result |
|---|---|---|
| T01 | “Tomorrow morning” on 31 December | Resolve the morning window on 1 January of the next year. Do not invent a fixed start. |
| T02 | “By 5 pm tomorrow, about two hours” | Keep a deadline and a user estimate of 120 minutes. Do not set 17:00 as the start. |
| T03 | Possible outing, no reliable availability | Keep the outing tentative and return an ordered list with no bookings. |
| T04 | Skipped or repeated local time, or overnight work | Show the reason, preserve the input and leave the interval unbooked. |
| T05 | Mixed example in section 5 | Keep the meeting and 90 spare minutes. Discard leaves task count and revision unchanged. |
| T06 | 120 minutes of work in 90 minutes | Show a 30-minute shortfall and two options. Rejection neither splits nor defers work. |
| T07 | One completed and one deferred step | Skip both. Preserve remaining step order and leave the goal outcome unchanged. |
| T08 | Another window updates the plan | Reject the stale revision without new rows. Reload and rebuild the preview. |
| T09 | Duplicate confirmation or interrupted write | No duplicate tasks or revisions on retry. No orphan steps after failure. |
| T10 | Timeout, fabricated time or invalid structure | Keep manual entry available. No automatic write or cloud call. |

### Parameters to settle

Default availability, the urgency threshold and receipt retention remain open. This release does not learn routines or change plans from activity history.
