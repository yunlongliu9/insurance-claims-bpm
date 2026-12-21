# Insurance application workflow

Quarkus serves the business API and persists applications, evidence, reviews, policies and delivery queues in PostgreSQL. CIB seven executes the BPMN/DMN and provides Tasklist and Cockpit. Camel and Artemis are not integrated.

## Start and deploy

```sh
sh scripts/start.sh
```

Startup creates missing local service credentials, starts PostgreSQL/CIB seven, applies `scripts/schema.sql`, and builds/starts the packaged backend. Once both services respond, startup runs `python3 scripts/deploy_models.py` to deploy the BPMN, DMNs, embedded Manual Review form and trace listener. Identical bundles under the same deployment name are skipped. Run the deployment command separately only for model updates on a running stack. Existing data and historical instances are preserved.

| Service                    | Address                                   |
| -------------------------- | ----------------------------------------- |
| Business API               | http://localhost:8081                     |
| CIB seven web applications | http://localhost:8080/camunda/            |
| Engine REST API            | http://localhost:8080/engine-rest         |
| PostgreSQL                 | localhost:5434; database/user `insurance` |

Use the local CIB seven account `demo` / `demo`. `WORKFLOW_REVIEW_ASSIGNEE` defaults to `demo` in Compose. Set it to an existing engine user to assign new Manual Review tasks elsewhere; task ownership is independent of the API service credentials.

The root Dockerfile builds with Maven and copies the packaged application into a non-root JRE image. For source mounts and Quarkus live reload, use:

```sh
docker compose -f compose.yaml -f compose.dev.yaml up --build -d
```

Switch back with `docker compose up --build -d app`. `docker compose down` stops containers; database storage persists.

## Application flow

1. A staff integration creates an active product with `POST /products`. Product configuration includes premiums, currency, coverage terms, eligibility limits and automatic underwriting thresholds.
2. A client submits JSON to `POST /applications` with an `Idempotency-Key`. The backend validates explicit answers, derives age, snapshots the product and starts the configured BPMN. The response includes `applicationId` and the engine instance `id`.
3. **Client Info Received → Insurance Eligibility Verification:** the `eligibilityCheck` DMN evaluates the supplied/derived variables. The gateway either declines or continues.
4. **Customer File Processing:** engine HTTP connectors look up identity-document country/number and create or update the applicant through `/applicants` endpoints.
5. **Automatic Underwriting:** `manualReviewRules` decides whether human review is required. Automatic acceptance proceeds to policy issuance.
6. **Manual Underwriting → Manual Review**. The assigned reviewer sees a read-only application summary and previous responses. Choose one party for more documents or select no further documents and make the underwriting decision. Optional comments stay in the review audit.
7. **Collect Requested Documents → Manual Review**. The selected party posts JSON. The backend saves the response and queues its BPMN message in one transaction. The reviewer sees the updated answers and can request another round. Timers handle reminders and lapse while waiting.
8. **Policy Issuance → Deliver Policy Documents:** the backend creates the contract using the product snapshot and audited review terms, then queues email delivery. Execution proceeds to the objection gateway.
9. An objection submitted during `OBJECTION_PERIOD` follows the original **Objection** end event and records terminal `OBJECTION` state. Without an objection, the timer follows **Accepted**, records `ACCEPTED`, and activates the policy. There is no subsequent objection-resolution operation.

Follow [the manual walkthrough](docs/manual-walkthrough.md) to submit through the API and review in Tasklist. Process key configuration defaults to the diagram's stable `Process_05fiect` ID. Age/BMI/deductible thresholds come from product configuration; clinical answers are required client input. The reviewer makes the underwriting decision.

## Core endpoints

| Endpoint                                                 | Caller and purpose                                                 |
| -------------------------------------------------------- | ------------------------------------------------------------------ |
| `GET/POST /products`                                     | Read active products / staff product administration.               |
| `POST /applications`                                     | Client application submission; requires `Idempotency-Key`.         |
| `GET /applications/{id}`                                 | Application state, audits, requests, policies and outbox statuses. |
| `GET /applications/{id}/tasks`                           | Active engine user tasks for the application.                      |
| `POST /applications/{id}/requests/{requestId}/documents` | Submit a JSON response for one open request.                       |
| `POST /applications/{id}/objections`                     | Client supplies an objection `reason`.                             |
| `GET /policies/applicant/{id}`                           | Applicant policy records.                                          |
| `GET /policies/{id}/contract`                            | Generated contract text.                                           |
| `POST /operations/{commands\|notifications}/{id}/retry`  | Staff requeues a failed outbox item after reconciliation.          |

