# GraphSCRIBE Project Rules for Codex
- Existing app: Java Spring Boot (`com.example.ai_mail`) with Thymeleaf, `ZohoService`, `NvidiaService`, `EmailService`, `EmailRepository`, and existing unit tests.
- NEVER break existing Zoho OAuth/sync routes or existing tests. Keep all existing tests passing (`./mvnw test` or `mvn test`).
- LLM & Embeddings: Default to OpenAI-compatible NVIDIA NIM endpoints (reusing existing `NvidiaService` config/key) with clean provider abstraction so Groq/OpenAI can be swapped via `application.properties`.
- Security: Never hardcode API keys or Neo4j passwords. Read all secrets from environment variables with safe defaults for tests.
- Verification gate: Before finishing any task, run the full Java test suite (and Python pytest if touching `/agent-service`), fix every compilation/test error, and summarize exact files changed and commands verified.