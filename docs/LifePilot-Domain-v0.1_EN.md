# LifePilot  /  Task domain design  v0.1
## 01   Task scheduling criteria
This supplement covers R04–R08. D01–D04 record confirmed decisions. The last column and the detailed rules below are proposed defaults for implementation and testing.
|ID|Confirmed behaviour|Proposed first release|
|---|---|---|
|D01 Subtasks|Allow one level. Tasks can stand alone or belong to one goal.|Children inherit the goal and cannot have children. When all are done, ask whether to complete the parent. It can stay open.|
|D02 Recurrence|Include recurring tasks in phase one.|Support daily and selected weekdays. Create separate tasks by local date. Allow skipping one occurrence or ending the series.|
|D03 Priority|Suggest high, medium or low. Allow overrides.|Explain suggestions. Keep overrides until the user restores automatic priority. Sorting works without a model.|
|D04 Dependencies|Warn about unfinished prerequisites and allow the user to proceed.|Offer to start the prerequisite or continue. Leave the prerequisite unchanged and ask only once per start attempt.|
### Fixed events and priority overrides
The recurrence rule generates a task and its children for each scheduled date. A manual priority overrides the suggestion based on the deadline. When a new meeting conflicts with flexible work, the draft preserves the meeting and reschedules the flexible tasks.
A deferred prerequisite permits a dependent task to start after a prompt. For pending checks, the assistant asks, “The figures are still unchecked. Check them first or continue?” Continuing starts the task without sending an email. Completion leaves the next occurrence intact.
### Scheduling order
Reserve fixed events, then check deadlines and uninterrupted time. Break ties by effective priority and put prerequisites first where possible. Default to medium, suggest high for overdue tasks or those due today, and low for optional tasks without a deadline. Show any shortfall and alternatives. Replace the plan only after confirmation.
## 02   Task lifecycle
![Figure 1. Task states and user actions](figures/Lifecycle_EN.png)
Figure 1. Users can complete or cancel a task from any of the four open states. Both Pending boxes represent the same state. “Any open state” is shorthand for a transition source.
### State and transaction boundaries
Pending tasks can start, active tasks can pause, and paused or partially completed tasks can resume. Users may mark any open task partially complete, complete or cancelled. Keep remaining work after partial completion. Explicitly reopen closed tasks to return them to pending. Dismissing a reminder, timer expiry and deferral never imply completion.
Commit the outcome, task state, session closure and withdrawal of queued reminders together. Refresh after commit and recheck state before delivery. Show open children when closing a parent and leave their states unchanged.
### Actions that leave the task state unchanged
Deferring moves a plan item. Dismissing a prompt ends that prompt. Skipping an occurrence records an exception. None of these actions confirms an outcome.
Resuming a partially completed task on another day creates a session under the original task ID. Reopening a completed task restores Pending and retains previous outcomes.
## 03   Core domain model
![Figure 2. Task relationships within one account](figures/Domain_EN.png)
Figure 2. Arrows indicate relationship direction. The label 0..* means zero or more and 0..1 means at most one. Each dependency links two distinct tasks, a prerequisite and a successor.
### Tasks, plan items and sessions
A task may exist without a goal or originate from a recurring rule. Plan items on different days may reference the same task after rescheduling. Sessions record actual work intervals.
Priority appears as a task attribute. Activity can exist independently of sessions and requires consent. The diagram shows task prompts only. Silence creates no user feedback.
## 04   Data constraints and recurrence
### Records within one account
|Object|Relationships and constraints|
|---|---|
|Goal / Task|Each task has at most one goal. Its parent_id must reference a root task in the same account. Nesting creates no dependency.|
|RecurrenceRule|Store time zone, cadence, date range and child templates. The rule ID and original date uniquely identify each root occurrence, even after rescheduling.|
|TaskDependency|Store prerequisite and successor IDs. Reject duplicates, self-links and cycles. Resolve template links within the same occurrence.|
|TaskPriority|Store the suggestion, reason and optional override separately. Use the override when present and the suggestion otherwise.|
|DailyPlan / PlanItem|Keep one current version per day and retain past versions. Items reference tasks. A task may appear on several days.|
|TaskSession / Outcome|Allow multiple sessions or confirmation without a timer. Reopening adds a record and preserves earlier outcomes.|
|Intervention / Feedback|Allow at most one response per prompt. Distinguish silence from refusal. Activity may lack a session. Manual use works without monitoring.|
### Recurrence exceptions
Keep a skip record across restarts. Ending a series affects only future unstarted occurrences. A single edit leaves the template intact. After days offline, generate today’s occurrence only and offer missed dates for optional recovery.
## 05   Storage choices and acceptance tests
Use one schema per account on local MySQL 8.4. Start the service before use. Registration is separate. Users with valid offline access can manage tasks without a network connection.
|Storage|Capabilities|Risks and gaps|
|---|---|---|
|Memory only|Create tasks, preview plans and show reminders in one run.|Exit or crash loses tasks, skips, exclusions and feedback. Plan recovery, history transfer and cross-day adaptation are unreliable.|
|Plain JSON|Save between runs, demonstrate features and export records.|Interrupted overwrites or partial updates across files require custom atomic replacement, locking, deduplication, integrity checks, migrations and consistent backups.|
|Local MySQL|Transactions group changes, unique keys prevent duplicates and indexes support history queries.|Test migrations, permissions, recovery and full disks. Pause writes on service failure.|
### Failure behaviour
If opening fails, offer retry or restore and preserve the original file. Suspend monitoring if consent or exclusions cannot be read. On write failure, retain the draft on screen and show it as unsaved. Device loss and corruption still require independent backups.
### First release acceptance tests pending execution
|ID|Action|Pass condition|
|---|---|---|
|T01|Add a child to a subtask, then finish all children.|Reject the third level. Wait for the user to confirm the parent.|
|T02|Restart twice today, skip today and restart again.|No duplicates or restored skips. The next occurrence appears normally.|
|T03|Set low manually, then recalculate on the due date.|Keep low. Restoring automatic priority shows high and the reason.|
|T04|Proceed with an unmet prerequisite and add the reverse link.|Allow the start, leave the prerequisite unchanged and reject the cycle.|
|T05|Simulate a full disk during completion and restart.|No partial commit. Outcome, session and reminders agree.|
|T06|Make privacy settings unreadable and switch accounts.|Stop collection and hide all previous account tasks and cached data.|
