# whenigetamo

See [DESIGN.md](DESIGN.md) for the app’s visual and interaction conventions and [ARCHITECTURE.md](ARCHITECTURE.md) for feature ownership and dependency rules.

## Run the local pilot

Run `life.fmy.Pilot` from your IDE with the repository root as the working directory, or use Maven with JDK 17 or newer.

```sh
mvn spring-boot:run
```

Open [the task list](http://127.0.0.1:8187/). Spring Boot binds to loopback and uses `.local/pilot.sqlite` by default. Stop the process with Ctrl-C.

Start with the Christmas visit and building control return, then use **Add task** for a rough idea of your own. The 25 prototype examples live in the test fixtures. Use **Pilot feedback** to review suggestion corrections or record a missed capture, forgotten visit or priority that felt wrong.

Dropping a task keeps it in the list with its history. To remove an open, achieved or dropped task, open its **Overview**, select **Delete task**, then confirm. Deletion removes its steps, attachments and history from the live app. Existing database backups retain their snapshots.

### Suggestions and privacy

AI is off by default. To enable hosted suggestions, supply `SPRING_AI_OPENAI_API_KEY` through your environment and start with `FMY_CHAT=openai mvn spring-boot:run`. Set `FMY_MODEL` to select a model available to that account. The server sends eligible context for the latest queued revision of each open task. The task updates automatically when its question and possible answers are ready. Accept the question to choose an answer or write your own. The answer appears next to its question in Steps. When you agree to a proposed plan, choose whether you need help starting it or can take it from there. Use **I need help first…** to explain a missing prerequisite. The goal stays open. A failed suggestion has a retry action.

Task goals, action text, owners, deadlines, public notes and selected document excerpts can enter model context. Each note, decision and excerpt offers a privacy choice. Original PDFs, unselected PDF text, review feedback and history stay local. Pattern screening removes recognisable credentials from eligible fields. Use the privacy choice for sensitive text.

When a suggested step can be answered with public information, choose **Research this step**. Review or edit the search question, then start the search. The configured OpenAI model uses Responses API background web search. You can cancel while waiting, review sourced results, and choose one to record your answer. Completing or replacing the step retires its search.

### Durable state and recovery

Spring MVC serves j2html pages. HTMX updates the list and current decision, and submits forms with a CSRF token, UUID command key and revision for edits. The HAL-FORMS API remains available at `/api`. API clients follow named templates, send the session CSRF header and a UUID `Idempotency-Key`, and include the displayed revision in `If-Match` on task updates. A conflicting command returns HTTP 409. Accepted and edited proposals use the same action records as manual entries. Each task retains its original wording and closes only by an explicit command.

The list orders due handoffs first, actionable tasks next, future or undated handoffs after those, and closed goals last. Within a group it uses the earliest applicable date and then the durable task ID. An unscheduled actionable task appears on today’s calendar as a suggestion. Dates follow Europe/London.

The running app creates a consistent daily SQLite snapshot at `.local/backups/` and checks hourly for a new day. For a second storage device, set `FMY_BACKUPS` to its mounted directory before startup. To inspect a restore without disturbing the original, copy a snapshot to a fresh directory and run the app with `FMY_DB` pointing at that copy, `FMY_BACKUPS` pointing at a fresh backup directory and a different `SERVER_PORT`.

### Verification

`mvn test` exercises migrations, replay protection, stale edits, partial completion, model context and feedback, and SQLite backup restoration using temporary databases. The provider integration test captures a Spring AI request and supplies a synthetic response.

## Original interaction prototype

Open [the prototype](./index.html) directly in a browser. The HTML file is self-contained and runs without installation or an account. It starts with 25 tasks, including 20 generated examples.

A task keeps its original idea, an editable goal and a history of decisions. “Visit family over Christmas” can have both theatre tickets and presents attached to it. Confirming the tickets settles one part of the visit while the gifts remain open.

## Read the front page

The task list puts due follow-ups first. Each row shows the task, the next question or action, and when to revisit it. A handoff names the person and the outstanding reply. Where an estimate is available, hands-on time tells you roughly how much of **your** work remains. Open the task to adjust it.

The two-month calendar uses green counts for suggested decisions and amber counts for scheduled follow-ups. Today has a filled circle. Select a date to filter the list, then choose **Show all tasks** to clear the date filter. Browse with the arrows or swipe horizontally. The shaded holiday period runs from 25 December 2026 through 4 January 2027.

## Try the interactions

| Task | What to try | What to look for |
| --- | --- | --- |
| Visit family over Christmas | Record who needs tickets, choose a performance and booking owner, then enter a confirmation. | The next question turns to presents. The ticket decisions are still in History. |
| Return the loft paperwork | Use the sample form, record the builder request and log receipt of the completion certificate. If the follow-up is deferred, choose **Resume now** to record the reply early. Reload and reopen the task. | The certificate is recorded, the signed declaration is outstanding, and you can fill in your own contact details. |
| Arrange the boiler service | Inspect the handoff to the heating engineer. Record a reply or choose **Follow up tomorrow**. | The row shows who owes a response, a hands-on effort estimate and a yearly repeat badge. |

To try your own task, choose **Add task**, give it a title and optionally enter a goal. In **Overview**, answer the next question, defer it, or use **Waiting on someone** to record a handoff. In **Attachments**, add a file, paste a message with its source, or save a web link. Use **Close this task** when the goal is achieved or deliberately dropped and any closing actions are settled.

## Storage and prototype scope

The browser saves task state and history in local storage, and attachments in IndexedDB. Reopen the same HTML file in the same browser profile to continue. Moving the file, switching profiles or clearing browser data can affect access to saved work. Sharing the HTML and this guide shares the prototype and its examples. Personal edits and uploaded files stay in the originating browser.

Decision prompts and initial effort ranges come from scripted examples. Follow-ups use the local calendar date and appear in the interface. Repeat frequency is an editable label. Automatic repeat generation, background notifications, incoming message capture, external calendars and sending messages are outside this version. Recording a builder request as sent, for example, logs an action you took elsewhere.

## How the design evolved

The starting point was a familiar interruption: an invitation arrives, a school date comes up, or someone suggests a round of golf. You glance at it and carry on. When you next have time, you want to recognise the idea, see what has already been settled and make one useful decision. The following choices came from the brief and from trying successive versions of the prototype.

### Make the task the thing that lasts

The first version called the records “plans”. The feedback was more precise: “this is the task with the goal”. A task can exist before there is a plan. “Golf with James on 27/28th?” already gives us something worth keeping, even while the day, course and booking are open. The original wording stays in the history, and the goal can be edited as the intention becomes clearer.

The Christmas visit and loft paperwork exposed two different starting points. For the visit, someone had already researched theatre times, so asking for that research again would waste a turn. The useful question was who needed tickets. For the loft conversion, the decision to return the paperwork had already been made. Finding the original request was the smallest useful action. For a less settled idea such as painting the house, a rough cost could inform the decision to proceed. These examples shaped the use of a next question specific to the task and its current stage.

Files and messages became part of the task for the same reason. A booking reference settles a different question from a relative’s message offering to book. A builder’s certificate answers only part of a request that also asks for a signature. Keeping the evidence, decisions and outstanding steps together makes it possible to resume accurately. Closing the theatre booking leaves the presents open. Receiving one document leaves the other one visible.

### Let a realistic list shape the front page

Adding golf, the school holidays and twenty everyday examples changed the design question. With a handful of tasks it was easy to pick one and inspect its details. With 25, the first question became “what needs my attention next and what’s waiting on someone else?”

An intermediate overview put actionable work and handoffs into two groups beside a task list. Trying it prompted a clearer preference: show the list itself on the front page, with the task and decision front and centre. The result is one ranked list with a single row per task. Opening a row gives the detail its own space. A handoff stays visible on the row, and a due follow-up brings it back to the top. The loft example explains why a simple “blocked” status would lose information: the builder can owe a signature while the user can still fill in their contact details.

### Give dates context where decisions happen

Seeing a decision without a date made it hard to judge whether to deal with it now. Rows gained relative timing and a calendar date. “Suggested today” identifies a prompt the prototype proposes. A dated follow-up records when to revisit something, such as chasing the engineer. Neither establishes a deadline from an outside party.

The calendar first had its own tab. The next request was to click a day and see the work immediately, so two compact months moved above the list. December and January together show why that matters: the kids’ holidays cross the year boundary. A shaded band marks that period, while the day counts continue to mean suggested decisions and due follow-ups. A holiday can give context to a golf date without creating another task due that day. Arrows and swipes let the user look further ahead, and clearing the selection restores the ranked list.

A manual “Advance a day” control helped exercise follow-ups in early walkthroughs. Once the calendar became an everyday navigation surface, the prototype switched to the local date. The green circle now marks today inside the calendar, where it helps orient the reader. That also allowed the separate header date to go.

### Show the cost of acting and the pattern of the work

The boiler service made two missing cues apparent. A follow-up can be due today and take only a few minutes of the user’s time even if the engineer takes days to reply. The row therefore carries an editable **remaining hands-on effort** range alongside its timing. The range is a rough estimate across the work still open. A task with too little information can say so explicitly.

The same service is recognisably annual. A repeat arrow and frequency beside the title let someone spot that pattern while scanning. Frequency is editable because the user knows the arrangement. The prototype can demonstrate whether that cue is useful before deciding how to schedule the next occurrence, for example from a fixed anniversary or the actual completion date.

### Keep the navigation proportionate to one main view

The app is named **whenigetamo**. The requested mark starts as a single line, splits into five paths and rejoins at the right. The header and content share their outer edges. Search sits next to **Add task** on the right, keeping the two ways into a task close together: find one that already exists or capture a new one.

Several details were tried and then removed. “My tasks” moved from a large heading into a navigation pill before the pill itself was removed. The “By attention needed” caption also went. The final front page gives that space to the calendar and the first decision. Task details still provide a direct route back to the list.

### What a live pilot would need to prove

The original motivation includes things people forget to forward. Manually attaching a message demonstrates how it belongs to a task; it leaves automatic capture as an open question. A live pilot would need to check personal WhatsApp, ClassDojo and email separately, along with access to shared family and work calendars. The intended test is concrete: an incoming item becomes a recognisable task, the person glances at it and moves on, and the right decision resurfaces later with its context intact.
