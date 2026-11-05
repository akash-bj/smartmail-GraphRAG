# SmartMail Architecture

## 1. System purpose

SmartMail is a server-rendered email assistant. It synchronizes email
metadata and content from Zoho Mail, stores the messages in MySQL, and uses
Google Gemini to generate a tone, summary, and suggested reply when a user
opens an email.

The application intentionally uses a simple architecture so that each
responsibility is easy to explain:

```text
Browser
   |
   v
MailController (HTTP routes + Thymeleaf model)
   |
   v
EmailService (application workflow)
   |----------------------|
   v                      v
EmailRepository       GeminiService
   |                      |
   v                      v
MySQL                Gemini REST API

EmailService -> ZohoService -> Zoho Mail REST API
```

## 2. Technology stack

| Area | Technology | Reason |
|---|---|---|
| Language | Java 21 | Modern, stable Java LTS |
| Framework | Spring Boot 3.4 | Dependency injection and web application bootstrap |
| Web layer | Spring MVC | Clear controller-based request handling |
| View layer | Thymeleaf | Server-side HTML rendering with minimal JavaScript |
| Database access | Spring JDBC `JdbcTemplate` | Explicit SQL that is easy to learn and debug |
| Database | MySQL 8+ | Relational storage for emails and AI results |
| AI | Gemini REST API | Email analysis and reply generation |
| Email provider | Zoho Mail REST API | Inbox synchronization |
| Build | Maven | Dependency management, tests, and packaging |

## 3. Package responsibilities

### `controller`

[`MailController`](src/main/java/com/example/ai_mail/controller/MailController.java)
defines the browser routes:

- `GET /` renders the landing page.
- `GET /mailbox` renders the inbox.
- `GET /mail/{id}` selects an email and analyzes it if necessary.
- `GET /reanalyze/{id}` forces a fresh Gemini analysis.
- `GET /sync` imports the latest Zoho messages.

The controller does not contain SQL or API request construction. It coordinates
the web request and puts data/errors into the Thymeleaf model.

### `service`

[`EmailService`](src/main/java/com/example/ai_mail/service/EmailService.java)
contains the application use cases. It coordinates the repository, Gemini, and
Zoho services.

[`GeminiService`](src/main/java/com/example/ai_mail/service/GeminiService.java)
builds the prompt, calls Gemini, validates the response, and parses the
`<tone>`, `<summary>`, and `<reply>` tags.

[`ZohoService`](src/main/java/com/example/ai_mail/service/ZohoService.java)
gets a Zoho OAuth access token, calls the Zoho endpoints, and converts HTML
email content into readable text.

### `repository`

[`EmailRepository`](src/main/java/com/example/ai_mail/repository/EmailRepository.java)
is the only class that directly executes SQL. It reads emails, updates
analysis fields, and performs an upsert during synchronization.

### `model`

- [`Email`](src/main/java/com/example/ai_mail/model/Email.java) is an immutable
  database/read model.
- [`EmailAnalysis`](src/main/java/com/example/ai_mail/model/EmailAnalysis.java)
  represents the three AI output fields and validates completeness.

## 4. Request flows

### 4.1 Open mailbox

```text
Browser -> GET /mailbox
        -> MailController
        -> EmailService.findAll()
        -> EmailRepository.findAll()
        -> SELECT emails ORDER BY created_at DESC
        -> Thymeleaf mailbox.html
        -> HTML response
```

### 4.2 Open an unanalyzed email

```text
Browser -> GET /mail/{id}
        -> load email from MySQL
        -> analysis fields missing?
             yes -> GeminiService.analyze(subject, body)
                  -> Gemini REST API
                  -> parse and validate response
                  -> UPDATE emails SET tone, summary, reply
        -> reload email
        -> render mailbox.html
```

Analysis is cached in the same `emails` row. Opening the same email again does
not call Gemini unless the user chooses **Re-Analyze**.

### 4.3 Synchronize Zoho

```text
Browser -> GET /sync
        -> ZohoService obtains access token
        -> GET Zoho message list
        -> for each message:
             GET full message content
             clean HTML
             INSERT ... ON DUPLICATE KEY UPDATE
        -> redirect to /mailbox
```

The Zoho message ID is unique, so synchronization is repeatable and does not
create duplicate rows.

## 5. Database design

The schema is in [`schema.sql`](src/main/resources/schema.sql).

| Column | Purpose |
|---|---|
| `id` | Internal numeric primary key |
| `zoho_message_id` | External Zoho identifier; unique for upsert |
| `sender_email` | Sender address |
| `subject` | Email subject |
| `body` | Cleaned email body |
| `tone` | `Positive`, `Negative`, or `Neutral` |
| `summary` | Gemini-generated summary |
| `reply` | Gemini-generated suggested response |
| `created_at` | Local persistence timestamp |

The AI fields are nullable because an email can exist before it is analyzed.

## 6. Configuration

Configuration is read from
[`application.properties`](src/main/resources/application.properties).

For local learning, the current file contains the configured values. In a
real project, secrets should be supplied through environment variables or a
secret manager and should not be committed to source control.

Important configuration groups:

- `spring.datasource.*`: MySQL connection.
- `gemini.*`: Gemini model, API URL, and key.
- `zoho.*`: Zoho OAuth and account information.

## 7. Error handling

- Missing Gemini credentials cause an explicit configuration error.
- Non-success Gemini and Zoho HTTP responses become application errors.
- Incomplete Gemini output is rejected instead of being stored as valid data.
- Interrupted HTTP calls restore the thread interrupt flag.
- The UI shows a user-friendly analysis/sync message rather than an exception
  stack trace.

For production, add structured logging, retry/backoff for transient external
API errors, request correlation IDs, and centralized exception handling.

## 8. Security considerations

1. Never commit Gemini, Zoho, or database credentials.
2. Rotate credentials if they have been shared in chat, source control, or logs.
3. Use HTTPS in deployment.
4. Add authentication before exposing the mailbox publicly.
5. Validate and limit email content size before sending it to an external AI.
6. Avoid logging full email bodies or authorization tokens.
7. Add CSRF protection and use POST for state-changing operations such as sync
   and re-analysis in a production version.

## 9. Current limitations and sensible next improvements

- The access token is held in application memory and is not expiry-aware.
- Synchronization is currently triggered from a browser request.
- The app uses server-side pages instead of a separate frontend/API.
- AI output parsing primarily expects XML-like tags.
- There is no user authentication or authorization.
- The UI does not yet paginate very large inboxes.

Recommended progression:

1. Move all secrets to environment variables.
2. Add unit tests for Gemini parsing and HTML cleaning.
3. Add repository integration tests.
4. Add centralized exception handling and logging.
5. Change sync/re-analysis to POST endpoints.
6. Add scheduled synchronization with a background job.
7. Add authentication and pagination.

## 10. How to explain the project in an interview

> “SmartMail is a Spring Boot MVC application that synchronizes Zoho emails
> into MySQL and enriches them with Gemini-generated analysis. The controller
> handles browser routes, the service layer coordinates use cases, the
> repository owns parameterized SQL, and integration services isolate Gemini
> and Zoho APIs. Analysis is lazy and cached in the email row, while Zoho
> synchronization uses the provider message ID as a unique key so it is
> idempotent.”

