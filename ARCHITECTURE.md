# Feature ownership

whenigetamo helps someone capture a task, choose its next decision, track handoffs, and return when something needs attention. One root Maven project builds a Spring Boot application. Each feature owns its Spring MVC routes and j2html views. HTMX enhances forms, search and background updates.

## Capability map

| Package | Owns | Entry points for other capabilities |
| --- | --- | --- |
| `tasks` | Capture, goal and step changes, decisions, handoffs, closure, history, command receipts, proposal revisions and step research lifecycle | `Tasks.create/change`, `TaskQueries`, `TaskEdits.changeEvidence`, `SuggestionQueue` |
| `attention` | Ranking, applicable dates, due follow-ups and next-step summaries | `AttentionQuery`, `AttentionSource` and immutable `TaskSnapshot` inputs |
| `documents` | Private PDF originals, extracted text, selected excerpts and document pages | HTTP routes at `/documents/{id}`; implementation stays package-private |
| `suggestions` | Eligible model context, credential screening, proposal validation and model generation | `SuggestionGenerator` provider port; the worker consumes `tasks.SuggestionQueue` |
| `feedback` | Pilot observations and the feedback page | HTTP routes at `/review`; reviewed proposals come through `SuggestionQueue` |
| `platform` | Page shell, HTML helpers, application-error mapping, database backups | Web shell helpers and backup operation |
| `shared` | Scalar input validation, application errors and command fingerprints | Policy-free utilities only |

Research is deliberately a task subfeature in the flat `tasks` package. Choosing a result completes a task step and records evidence within the same transaction. A separate research module would add a boundary across that invariant without a current operational benefit. `ResearchJobs` handles available commands; `ResearchStore` persists searches; `StepResearch` runs the job lifecycle; `ResearchProvider` isolates the remote service. It never receives a `Tasks` service to call back into.

## Package tree

```text
src/main/java/life/fmy/
  Pilot.java
  tasks/
    Tasks, TaskQueries, TaskEdits, TaskController
    TaskPageController, TaskDetailView, TaskForms
    TaskStore, DecisionChoices, SuggestionQueue
    ResearchJobs, ResearchStore, StepResearch
    ResearchProvider, OpenAiResearchClient
  attention/
    TaskListController, TaskListView
    AttentionQuery, AttentionPolicy, AttentionSource, TaskSnapshot
  documents/
    Documents, DocumentController, DocumentStore, PdfTextExtractor
  suggestions/
    Suggestions, SuggestionWorker, SuggestionGenerator, OpenAiSuggestionGenerator
  feedback/
    Feedback, FeedbackController, FeedbackStore
  platform/
    web/PilotPage, web/ApplicationErrors
    persistence/Backups
  shared/
    Input, ApplicationError, CommandFingerprint
```

Framework-required resource directories remain in place. Existing migration files are immutable. The HTML prototype remains a self-contained interaction reference; it is not another production feature implementation.

## Dependency rules

- `attention` defines an input port and snapshots. Task queries implement that port, so attention does not import the task implementation.
- `tasks` can use `attention` contracts and shared utilities. It cannot depend on documents, feedback or suggestions. Web adapters can reuse the platform page shell.
- `documents` uses `TaskQueries.Header` to read task identity/state and `TaskEdits.changeEvidence` to join an evidence change to the task transaction. It has no access to task SQL or repositories.
- `suggestions` consumes the typed proposal queue API. It cannot query task tables. Provider adapters receive model context and return proposals; they cannot access task stores.
- `feedback` owns observation SQL and consumes a reviewed-proposal read model through the task API.
- Domain/application operations do not import HTTP, JDBC, Spring AI or `java.net.http`. Spring service and transaction annotations are retained as pragmatic application wiring.
- SQL belongs in package-private `*Store` classes. Database backups are the explicit platform exception.
- Controllers translate requests, forms, links and errors. They contain no SQL. Application errors are mapped by `platform.web.ApplicationErrors`.
- `shared` cannot depend on a feature or framework. Do not move task rules there merely because multiple callers need them.
- Views consume read models. Only web adapters use the shared page shell, j2html or HTMX. The list belongs to attention and the task detail and editor belong to tasks. Views have no network or persistence access. The browser script protects in-progress edits during polling and reports request failures.

Java package-private visibility applies to one package, not its subpackages. Keep these small slices flat. If internal subpackages become necessary, enforce access to their public implementation types with the architecture checks rather than assuming the compiler hides them.

## Transaction and compatibility invariants

Command receipts, optimistic task revisions, history entries, evidence changes and suggestion queueing must commit or roll back together. `TaskEdits` checks replay and task state before invoking a document mutation, then advances the revision within that transaction. PDF parsing failures and unknown documents leave no partial command.

Task deletion keeps the durable task ID and receipts, removes live content, and retires research. Delayed retries cannot recreate that task. Research publication checks that the job is still waiting; results arriving after cancellation are ignored. If cancellation races with provider submission, the remote handle is retained for subsequent cancellation. Provider calls remain outside publication transactions.

HAL-FORMS routes, template names, CSRF headers, fingerprints, revision headers, SQLite tables and existing migrations are preserved. The task-detail response includes `items[].answerChoices`, containing `label` and `needsStartCheck`. The client renders that metadata instead of interpreting question wording. Earlier free-text questions are classified in one tested `DecisionChoices` policy; this compatibility policy still recognises English phrases. A future change can persist explicit decision kinds without putting that inference back into the view.

Persistence rows remain private implementation details within the task slice. Cross-feature attention inputs, task headers and suggestion context use records. The feedback review feed and HAL projection deliberately remain read models rather than exposing writable domain objects. A full ORM or domain-object rewrite is not required for feature ownership.

## Migration delivered

The implementation addresses six architecture changes.

1. Closed the `Tasks.jdbc()` gateway. Introduced private feature stores, focused read APIs, and an atomic evidence-change operation.
2. Extracted attention ranking from the HTTP controller into `AttentionPolicy`, with immutable inputs and a clock-aware query.
3. Removed task dependencies on web controllers and HTTP exceptions. Hashing and validation are transport-neutral, with web error translation at the boundary.
4. Removed the `ResearchJobs.change(Tasks,...)` callback. Task commands orchestrate proposal acceptance, research start, result selection, evidence, history and revisions.
5. Separated suggestion and research provider adapters from application workflows and persistence. Preserved provider prompts and sourced-result validation.
6. Put browser views alongside their owning features. Both HTML and HAL use the same available commands, decision metadata, revisions and receipts. Browser POST forms carry a session CSRF token, unique command key and the displayed revision for edits. Search and decision polling request HTML fragments via `@HxRequest`. Successful writes redirect to a fresh page.

## Verification and regression gates

Run `mvn clean package` from the root to test and package the executable jar. The suite checks replay, stale edits, partial completion, proposal review, privacy, late results, London midnight ordering, snapshot restoration, and browser forms and fragments.

`ArchitectureTest` checks compiled dependencies for the feature graph, transport and persistence isolation, package-private stores, provider isolation and a framework-free shared kernel. It also checks that views stay clear of controllers and storage adapters. Follow [DESIGN.md](DESIGN.md) for phone and laptop checks.