See [response fields and examples](docs/manual-walkthrough.md#3-provide-requested-evidence-through-the-integration-apis). Deploy the updated BPMN and DMNs together after applying the schema and updating the app. Existing instances keep their deployed process version. Historical files remain in the database on upgrade.

## Credentials

Business API calls require `Authorization: Bearer <token>`:

- `WORKFLOW_CLIENT_TOKEN`: trusted client integration, including submission, JSON evidence responses and objections.
- `WORKFLOW_STAFF_TOKEN`: product administration and operational recovery.
- `WORKFLOW_ENGINE_TOKEN`: authenticated engine callbacks and applicant persistence.

`scripts/configure-local.py` uses `secrets.token_urlsafe(48)` to generate missing credentials and restricts `.env` to its owner. Existing values are preserved. Tokens authenticate calling services, not individual users. User authentication/ownership enforcement belongs in the calling application; restrict engine REST access and configure production TLS, credentials and secret management separately. Tasklist uses CIB seven user authentication.

## Email and durable delivery

A BPMN action saves its notification atomically with the business change. Committing triggers asynchronous delivery immediately, using the fixed external inbox defined by `WorkflowConstants.EXTERNAL_MAIL_RECIPIENT`. A ten-second recovery scan handles missed wake-ups; failed deliveries use bounded exponential backoff and become `FAILED` after ten attempts. Every SMTP attempt, including retries, uses this inbox. Application contact fields are informational. Use synthetic data while this shared mailbox is configured.

Configure SMTP in `.env` using `.env.example`. The application uses required STARTTLS and `SMTP_AUTH_METHODS=PLAIN LOGIN` for Gmail app-password authentication. `SENT` means SMTP submission, not inbox placement or reading. No incoming-email processor is implemented: external systems submit responses through the HTTP APIs.

An independent asynchronous outbox delivers engine messages. Failed commands/notifications require operator reconciliation before retrying an ambiguous external response. The start reconciler links uncertain process starts by application business key rather than blindly creating another instance.

## Logging and repository contents

```sh
docker compose logs -f app
```

The deployed `workflow-trace.js` runs automatically at instrumented BPMN activity entry/exit. The backend emits `insurance.bpm` JSON with `applicationId`, `processInstanceId`, `tokenId` (execution ID), `activityInstanceId`, activity and phase. `variablesChanged` records the first snapshot and subsequent changes per execution. Personal/medical values are redacted by default; `BPM_TRACE_SENSITIVE=true` opts into them for controlled local use. Credentials remain excluded. Trace delivery failure does not fail a business task.

Run `python3 tools/dev/create_product.py` to immediately save a random development product. Use `--interactive` for manual entry or `--input product.json` for fixed terms. The master walkthrough shares this staff API call. Follow the [database checkpoints](docs/manual-walkthrough.md#6-verify-persistence-after-each-step) after each step.

## External-message simulators

For an interactive walkthrough of the whole BPMN, run:

```sh
python3 tools/dev/run_workflow.py
```

It first asks you to execute `scripts/start.sh` (or runs it for you), checks readiness, and offers deployment if the process is missing. It accepts application/product JSON or interactive input, reuses the named mock implementations, and follows persisted state with real engine activity history. Manual Review stays in Tasklist; document response, objection and email-status choices are presented only when applicable. Staff actions use the staff credential; external mocks use the client credential.

Timer acceleration is an explicit development choice with confirmation, so you can exercise reminder/lapse or no-objection expiry without waiting days/months. Workflow emails are sent automatically to the supplied addresses. Engine history/timer access uses the configured local engine REST endpoint and does not bypass engine authentication if access is restricted.

Use `0`, `q` or Ctrl+C to exit the walkthrough; the engine continues running. Resume without resubmitting:

```sh
python3 tools/dev/run_workflow.py --application-id APPLICATION_UUID
```

The final/resume ID is printed on exit. An uncertain submission can be retried with the same payload and idempotency key. No input/session JSON is written by the walkthrough.

These development tools replace external callers during a manual walkthrough. They use the real client-facing API, with `WORKFLOW_CLIENT_TOKEN` read from the environment or local `.env`. Set `INSURANCE_API_URL` to override the default `http://localhost:8081`.

```sh
python3 tools/dev/send_mock_application.py
python3 tools/dev/send_mock_doctor_documents.py --application-id APP_ID
python3 tools/dev/send_mock_client_documents.py --application-id APP_ID
python3 tools/dev/send_mock_objection.py --application-id APP_ID
```

Select an active product by number or enter `0` to exit. The script immediately submits a generated applicant for Manual Review. Pass `--product-id PRODUCT_UUID` to skip the menu. Generated contacts use example.test addresses. `--email` changes the applicant contact only. Each random run creates fresh inputs. Check the original submission before retrying.

Optional overrides for individual steps

```sh
python3 tools/dev/send_mock_application.py --interactive --product-id PRODUCT_UUID
python3 tools/dev/send_mock_doctor_documents.py --application-id APP_ID --answers '{"physicianReport":true}'
python3 tools/dev/send_mock_client_documents.py --application-id APP_ID --answers '{"incomeProof":true}'
python3 tools/dev/send_mock_objection.py --application-id APP_ID --reason "Dispute policy terms"
```

Run each command separately at the corresponding workflow step. Copy the saved product's `id` and the submission's `result.applicationId`. Each submission prints its key to stderr. Retry identical data with the original `--key` to avoid starting a second instance. For sensitive answers use a private file to avoid shell history.

```sh
python3 tools/dev/send_mock_application.py --input /path/to/application.json --key submission-001
python3 tools/dev/send_mock_client_documents.py --application-id APP_ID --input /path/to/client.json
python3 tools/dev/send_mock_doctor_documents.py --application-id APP_ID --input /path/to/doctor.json
python3 tools/dev/send_mock_objection.py --application-id APP_ID --reason "Dispute policy terms"
```

Submission requires deployed models and an active product. Document responses require `AWAITING_DOCUMENTS` and a matching open party request; add `--request-id` if needed. Objections require `OBJECTION_PERIOD`. Shared implementations live in `tools/dev/mock_messages.py`, with a development-only HTTP helper in `tools/dev/api_client.py`. The named mock tools use client credentials; the master additionally supports explicitly selected staff actions.

## Formatting

```sh
npm ci
python3 -m venv .venv
.venv/bin/pip install -r tools/requirements-format.txt
npm run format
.venv/bin/black scripts tools/dev
```

Use `npm run format:check` and `.venv/bin/black --check scripts tools/dev` for read-only checks. `tools/format-bpmn.mjs` formats embedded JavaScript before XML and preserves it in CDATA sections. Java properties use their native `key=value` syntax. `.editorconfig` supplies editor defaults. Node and formatter dependencies are development tools, not application runtime requirements.
