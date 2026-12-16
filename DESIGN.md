# whenigetamo design guide

Consistency throughout the app is the first design principle. Someone who has learned to recognise a due follow-up, open a task or save an edit should be able to do it on any screen. Use the same words, visual cues and control behaviour wherever the same concept appears.

## Visual character

The app should read like a well-kept paper task list. A warm page surrounds a lighter sheet. Fine rules separate rows, dark green identifies actions, and generous space around each task makes its next decision easy to scan. Align the wordmark, header controls and content to common outer edges. Keep the lowercase **whenigetamo** name and its branching-and-rejoining mark together in the main header.

| Shared colour | Value | Use |
| --- | --- | --- |
| Page / header / paper | `#F7F6F0` / `#FCFBF6` / `#FFFEFA` | Surround, header and reading surface |
| Ink / muted | `#202E27` / `#53665A` | Main text and supporting details |
| Green | `#254B38` | Task links, primary controls and active navigation |
| Line | `#D7DBD1` | Thin boundaries between related sections or rows |
| Sage / amber | `#EDF2E7` / `#F6EFDB` | Quiet emphasis and warm attention surfaces. Follow the calendar legend for suggested and due dates. |

Use Liberation Serif for reading landmarks such as month names, section headings and the task title on its detail page. Use Liberation Sans for controls, list rows and body copy. Reserve bold Liberation Mono for short section labels such as **GOAL**. The task row sets the everyday scale: a bold 19-unit title, a 16-unit next action and 13-unit supporting text.

## Patterns to reuse

- **Task list.** Keep search and **Add task** together. Below the two-month calendar, show a single ranked list with one tappable row per task. Lead with the original wording, follow with the next action, then show handoffs and timing. Keep the same title when the user opens the row.
- **Timing.** Give each date a meaning in words, such as “Suggested” or “Follow up today”, alongside the date. Use the warm row tint and leading stripe for a due follow-up. Keep the calendar legend and task wording in agreement. Selecting a day filters the list and exposes **Show all tasks**.
- **Task detail.** Keep **Task list** within reach. Set the original wording as the heading and the editable goal beneath it. Use **Overview**, **Attachments** and **History** consistently, with an underline on the selected tab. Use distinct verbs for completing an action, dropping a goal and deleting a task. A deletion confirmation names the task, explains what will be removed and provides a way back.
- **Decision questions.** Replace “Suggestion pending” with the question and its suggested answers automatically when they are ready. After acceptance, offer the same answers as equally weighted controls alongside Other…. For earlier yes/no questions, offer Yes, No and Other…. Offer a written answer for open-ended questions. Show answered questions with the answer the owner gave. For a plan, check whether the owner needs help getting started. Ask about a booking or reply only once the owner has recorded the contact.
- **Delegated research.** Offer **Research this step** inside the current decision when public information can answer it. Show the editable search question before starting. Use **Waiting for the assistant** with a cancel action, then **Ready for your review** with a source for each choice. Record the chosen answer against that step. Remove its research controls when the step changes.
- **Controls and feedback.** Give the main action a green fill and light text. Use a paper fill and fine outline for secondary buttons, and quiet text actions for supporting navigation. Label actions with a verb and its object. Give icon-only controls an accessible name and keyboard focus a visible indicator. Keep empty, loading and error messages in the affected section and name the recovery action when one exists.

## Phone and laptop

Use the same reading order and actions at both widths. The stylesheet switches to its compact layout below 700 logical pixels. On a laptop, timing sits at the right edge of a task row. On a phone, it moves below the next action and handoffs so long text can wrap. Keep the whole row tappable, including the space around the chevron. Use the shared page inset for new views. Compact calendars use dots for date markers, with counts in each day’s accessible name.

## Applying the guide

The [page shell](src/main/java/life/fmy/platform/web/PilotPage.java) provides the header and form conventions. The [stylesheet](src/main/resources/static/pilot.css) owns colours, type, spacing, controls and focus. Reuse the [task list](src/main/java/life/fmy/attention/TaskListView.java), [detail view](src/main/java/life/fmy/tasks/TaskDetailView.java) and [task forms](src/main/java/life/fmy/tasks/TaskForms.java) as examples. Keep edits in expandable forms near the relevant content. Render the same decision or results view for the full page and its HTMX updates. The [original prototype](index.html) provides interaction history.

Review a changed screen beside its closest existing counterpart at phone and laptop widths. Try a long task title, check that focus is visible and read each status without relying on its colour. When a deliberate change introduces a reusable convention, update the shared implementation and this guide together.
