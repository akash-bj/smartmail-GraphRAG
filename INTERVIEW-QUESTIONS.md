# SmartMail Interview Questions and Answers

Use these answers as a study guide. Explain the design in your own words
instead of memorizing every sentence.

## Project overview

### 1. What problem does SmartMail solve?

It reduces the effort needed to understand and answer emails. It imports
messages from Zoho, stores them locally, and uses Gemini to produce a tone,
short summary, and suggested reply.

### 2. Explain the complete architecture.

The browser calls `MailController`. The controller delegates business work to
`EmailService`. `EmailService` uses `EmailRepository` for MySQL operations and
`GeminiService`/`ZohoService` for external APIs. Thymeleaf renders the result
as HTML.

### 3. Why did you separate controller, service, and repository?

It is separation of concerns:

- Controller handles HTTP and the view model.
- Service handles business workflows.
- Repository handles database access.

This makes the code easier to test, change, and explain.

### 4. Why use Spring Boot?

Spring Boot provides auto-configuration, embedded web server support,
dependency injection, database integration, testing support, and a standard
project structure with less boilerplate.

### 5. Why use Thymeleaf instead of React?

This project has a small server-rendered UI. Thymeleaf keeps the application
simple, avoids a separate frontend build, and is easy to deploy as one
Spring Boot JAR. React would be useful if the UI needed rich client-side
interactions or a separate frontend team.

## Spring and Java

### 6. What is dependency injection in this project?

Spring creates objects such as `EmailService`, `EmailRepository`, and
`GeminiService`, then supplies their dependencies through constructors. The
classes do not manually create their dependencies, so they are loosely coupled
and easier to test.

### 7. What do `@Controller`, `@Service`, and `@Repository` mean?

- `@Controller`: class that handles web requests.
- `@Service`: class containing application/business logic.
- `@Repository`: class responsible for persistence and database access.

They are also component-scan markers that let Spring register these classes as
beans.

### 8. What does `@SpringBootApplication` do?

It combines configuration, component scanning, and Spring Boot auto-
configuration. It starts the application and embedded server.

### 9. Why use constructor injection?

Dependencies are visible in the constructor, fields can remain `final`, and
the object cannot be created without required collaborators. It is safer and
more testable than field injection.

### 10. What is the difference between `Email` and `EmailAnalysis`?

`Email` represents the complete stored email record. `EmailAnalysis` is a
small value object containing only Gemini's three generated fields and a
completeness check.

## Database and SQL

### 11. Why use `JdbcTemplate`?

It provides connection/resource management while allowing explicit SQL. This
is useful for learning SQL and makes the exact queries visible. JPA/Hibernate
would reduce SQL but introduce an additional ORM abstraction.

### 12. How is SQL injection prevented?

Queries use `?` placeholders and parameter values passed separately to
`JdbcTemplate`. User values are not concatenated into SQL strings.

### 13. How does synchronization avoid duplicates?

`zoho_message_id` has a unique constraint. The repository uses MySQL
`INSERT ... ON DUPLICATE KEY UPDATE`, so a repeated sync updates an existing
message instead of inserting another copy.

### 14. Why are tone, summary, and reply nullable?

Synchronization happens before analysis. The email must be stored even when it
has not been analyzed yet, so those columns are empty until Gemini runs.

### 15. What indexes would you add for a large inbox?

The unique index on `zoho_message_id` already exists. For larger datasets, add
an index on `(created_at, id)` for mailbox ordering and possibly indexes for
sender or search requirements. Full-text search may be more appropriate than
`LIKE` for body searches.

### 16. What transaction concerns exist?

Each repository update is normally committed by Spring's datasource
transaction behavior. A production synchronization should consider a
transaction boundary, partial failures, and whether one failed Zoho message
should stop the entire batch.

## Gemini and external APIs

### 17. Why does the application analyze emails lazily?

It avoids spending Gemini API quota and time on messages the user never opens.
The first open triggers analysis; later opens use the cached database result.

### 18. How do you validate Gemini output?

The prompt requests three tags. The service extracts the tags with regular
expressions, normalizes the tone to the supported values, and rejects the
response if any required field is empty.

### 19. What if Gemini returns malformed output?

The service throws an explicit failure and the controller displays a friendly
unavailable message. It does not save incomplete analysis as if it were valid.

