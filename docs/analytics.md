# Product analytics

Table `product_events` holds an event name, the account id and a time. There is no field for content, so no resume text, search terms or notes can be recorded.

| Event | Recorded when | Question it answers |
| --- | --- | --- |
| `ONBOARDING_COMPLETED` | A profile first becomes complete | Do people finish sign-up? |
| `RESUME_PARSED` / `RESUME_PARSE_FAILED` | An upload finishes | How often can we read a resume? |
| `JOB_SEARCH` | A search returns | Is search used? |
| `JOB_SAVED` | A job is saved | Are listings worth keeping? |
| `APPLICATION_CREATED` | Tracking starts | Does discovery lead to action? |
| `DRAFT_CREATED` | A draft is made | Is outreach useful? |
| `FEEDBACK_SENT` | A match rating is sent | Are matches rated at all? |
| `JOB_REPORTED` / `CONTACT_REPORTED` | A report is sent | Is our data wrong? |

Admins see 30-day totals and distinct accounts (`GET /api/v1/admin/metrics/events`). Events are deleted after 180 days and with the account, and are included in the data export. There is no third-party analytics and no opt-out; decide whether one is needed before public launch.
