# SmartMail GraphRAG

SmartMail helps you answer emails that depend on earlier conversations. It imports messages from Zoho Mail or a CSV file, extracts tasks and meetings, and drafts replies with citations you can check against the original messages.

For example, when someone asks “Can we move it to Friday?”, a similarity search may find several unrelated scheduling requests. SmartMail can also look up the current thread, the sender’s earlier messages and related meetings to identify what “it” refers to.

**Replies stay in draft form.** You can review and copy a reply before sending it yourself. Confirming a meeting saves it in SmartMail. You can export it as an iCalendar file for use in another calendar.

[Quick start](#quick-start) · [Configuration](#configuration) · [Ingestion](#ingestion) · [Storage](#storage) · [Retrieval and replies](#retrieval-and-replies) · [HTTP reference](#http-reference) · [Source guide](#source-guide) · [Verification](#verification) · [Troubleshooting](#troubleshooting)

## How it works

| Component | Role |
|---|---|
| Spring Boot and MySQL | Import and store messages, classify incoming mail and serve the built-in mailbox. |
| Neo4j | Index email embeddings and connect messages to people, threads, topics, tasks and meetings. |
| FastAPI and CrewAI | Optionally run a Python workflow for triage, research, drafting and review. Spring Boot can also draft replies directly. |
| React and TypeScript | Provide an optional interface for exploring the inbox, graph and analytics. |

With Neo4j enabled, you can compare two retrieval modes on the same email. **Flat RAG** finds messages with similar embeddings. **GraphRAG** adds context from relationships in the graph. Both modes provide evidence for the draft.

## Quick start

Start with the built-in mailbox. You need **JDK 21** and **MySQL**. The Maven wrapper downloads Maven 3.9.11 on first use. The commands below assume a Bash shell. On Windows, use `mvnw.cmd` for Maven commands.

```sh
git clone https://github.com/akash-bj/smartmail-GraphRAG.git
cd smartmail-GraphRAG
chmod +x mvnw start-all.sh
```

### Configure the mailbox

Create a MySQL database named `smartmail` and a user with permission to read, write and update its schema. Set `DB_URL` if your database uses a different name or host.

Create a private `.env` file next to `pom.xml` and replace the placeholders. Keep this file out of version control.

```dotenv
DB_USER=smartmail_user
DB_PASSWORD=<mysql-password>
APP_USERNAME=<mailbox-login>
APP_PASSWORD=<mailbox-password>
```

### Import your first email

```sh
./mvnw spring-boot:run
```

Open the [mailbox](http://localhost:8080/mailbox) and sign in with `APP_USERNAME` and `APP_PASSWORD`. Leave Neo4j disabled for this first check. Save the following as `demo.csv` in UTF-8 and upload it through the mailbox.

```csv
message_id,sender_email,subject,body
demo-001,notifications@example.org,Build notification,This is an automated notification.
```

Open **Build notification**. The local rule should classify it as `GENERAL`, assign the topic `Automated Alert` and skip one model call. This example works without an API key.

To try model-based classification and drafting, add `NVIDIA_API_KEY=<your-key>` to `.env` for the default provider and restart Spring Boot. Choose **Load 200 sample emails** to import the [synthetic mailbox](datasets/corporate_emails_200.csv). The import runs synchronously and can make many model calls. For a GraphRAG demo, [enable Neo4j](#enable-the-graph) before importing.

Use synthetic data for demos. Model and embedding providers may receive email content. Check your provider settings before importing private mail.

For a packaged backend, run `./mvnw package` and then `java -jar target/ai-mail-0.0.1-SNAPSHOT.jar`. Maven includes the templates, static resources and sample CSV in the JAR. The React build and Python service have their own launch commands.

### Start all three local services together

Stop the standalone Spring Boot process first. From the project root, run

```sh
./start-all.sh
```

The script starts Spring Boot, the Python agent service and the React development server together. Open [the React workspace](http://localhost:5173). Press **Ctrl+C** in that terminal to stop all three. It installs the frontend or Python dependencies if their local environments are missing. Java, Node.js, Python 3.10–3.13 and the Maven wrapper must be available. MySQL must already be running and configured; Neo4j is optional unless graph features are enabled. The script loads settings from the root `.env` for Spring Boot, and the Python service reads that file itself.

### Enable the graph

Use a Neo4j server that supports vector indexes, `db.index.vector.queryNodes`, `SHOW VECTOR INDEXES` and scoped Cypher subqueries such as `CALL (root) { ... }`. Configure the values below and restart Spring. The database user needs schema creation and data read/write access. Configure an embedding model with the same vector dimensions as the index.

```dotenv
NEO4J_ENABLED=true
NEO4J_URI=bolt://localhost:7687
NEO4J_USERNAME=<graph-user>
NEO4J_PASSWORD=<graph-password>
```

Reimport the CSV or sync the messages again after enabling the graph. Projection runs during ingestion. Existing SQL rows become searchable in Neo4j as they are replayed. Open [the dashboard](http://localhost:8080/dashboard) to inspect nodes, edges and analytics.

### Run the React workspace

Use Node.js 20.19+ on the 20.x line or 22.12+ and npm. Leave Spring running on port 8080. In another terminal run the following.

```sh
cd frontend
npm ci
npm run dev
```

Open [the React workspace](http://localhost:5173). Both interfaces use the Spring login. Vite proxies `/api`, `/login`, `/logout`, `/mailbox`, `/mail` and `/sync` to Spring. It maps `/sidecar-health` to the sidecar's `/health`, using the Vite process's `CREWAI_URL` or `http://localhost:8001`. Development uses strict port 5173. For a local production-build preview, run `npm run build` then `npm run preview` in this directory. Serving `dist/` separately requires equivalent routing and session-cookie handling.

### Run the CrewAI sidecar

Use Python 3.10–3.13. Configure the graph URI, database credentials and a chat provider in the root environment or root `.env`. The Python process requires an explicit `NEO4J_URI` to connect. Launch it in a separate terminal.

```sh
cd agent-service
python -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements.txt
python -m uvicorn main:app --host 127.0.0.1 --port 8001
```

Check `curl http://localhost:8001/health`. A connected graph yields `{"status":"ok","neo4j":true}`. This checks a database read. Model credentials are exercised when a request needs the model. The sidecar exposes its own FastAPI endpoints without Spring's authentication, so the local launch binds to loopback.

## Configuration

Spring reads the defaults below from [application.properties](src/main/resources/application.properties). The application is named `ai-mail`, listens on 8080 and disables JPA open-in-view. Blank credential defaults allow optional integrations to stay unused. Spring checks both application credentials at startup.

| Environment variable | Default | Use |
|---|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/smartmail?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC` | MySQL Connector/J connection |
| `DB_USER`, `DB_PASSWORD` | `smartmail_user`, blank | Database account |
| `APP_USERNAME`, `APP_PASSWORD` | both blank | Required single in-memory user, BCrypt-encoded at startup, role `USER` |
| `NVIDIA_BASE_URL` | `https://integrate.api.nvidia.com/v1` | Default OpenAI-compatible API root |
| `NVIDIA_API_KEY`, `NVIDIA_MODEL` | blank, `nvidia/nemotron-3.5-bolt-e4b` | Default chat credentials and model |
| `NVIDIA_MAX_TOKENS`, `NVIDIA_MAX_BODY_CHARS` | `1024`, `6000` | Java chat output budget and body excerpt length for analysis, extraction, indexing input and retrieved excerpts |
| `CHAT_BASE_URL`, `CHAT_API_KEY`, `CHAT_MODEL` | respective `LLM_*` value, then NVIDIA setting | Java chat overrides for analysis, triage, replies and chat |
| `LLM_BASE_URL`, `LLM_API_KEY`, `LLM_MODEL` | respective NVIDIA setting in Spring | Shared alternate provider configuration. Python checks `LLM_*` before `CHAT_*`, then `NVIDIA_*` |
| `TRIAGE_BASELINE_LATENCY_MS` | `1000` | Initial estimate for a skipped triage call |
| `INGEST_LLM_DELAY_MS` | `1500` | Minimum interval between starts of Java ingestion model requests, including passage embeddings and retries |
| `ZOHO_ACCOUNTS_URL`, `ZOHO_API_DOMAIN` | `https://accounts.zoho.com`, `https://mail.zoho.com` | Regional OAuth and Mail servers |
| `ZOHO_CLIENT_ID`, `ZOHO_CLIENT_SECRET`, `ZOHO_REFRESH_TOKEN`, `ZOHO_ACCOUNT_ID` | all blank | OAuth client, existing refresh grant and mailbox account |
| `ZOHO_SYNC_LIMIT` | `10` | Size of the single message-list request per sync |
| `ZOHO_POLL_ENABLED`, `ZOHO_POLL_INTERVAL_MS` | `true`, `120000` | Scheduled sync switch and fixed delay between runs |
| `NEO4J_ENABLED`, `NEO4J_URI` | `false`, `bolt://localhost:7687` | Spring graph switch and driver URI |
| `NEO4J_USERNAME`, `NEO4J_PASSWORD`, `NEO4J_DATABASE` | blank | Required credentials when enabled. Blank database selects the driver's default |
| `EMBEDDING_PROVIDER`, `EMBEDDING_MODEL` | `nvidia`, `nvidia/nemotron-3.5-embed-1b` | Choose `nvidia` or `openai` request format |
| `EMBEDDING_DIMENSIONS` | `2048` | Index and returned vector length, accepted range 1–4096 |
| `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY` | NVIDIA base URL and key | Independent embedding endpoint and credentials |
| `CREWAI_ENABLED`, `CREWAI_URL` | `true`, `http://localhost:8001` | Spring sidecar selection and base URL |
| `CREWAI_CONNECT_TIMEOUT_MS`, `CREWAI_READ_TIMEOUT_MS` | `1500`, `60000` | Connection/health timeout and reply deadline |
| `RAG_TOP_K` | `5` | Positive number of similar messages requested by Java retrieval |

To use a different OpenAI-compatible chat provider, set the base URL including its API version, key and supported model together. The client appends `/chat/completions` and requests JSON-object output for structured operations. Embeddings have their own settings and append `/embeddings`. NVIDIA requests include `input_type` (`passage` or `query`) and `truncate=END`. Both formats request float encoding and check length, finite coordinates and a nonzero vector. Changing the chat model alone leaves the embedding space intact.

## Ingestion

### Zoho Mail

Supply a refresh token already authorized to read the account's messages and message content. The app uses a server-side refresh flow. The Spring form login is for the local application user. `ZohoService` form-posts to `/oauth/v2/token`, caches the access token until 60 seconds before expiry and refreshes under a lock. A Mail API 401 invalidates the token used by that request and triggers one retry.

Manual and scheduled syncs enter the same synchronized `EmailService.sync()` method. It reads `/api/accounts/{accountId}/messages/view?limit=…&sortorder=false`, then fetches each message's folder-specific content. This imports one batch per sync. Jsoup removes head, script and style elements, decodes entities and preserves paragraph and line breaks. Blank content falls back to the list summary. Zoho epoch milliseconds become UTC receipt times. A bad message increments the failed count while the rest of the batch continues. The poller skips runs until all four Zoho credentials exist.

### CSV contract

The CSV parser accepts UTF-8, an optional byte-order mark, standard quoted fields, embedded commas and multiline bodies. It trims and lowercases headers and converts spaces and hyphens to underscores. For each field it uses the first nonblank alias in the order shown.

| Field | Accepted headers |
|---|---|
| Message ID | `message_id`, `messageid`, `id` |
| Thread ID | `thread_id`, `threadid`, `conversation_id` |
| Sender address | `sender_email`, `from_address`, `from`, `sender` |
| Sender name | `sender_name`, `from_name`, `x_from`, or display name before the address in angle brackets |
| Recipients | `recipient_emails`, `to`, `to_address`, `recipients` |
| Additional recipients | `cc`, `cc_address` |
| Subject | `subject`, `title` |
| Body | `body`, `content`, `text`, `message_body` |
| Receipt time | `timestamp`, `date`, `received_at`, `received_time` |

At least one subject or body header must exist. The entire file's quoting is parsed before writes begin. After that, each row needs a nonblank subject or body. Missing subjects display as `(no subject)`. Dates accept 10-digit epoch seconds, 13-digit milliseconds, ISO timestamps with or without offsets, and RFC 1123 timestamps with an optional trailing parenthesized zone label. Local timestamps are interpreted as UTC. An unrecognized date stays null.

### Identity, triage and replay

1. `IncomingEmail` strips text, extracts lowercase addresses and deduplicates recipients. Missing message IDs derive from a SHA-256 digest of the normalized envelope. Missing thread IDs derive from the lowercased subject after repeated `Re:`, `Fw:` and `Fwd:` prefixes are stripped, falling back to message ID for an empty base subject.
2. SQL uses the original Zoho ID or `csv:<SHA-256 of message ID>` as its unique lookup key. Graph message and thread IDs get a `zoho:` prefix for Zoho mail. CSV preserves ordinary external IDs and prefixes reserved `zoho:` or `csv:` values with `csv:`. The numeric SQL row ID is the value used in browser routes.
3. `HybridTriageService` checks explicit spam phrases, then calendar invites, then automated notifications. Supported VEVENTs carry UTC or named-zone start/end times and can supply attendees, organizer, summary and location. A subject-only invitation can yield an undated proposal. Recurrence, cancellations and ambiguous dates go to extraction. A rule hit records stage `REGEX`, confidence 0.99, neutral sentiment and one skipped triage call. Its saved latency is an estimate based on elapsed rule time and a moving average of successful model extractions.
4. Other messages use `TriageProvider`. The Java client sends sender, recipients, UTC time, subject and truncated body. Output includes stage `LLM`, category (`WORK`, `URGENT`, `MEETING`, `PERSONAL`, `SPAM`, `GENERAL`), confidence from 0 to 1, sentiment −1/0/+1, topics, action items and an optional meeting. Tasks carry description, assignee, ISO due date and status. Meeting times normalize to UTC instants. Parsing handles reasoning blocks, fenced/wrapped JSON, field aliases and missing optional values. Invalid extraction can trigger a second attempt.
5. The first SQL transaction saves the source and any extraction. An extraction failure still retains the email. When Neo4j is enabled, a separate step embeds and projects the message, then marks the SQL row indexed. A failed projection leaves it eligible for replay. Reimporting unchanged mail reuses successful triage and retries pending indexing. Changed envelope, subject, body, sender or time clears triage and the indexed flag. A changed body also clears saved legacy analysis.
6. Both input paths report `imported`, `updated` and `failed`. An existing unchanged row counts as updated on a successful replay. A failed count can therefore coexist with a visible SQL message. For recovery, fix the failing provider or graph connection and replay the same source IDs.

The Java HTTP client uses a 10-second connection timeout and 45-second model request timeouts. Model calls use temperature 0.2. HTTP 429 and 5xx responses get up to three transport attempts with 500 ms then 1 s backoff. Triage and passage embeddings share the ingestion throttle. Database storage, provider prompts and sidecar requests can contain message content. The body-excerpt limit applies to specific operations and does not redact stored mail or the entire reply envelope. Malformed triage responses can log a shortened provider-output snippet.

## Storage

**MySQL** holds the mailbox of record in `emails`. JPA uses an identity-generated numeric `id`, unique `zoho_message_id` (100 characters), `sender_email` (320), `subject` (1000), `body` (MEDIUMTEXT), nullable `received_at` and a creation timestamp. Legacy analysis occupies `tone` (20), `summary` and `reply` (TEXT). `ingest_envelope` and `triage_json` store JSON, and `graph_indexed` tracks projection success. Legacy rows without an envelope derive their graph ID from the Zoho key. The repository uses a pessimistic write lock for ingestion lookups. Its mailbox projection omits bodies and orders by received time descending, nulls last, then ID descending.

Before connecting an existing database, back it up and compare its schema with the current `Email` entity. Hibernate uses `ddl-auto=update` and may change the schema at startup.

**Neo4j** projects the full body, subject, receipt time, triage metrics and embedding onto an Email node. Embedding input uses the subject plus the bounded body excerpt. Startup creates uniqueness constraints for the seven keys below and verifies the label, property, dimensions and cosine metric of `email_embedding_index` on `Email.embedding`.

| Graph identity | Relationship or purpose |
|---|---|
| `Person.email` | Sender `(Person)-[:SENT]->(Email)` and recipients `(Email)-[:SENT_TO]->(Person)` |
| `Email.messageId` | Source identity used in citations and cross-store lookups |
| `Thread.threadId` | `(Email)-[:IN_THREAD]->(Thread)` groups conversations |
| `Topic.key` | `(Email)-[:MENTIONS]->(Topic)`, lowercase key with display spelling retained |
| `ActionItem.taskId` | `(Email)-[:HAS_TASK]->(ActionItem)`, keyed by message ID plus `#` and zero-based extraction position |
| `Meeting.meetingId` | `(Email)-[:REQUESTS]->(Meeting)`, keyed by message ID |
| `CalendarLock.name` | Serializes confirmations for the shared mailbox |

One parameterized write replaces the message's routing and topic relationships, removes obsolete extracted tasks and updates its proposed meeting. Confirmed meetings survive re-ingestion. With the graph disabled, Spring runs with JPA and no Neo4j driver. Email-specific evidence can still be built from the SQL row.

## Retrieval and replies

| Operation | Evidence and behavior |
|---|---|
| Flat RAG | Starts with the incoming SQL message, then queries the cosine index using the source email's stored vector. Requests top K + 1, excludes the root and keeps up to K neighbors with similarity scores. |
| GraphRAG | Adds up to five earlier dated messages from the sender, thread messages, relevant open tasks and related meetings. Task and meeting selection can use the sender, shared topics, assignee/participant and thread as applicable. Sender-history sentiment is listed chronologically. |
| Context bundle | `contextText` labels the source of each fact. `citations` has deduplicated `emailIds`, `topics` and `taskIds`. A missing graph projection can yield only incoming-mail evidence. |
| Native Java reply | Checks spam and informational mail for muting, drafts, then critiques and refines. Negative sentiment requests an empathetic formal tone, neutral a crisp professional tone, positive a warm collaborative tone. It checks ISO dates against evidence, rejects unknown citation IDs and requires the source email citation. |
| CrewAI reply | Java retrieves the chosen context first. When enabled and requested, it checks sidecar health and sends the envelope, mode and context. Transport, health or response-validation failures fall back to Java with the same evidence. An interrupted request preserves the interrupt and fails. |
| Saved analysis | Explicit analysis separately parses tone, summary and a suggested reply and persists them in SQL. Opening a message reads stored data. Generated RAG drafts are returned to the caller for review and copying. |
| Spring assistant | A selected SQL email seeds the search, or the question embedding selects three graph email seeds for mailbox-wide chat. The model returns an answer and exact evidence quotes. An unknown source, inaccurate quote or absent citation yields the insufficient-evidence response. |
| Python chat | Independent sidecar endpoint. A model selects a read-only intent for sender history, thread activity, tasks or meetings. Code binds filters to predefined Cypher, retrieves up to 41 rows and supplies at most 40 to synthesis. The response includes citations, query and parameters. |

The reply envelope preserves requests in FYI-prefixed messages. Structured tasks, requested meetings and urgent mail influence actionability. A muted response has an explanation and empty draft/final text. A normal response includes `draftV1`, `critiqueNotes`, `finalReply`, `muted`, `muteReason`, `citations` and `agentTrace`. Native generation returns an empty trace.

The Python service creates per-request triage, graph researcher, drafter and tone critic agents. Explicit mute rules can exit before graph or model work. Research tools are bound to the incoming message and retrieval mode. The sidecar can retrieve its own vector neighbors when the caller omits context. Graph mode also reads sender history, shared topics and open tasks. Only exact allowlisted statements pass the query guard. The Neo4j driver uses read-access sessions and bound values. Agents disable delegation, run with limited iterations and share an OpenAI-compatible model. The crew disables memory, caching and tracing.

## Calendar and analytics

Opening a proposal resolves the linked meeting, then stored triage as needed. For legacy mail lacking both triage and a dated graph meeting, the service can extract a proposal on demand. A missing end defaults to 30 minutes. Availability is mailbox-wide across other dated, non-cancelled graph meetings. On overlap, the service moves to the end of the busy interval and seeks a **30-minute** gap, including across chained conflicts.

Confirmation takes a graph-wide write lock and checks availability again. Passing the displayed `expectedStart` detects a changed slot and returns HTTP 409. Reconfirming an already confirmed meeting returns it. ICS export uses UTC times, escaped text, CRLF and lines folded at 75 UTF-8 bytes. The Google Calendar URL prepopulates event details and attendee addresses for the user to save.

The dashboard returns Email, Person, Topic, ActionItem and Meeting nodes, plus their displayed relationships. Thread and lock nodes are internal. Analytics count graph emails by category and sentiment and group tasks with OPEN/PENDING/IN_PROGRESS or COMPLETED/DONE/CLOSED statuses. Other task statuses are omitted from that chart. SQL mailbox totals and indexed email totals can differ after a failed or disabled projection.

## HTTP reference

Spring uses cookie-based form login. The landing page, login page, listed static asset paths and error dispatches are public. Mailbox, dashboard and application API requests require a signed-in session. Spring's CSRF protection applies to POST requests, including login and logout. For scripted requests, preserve the session cookie and use the CSRF form field or the token and header name from the page's meta tags. A redirect to a login page can otherwise look like a successful HTML response to a JSON client.

| Method and path | Input and result |
|---|---|
| `GET /`, `GET /login` | Landing page and sign-in form |
| `POST /login`, `POST /logout` | Form fields `username` and `password` on login. Logout redirects to the landing page |
| `GET /mailbox?page=0` | HTML mailbox, zero-based pages of 50. Negative page values clamp to zero |
| `GET /mail/{id}?page=0` | Same template with selected SQL email. Missing email returns 404 |
| `POST /mail/{id}/analyze` | Persist legacy analysis and redirect to the message with flash feedback on failure |
| `POST /sync` | Run one Zoho sync and redirect to mailbox with result or error |
| `POST /mailbox/import` | Multipart field `file`. Redirect with counts or input error |
| `POST /mailbox/import/sample` | Synchronously import the packaged 200-message CSV, then redirect |
| `POST /api/ingest/csv` | Multipart field `file`. Returns JSON counts. Invalid headers or quoting return 400 |
| `GET /api/emails/{id}/graph-context` | Return a GraphRAG context bundle for a positive SQL ID |
| `POST /api/emails/{id}/generate-reply` | Query parameters `mode=graphrag\|flatrag` and `useCrewAi=true\|false`. Defaults to GraphRAG with sidecar requested. Invalid values return 400 |
| `POST /api/chat` | JSON such as `{"question":"Which tasks are still open?","emailId":1}`. Omit or null the ID for whole-mailbox search. Nonblank question up to 4000 characters and positive optional ID required. Returns `answer`, `citations` with message and SQL IDs, and `evidenceSnippets` |
| `GET /api/emails/{id}/meeting-proposal` | Event with title, start, end, location, participants, status, conflict flag and Google Calendar URL |
| `POST /api/emails/{id}/schedule` | Confirm proposal. Optional `expectedStart` parameter is an ISO instant. Invalid/missing dated proposal returns 422 |
| `GET /api/emails/{id}/calendar.ics` | Download `meeting-{id}.ics` as `text/calendar` |
| `GET /dashboard` | Thymeleaf graph and analytics page |
| `GET /api/graph/overview` | JSON `nodes` (element ID, type, label, properties) and `edges` (from, to, label) |
| `GET /api/analytics/summary` | JSON count maps `categories`, `sentiment` and `actionItems` |

The sidecar has three application routes on port 8001. `GET /health` reports graph connectivity. `POST /agents/reply` accepts an `email` envelope, optional `mode` and optional context bundle. `POST /agents/chat` accepts a nonblank `question` up to 2000 characters. FastAPI validates requests, and pipeline failures return 503. Spring's `/api/chat` executes the Java assistant directly.

## User interfaces

**Thymeleaf** provides the landing, login, mailbox, dashboard and missing-email pages. The mailbox includes paginated navigation, imports, sync, triage details, reply generation, saved analysis, calendar actions and chat. Its JavaScript reads CSRF metadata and updates the selected message. The dashboard uses vis-network and Chart.js from jsDelivr for interactive graph inspection and charts.

**React** provides Neural Inbox, Knowledge Graph and Triage & RAG Analytics views. Users can search messages, filter urgent/work/spam mail, open the command palette with Ctrl/Cmd+K, inspect source citations, ask a scoped or mailbox-wide question, copy drafts and confirm/export meetings. The graph explorer supports a force-directed view, spatial view, type filters, search and node inspection. Analytics show indexed mail, skipped model calls, open tasks and confirmed meetings alongside distributions. The orb reflects idle, retrieving, urgent, booked and muted states.

The React mailbox adapter follows Spring's HTML pagination links and extracts list rows and individual message details from the Thymeleaf markup. It pairs graph and mailbox records only when sender, subject and receipt time match unambiguously. Preserve the template selectors, headings and date format when editing the mailbox. Details are cached per reload and fetched with up to three background workers. The API client handles cookies, expired sessions and a one-time CSRF refresh on applicable 403 responses. Graph and sidecar health are displayed separately from mailbox availability.

## Sample data

The bundled CSV contains 200 synthetic emails for trying the import flow. It is packaged with Maven so the sample import works from the application JAR. [CSV](datasets/corporate_emails_200.csv)

## Source guide

Java packages below are relative to [com.example.ai_mail](src/main/java/com/example/ai_mail).

| Source | Responsibility |
|---|---|
| `AiMailApplication`, `config/` | Scheduling, JPA-owned transactions, conditional Neo4j initialization and schema verification, shared HTTP client, login and request authorization |
| `controller/` | `MailController` serves mailbox and sync, `CsvIngestionController` handles uploads and the sample, `ReplyController` serves context/drafts, `ChatController` validates questions, `CalendarController` serves proposals/bookings/exports, `DashboardController` serves graph and analytics |
| `model/` | `Email` entity and envelope, `IncomingEmail` normalization, `EmailListItem` projection, `EmailAnalysis`, `TriageResult` and nested task/meeting records, `ReplyEmail` policy input, `GraphContextBundle` evidence and `GeneratedReply` response invariants |
| `repository/EmailRepository` | JPA CRUD, source-key lookups, ingestion locking, ordered slim list projection |
| `service/` ingestion | `ZohoService`, `ZohoPoller`, `CsvIngestionService`, `EmailIngestionService`, `EmailService`, `EmailNotFoundException` and `SyncResult` handle transport, orchestration, persistence and counts |
| `service/` providers and graph writes | `HybridTriageService`, `TriageProvider`, `NvidiaService`, `ModelHttpClient`, `EmbeddingService`, `OpenAiCompatibleEmbeddingService` and `KnowledgeGraphService` implement extraction, provider access and projection |
| `service/` graph reads and generation | `GraphSessions`, `RagEvidenceReader`, `FlatRagRetrievalService`, `GraphRagRetrievalService`, `ReplyGenerationService`, `CrewAiClientService`, `GraphChatService`, `CalendarService`, `CalendarExport` and `DashboardService` |
| [Spring resources](src/main/resources) | Properties, templates, shared CSS and mailbox/dashboard JavaScript |
| [React sources](frontend/src) | `main.tsx` mounts `App.tsx`. `lib/` contains typed API and mailbox adapters. `Entry` handles login/import, `Studio` replies/calendar, `Assistant` chat, `Explore` graph/charts, `UI` shared dialogs/branding and `components/three/` visual scenes. CSS is in `index.css`, `style.css` and `Explore.css` |
| [Frontend build](frontend) | Vite, TypeScript, React 19, Tailwind 4, Lucide, React Markdown, D3 force, Recharts and Three.js with React Three Fiber/Drei. The lockfile pins the npm dependency tree. |
| [Python service](agent-service) | `main.py` owns HTTP routes and graph lifespan, `agents.py` provider and role configuration, `tasks.py` contracts, orchestration and citation checks, `tools.py` approved queries and Neo4j access. Requirements pin CrewAI 1.15.47 and constrain FastAPI, Uvicorn, Pydantic, Neo4j driver, dotenv, pytest and HTTPX |
| [Maven build](pom.xml) | `com.example:ai-mail:0.0.1-SNAPSHOT`, Spring Boot 3.4.10 with Web, Thymeleaf, Security, JPA and Neo4j starters, MySQL Connector/J, Commons CSV 1.14.1, Jsoup 1.18.3 and spring-dotenv 4.0.0. H2 and Spring test/security-test are test dependencies |

## Verification

Run the full Java suite from the project root. The test profile uses in-memory H2 in MySQL mode, create/drop schema, fixture credentials, zero ingestion delay, and disabled graph startup and polling. Tests use mocks and local HTTP fixtures for external services.

```sh
./mvnw test
```

The Java tests cover context/configuration, session security and CSRF, MVC contracts, mailbox ordering, shared Zoho/CSV ingestion, replay after failures, OAuth refresh and HTML cleanup, regex and model extraction, throttling and retries, embedding validation, graph projection, both retrieval strategies, reply policy and grounding, sidecar fallback, chat quote verification, scheduling conflicts and calendar encoding. Test helpers include a deterministic hash embedding service and graph fixtures. [Java tests](src/test/java/com/example/ai_mail) · [Test configuration](src/test/resources/application-test.properties)

With the sidecar environment installed as above, run its tests from the repository root. Tests exercise the FastAPI contracts, four-agent pipeline, mute rules, flat and graph retrieval, citation validation, query guard, driver access mode, provider configuration and failure handling with test doubles.

```sh
agent-service/.venv/bin/python -m pytest -q
(cd frontend && npm run build)
```

The frontend build type-checks with `tsc --noEmit` before bundling. Live Zoho access, model availability, actual Neo4j indexing and browser interactions require their respective running services for end-to-end verification.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Spring refuses to start | Confirm both application login variables are nonblank, MySQL is reachable and the account can update the schema. Graph-enabled startup also verifies credentials, dimensions and the existing index definition. |
| Sync returns an error or polling does nothing | Check all four Zoho credentials and use matching regional Accounts/Mail URLs. Polling deliberately skips incomplete configuration. Sync reads the configured batch size. |
| CSV reports failed rows, but messages appear in the inbox | Check whether triage or projection failed. Verify chat/embedding credentials, model compatibility and graph connectivity, then reimport with the same IDs. |
| Graph dashboard, mailbox-wide chat or calendar returns 503 with the graph off | Enable Neo4j and replay the input. SQL mailbox access, email-scoped evidence and native drafting can run separately. |
| CrewAI is degraded or reply trace is empty | Check sidecar health, its explicit graph URI/credentials, provider settings, `CREWAI_ENABLED` and request-level `useCrewAi`. An empty trace is expected for native replies or Java pre-draft muting. |
| Calendar returns 409 or 422 | Reload the proposal after a changed slot (409). A dated start and a positive duration are needed for booking/export (422). |
| React shows login HTML, empty details or unavailable graphs | Check the Vite proxy target, Spring session/CSRF token, mailbox DOM selectors and graph status individually. The Spring mailbox on port 8080 can be used to isolate frontend issues. |
