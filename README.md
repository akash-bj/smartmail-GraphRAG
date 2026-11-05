# SmartMail - Spring Boot

This is the Java/Spring Boot version of the Flask SmartMail application. It keeps
the same simple flow:

1. Open the home page and enter the mailbox.
2. View emails stored in MySQL.
3. Open an email to analyze it with Gemini.
4. Re-analyze an email when needed.
5. Sync the latest Zoho Mail messages into MySQL.

For a complete explanation of the design, data flow, database, security, and
future improvements, read [ARCHITECTURE.md](ARCHITECTURE.md). For interview
preparation, read [INTERVIEW-QUESTIONS.md](INTERVIEW-QUESTIONS.md).

## Architecture

`MailController` handles web routes, `EmailService` contains application
logic, `EmailRepository` runs SQL with `JdbcTemplate`, and `GeminiService` /
`ZohoService` integrate with external APIs. Thymeleaf renders the two pages.
The database schema is created automatically by `schema.sql`.

## Requirements

- Java 21+
- MySQL 8+
- Maven (the checked-in wrapper can download Maven, or use a local installation)

Create the database once:

```sql
CREATE DATABASE smartmail;
```

Set environment variables before starting. Credentials are deliberately not
stored in this repository:

```bash
export DB_USER=smartmail_user
export DB_PASSWORD=your_mysql_password
export GEMINI_API_KEY=your_gemini_key
export ZOHO_CLIENT_ID=your_zoho_client_id
export ZOHO_CLIENT_SECRET=your_zoho_client_secret
export ZOHO_REFRESH_TOKEN=your_zoho_refresh_token
export ZOHO_ACCOUNT_ID=your_zoho_account_id
export ZOHO_INBOX_FOLDER_ID=your_zoho_inbox_folder_id
```

The defaults target `jdbc:mysql://localhost:3306/smartmail`. Override the full
connection with `DB_URL` when needed.

## Run

From this directory:

```bash
./mvnw spring-boot:run
```

Open <http://localhost:8080>. The main routes are `/`, `/mailbox`,
`/mail/{id}`, `/reanalyze/{id}`, and `/sync`.

## Test

```bash
./mvnw test
```

The test context requires a reachable MySQL database because the application
uses SQL initialization at startup.