### 20. What would you improve in the Gemini integration?

Use structured JSON/schema output if supported, add bounded retries for 429 and
5xx responses, validate maximum input length, redact sensitive content when
appropriate, and add metrics for latency and failure rate.

### 21. How does Zoho authentication work?

The application sends the configured refresh token, client ID, and client
secret to Zoho's OAuth token endpoint. Zoho returns an access token, which is
used in the `Authorization: Zoho-oauthtoken ...` header for mail requests.

### 22. What is missing from the current token implementation?

The token is cached in memory but does not track expiry. A production version
should store the expiry time, refresh before expiration, and retry once after a
401 response.

### 23. How do you handle external API failure?

HTTP status codes are checked, interruptions restore the thread flag, and
failures are converted into explicit application exceptions. The UI shows a
safe message without exposing internal details.

## Web and API design

### 24. Why are all current operations `GET`?

The original Flask application used browser links for these operations. For a
production REST design, reading pages can remain `GET`, but synchronization and
re-analysis should become `POST` because they change server state.

### 25. How would you add authentication?

Add Spring Security, define users/roles, protect mailbox and sync routes, and
store user ownership on email records. OAuth login could be used if external
identity is preferred.

### 26. How would you prevent CSRF?

Use Spring Security CSRF protection and submit state-changing actions through
forms or authenticated API requests with CSRF tokens.

### 27. How would you support many users?

Add a user table, associate each email with an owner/account, isolate Zoho
credentials per user, add authentication, paginate queries, and move sync into
per-user background jobs.

### 28. How would you scale the application?

Run multiple stateless application instances behind a load balancer, keep
email data in shared MySQL, move scheduled sync to a job queue, and store
short-lived tokens in a shared secure store if required.

## Testing and operations

### 29. What tests should be written?

- Unit tests for tone normalization and Gemini parsing.
- Unit tests for HTML cleaning.
- Repository integration tests against MySQL/Testcontainers.
- Controller tests with mocked services.
- End-to-end tests for sync, open, and re-analyze flows.

### 30. How would you test Gemini without calling the real API?

Inject an HTTP client or API gateway abstraction and replace it with a fake
response in tests. Test successful XML, incomplete XML, malformed JSON, HTTP
429, HTTP 500, and interruption cases.

### 31. What should be logged?

Log route/use-case outcome, message ID, external service, status code, latency,
and a correlation ID. Never log API keys, access tokens, full email bodies, or
full prompts containing private content.

### 32. How would you monitor this application?

Track request latency, database errors, Zoho failures, Gemini failures, API
rate limits, synchronization count, and analysis success rate. Spring Boot
Actuator and Micrometer are suitable additions.

### 33. What happens when the database is unavailable?

Spring cannot initialize the datasource or repository operations fail. The
current simple application surfaces startup/request failure. A production
system should add health checks, clear operational logs, retry policy where
safe, and database monitoring.

## Scenario questions

### 34. A user clicks an email twice. How many Gemini calls occur?

Normally one. The first request stores tone, summary, and reply. The second
request sees that all three fields exist and uses the cached values.

### 35. Two sync requests run at the same time. What protects the data?

The unique Zoho message ID prevents duplicate records. Both requests may still
make external API calls, so a production version could add a synchronization
lock or job queue.

### 36. Gemini returns `tone=Very Positive`. What is stored?

The parser maps any value containing “positive” to `Positive`. The supported
stored values remain `Positive`, `Negative`, or `Neutral`.

### 37. One email has no full body from Zoho. What happens?

The service falls back to the Zoho message summary, allowing the email to be
stored rather than losing the whole synchronization batch.

### 38. How would you explain the most important trade-off?

The design favors clarity and fast implementation over production-scale
features. Server-side Thymeleaf and JDBC are easy to understand, while future
versions could introduce REST APIs, a frontend, JPA, queues, authentication,
and stronger observability as requirements grow.

## Short final answer for interviews

> “I built SmartMail with Spring Boot MVC. Zoho Mail is synchronized through
> OAuth and stored in MySQL using a unique external message ID for idempotent
> updates. When a user opens an unanalyzed email, the service sends its subject
> and body to Gemini, validates the structured response, stores the analysis,
> and renders it with Thymeleaf. The controller, service, repository, and
> integration layers are separated so the application is maintainable and
> testable.”

