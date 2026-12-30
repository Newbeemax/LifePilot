# LifePilot v0.1.9 · AI time recognition and scheduling

In v0.1.9 the installed Windows app turns a note in English or Chinese into a single-day preview. Local AI extracts evidence and Java assigns slots. Only confirmation saves tasks and the plan. Outcomes require a separate decision.

### Scope and ownership

Open Daily plan → AI plan preview. Enter up to 1,000 UTF-16 units or use one title per line without AI. Set up to four available ranges or keep an untimed list. Manual auto-scheduling still uses Scheduler.ts.

![Call sequence from note to confirmation. Dashed lines indicate responses.](figures/Planning019-1_EN.png)

Figure 1   Call sequence from note to confirmation. Dashed lines indicate responses. · [Editable SVG](figures/Planning019-1_EN.svg)

### Component responsibilities

| Component | Input, behaviour and limits |
|---|---|
| React / Tauri | Show the note, evidence, changes and open questions. Rust validates commands and sessions. The UI receives no model key. |
| Java / Spring Boot | Capture the clock, check ownership and compute slots, capacity and conflicts. Hold no database locks during inference. |
| FastAPI / Qwen | Local Qwen3.5-4B extracts candidates. Pydantic checks structure. Only the note is sent, excluding account details, activity history and the calendar. |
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
| WINDOW | Tomorrow morning | Intersect the default morning window of 06:00–12:00 with the available hours. |
| DURATION | An hour and a half | Convert to 90 minutes. A single-day duration must be 1–1,439 whole minutes. |
| RELATIVE | In two hours | Add 120 elapsed minutes to the reference instant and convert to workspace time. |
| FLEXIBLE | Read if time allows | Treat as optional. Schedule after required tasks. |
| TENTATIVE | I might go out this afternoon | Reserve no time. Edit or skip the item at review. |

### Date and zone boundaries

Use the workspace ZoneId for “today”. The planning horizon covers today plus six days, with one selected day per confirmation. Flag out-of-range dates, overnight intervals and missing or repeated daylight-saving times. Never silently shift or split them.

## 03  Task interpretation

The model extracts tasks and supporting phrases. Java resolves dates against the reference clock and separates explicit values from estimates.

### Preview row excerpt

In Australia/Melbourne on 30 December 2026, the user selects 09:00–12:00 tomorrow. For “Finish the report by 5 pm tomorrow. It takes two hours”, 17:00 is a deadline.

~~~json
{
  "id": "p1",
  "title": "Finish the report",
  "start": "09:00",
  "end": "11:00",
  "due": "2026-12-31T17:00",
  "minutes": 120,
  "source": "USER"
}
~~~

| Field group | Validation and failure handling |
|---|---|
| Identity and source | Keep the eight-item limit. Temporary IDs distinguish same-title items. Locate evidence in the note. Unverified times cannot reserve slots. |
| Duration source | USER takes precedence over MODEL, then DEFAULT. Allow edits. Suggest 30 minutes if unknown and mark it as estimated. |
| Review | Check conflicting times, missing meeting durations or unclear dates. Edit or skip affected items. Unresolved conflicts block saving. |
| Manual edits | User edits override suggestions. Replanning preserves manual locks. Never overwrite existing tasks or merge entries by title alone. |

Acknowledge unmatched text before saving. An optional new goal groups the steps without taking its own slot.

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

Intervals are half-open. Urgency spans two hours from the first free minute. First fit can miss a global optimum. A blocked prerequisite holds back dependent steps.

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
| Insufficient time | A 120-minute task in a 90-minute gap leaves a 30-minute shortfall. Skip it or revise its scope and replan. No automatic split or deferral. |
| Fragmented time | Two 45-minute gaps cannot fit one 60-minute task. Total capacity is sufficient. Propose a different day or ask for permission to split. |
| Fixed overlap | A new 15:30–16:30 booking overlaps the meeting by 30 minutes. Show both. Keep the original and allow editing or omitting the new booking. |

## 06  Confirmation, storage and fallback

Preview and persistence are separate. Selecting a suggestion, editing constraints or recalculating creates no task. Discarding a preview creates no plan revision.

### Transaction sequence

| Stage | Behaviour and failure boundary |
|---|---|
| Generate | plan_preview calls POST /api/v1/plan-previews. Use generate then poll for inference, or manual for lines. One preview per session expires ten minutes after generation. |
| Review | replan replaces the previous token. cancel discards the preview. Regenerate after the workspace date, time zone or revision changes. |
| Confirm | confirm takes the current preview ID and token. Java rechecks ownership, revision, overlaps and the 100-entry limit in a transaction. It uses the reviewed server slots. |
| Commit | Reuse stable row keys. Resolve temporary IDs, attach steps and append the plan revision. Any failure rolls back the batch. Outcome confirmation remains separate. |
| Retry | Within the session a valid receipt acknowledges a retry without inserting again. After expiry, replacement, sign-out or restart, reload the saved day first. |

### Data and privacy

The V001 schema stores deadlines, parent links, plan slots and estimate flags. Evidence, windows, candidate constraints and receipts remain in memory. No new migration is required.

On timeout, invalid output or an offline model, retain the current note for manual entry. Keep notes and raw responses out of storage and logs. No automatic cloud fallback.

## 07  Verification and limits

All 286 automated tests passed across the UI (79), Rust (31), Java (111) and AI service (65). These cases combine rule, interface and integration coverage.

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

### Windows isolation tests

An isolated setup verified startup, restart, upgrade from 0.1.8 and recovery. Local Qwen checks covered both languages, cancellation, replanning and retry. Registry and shortcut changes were excluded.
