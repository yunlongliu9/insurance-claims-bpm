# Manual application walkthrough

For a guided terminal version, run `python3 tools/dev/run_workflow.py`. It starts by asking you to execute `scripts/start.sh`, then offers the options appropriate to the current BPMN state. Complete Manual Review in Tasklist when prompted. Use `--application-id APPLICATION_UUID` to resume; exiting the guide does not stop the engine. Automatic BPMN tasks run normally and their activity history is displayed rather than artificially paused.

Start the stack and deploy models as described in the README. Commands below run from the repository root. Curl examples assume the relevant service token is already exported in your shell; Compose reads `.env` itself, but does not export its values into your shell. The standalone Python commands read credentials automatically. JSON files are optional.

For external-caller simulation, `tools/dev/send_mock_application.py`, `send_mock_client_documents.py`, `send_mock_doctor_documents.py` and `send_mock_objection.py` perform the corresponding client calls below using the client credential from `.env`/environment. Each supports `--help`; commands are listed in the README. They submit the requested evidence and never complete Manual Review for you.

## 1. Configure a product and submit

```sh
# Choose one. All modes read WORKFLOW_STAFF_TOKEN from .env.
# Generate and immediately save a random product
python3 tools/dev/create_product.py
# Or enter and confirm terms manually
python3 tools/dev/create_product.py --interactive
# Or submit an existing file immediately
python3 tools/dev/create_product.py --input /path/to/product.json
```

The product JSON requires `code`, `name`, `monthlyPremium`, `currency`, `minimumAge`, `maximumAge`, `minimumEmployeeIncome`, `allowedEmployment` (comma-separated supported categories), `requireGermanResidence`, `contractTerms`, `manualReviewAge`, `automaticMinimumBmi`, `automaticMaximumBmi` and `premiumMinimumDeductible`.

Use a unique product code. Confirm the returned UUID and terms in PostgreSQL before submitting an application.

```sh
docker compose exec -T postgres psql -U insurance -d insurance -x -c 'SELECT * FROM insurance_product ORDER BY code;'
```

Run `python3 tools/dev/send_mock_application.py` and select an active product by number to submit a random eligible applicant for Manual Review. Enter `0` to exit or use `--product-id PRODUCT_UUID` to skip the menu. All external mail goes to the fixed inbox in `WorkflowConstants.EXTERNAL_MAIL_RECIPIENT`. Rerunning generates new data.

For interactive submission, replace PRODUCT_UUID with the product's printed `id`. The last prompt submits the application. Use synthetic data because notifications go to the shared inbox. Save the printed key and reuse it with `--key` for retries of identical data.

```sh
python3 tools/dev/send_mock_application.py --interactive --product-id PRODUCT_UUID
```

Alternatively use a file. Set the returned product UUID as `insuranceTypeId` in the application JSON. Include identity document number/country, name, email, birth date, coverage dates, residence, employment, income, BMI, tariff, deductible and explicit Boolean answers for all required medical questions. `doctorEmail` is optional contact data. `ApplicationInput.java` defines allowed fields and validation.

```sh
curl --fail-with-body http://localhost:8081/applications \
  -H "Authorization: Bearer $WORKFLOW_CLIENT_TOKEN" \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: your-unique-submission-key' \
  --data-binary @/path/to/application.json
```

Save `applicationId` for business APIs and `id` for the engine/Cockpit. Retry identical data with the same idempotency key. Eligibility and automatic underwriting run without manual advancement. Data/product rules determine whether the instance waits for Manual Review.

## 2. Open the assigned Manual Review task

Open http://localhost:8080/camunda/ and choose Tasklist. Sign in as the configured `WORKFLOW_REVIEW_ASSIGNEE` (local default: `demo`, password `demo`), select **My Tasks**, refresh, and open **Manual Review** for the relevant application ID.

Read the applicant, plan, health and previous response rows. Each visit starts with a fresh **Additional documents** dropdown and optional **Internal comments**. Comments are saved in the review audit and never included in notifications.

- **Request additional documents from doctor** opens a doctor request even when the contact address is absent.
- **Request additional documents from client** opens one client request.
- **No further documents required** requires a final underwriting decision. Choose standard, rated, exclusion or decline. Rated requires a positive monthly surcharge and exclusion requires explicit terms.

Complete stays disabled until all visible required fields are valid. The form clears hidden answers when you change your selection. For rated acceptance enter a positive monthly amount such as `25.50`. For an exclusion describe the excluded coverage. To hear from both parties, request each in a separate round. Tasklist submits to CIB seven, which calls `/internal/workflow/review-completion` to validate and audit the choice before proceeding.

## 3. Provide requested evidence through the integration APIs

When the application reaches `AWAITING_DOCUMENTS`, retrieve its requests:

```sh
curl --fail-with-body http://localhost:8081/applications/APP_ID \
  -H "Authorization: Bearer $WORKFLOW_CLIENT_TOKEN"
```

Omit `--answers` to generate party-specific Boolean answers. For fixed answers run the appropriate standalone command with the printed `result.applicationId`. Each command finds the open request for that party. Only run it after requesting that party's documents in Tasklist.

```sh
python3 tools/dev/send_mock_doctor_documents.py --application-id APP_ID --answers '{"physicianReport":true}'
python3 tools/dev/send_mock_client_documents.py --application-id APP_ID --answers '{"incomeProof":true}'
```

Use one open request ID for each party. Send a nonempty JSON object containing only Boolean answers for that party. For example, an employed applicant who completed the questionnaire and reported recent therapy could send the following request.

```sh
curl --fail-with-body http://localhost:8081/applications/APP_ID/requests/CLIENT_REQUEST_ID/documents \
  -H "Authorization: Bearer $WORKFLOW_CLIENT_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"incomeProof":true,"mentalHealthQuestionnaire":true,"recentTherapy":true}'
```

For a doctor request, use the same endpoint with the doctor's request ID and a body such as this one.

```json
{ "physicianReport": true, "therapyReport": true }
```

| Party  | Allowed keys                                                                                                                                                                            |
| ------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Client | `incomeProof`, `mentalHealthQuestionnaire`, `recentTherapy`, `spineQuestionnaire`, `allergyQuestionnaire`, `medicationList`, `labResults`, `medicalExamination`, `priorDecisionDetails` |
| Doctor | `dentalReport`, `physicianReport`, `dischargeLetter`, `therapyReport`                                                                                                                   |

Use true for supplied evidence and false for missing evidence. Include `recentTherapy` exactly when submitting `mentalHealthQuestionnaire: true`. The reviewer interprets the answers and chooses any follow-up.

Each valid response closes the current request, even if an answer is false. Repeating the same JSON returns the same receipt. Changing a closed response returns HTTP 409. Check `requests[].response`, `received_at` and `commands` on the application. In Cockpit follow **Collect Requested Documents → Manual Review**. The new form shows each party's latest answer per field, including answers from earlier rounds. Reminder and lapse timers cover unanswered requests.

## 4. Policy and ending

During the objection period run `python3 tools/dev/send_mock_objection.py --application-id APP_ID` for a random reason. Add `--reason "Dispute terms"` to specify one.

Successful underwriting issues the policy and automatically submits its contract email, while the BPMN enters `OBJECTION_PERIOD`. Inspect notification status in the application response; SMTP submission does not prove inbox delivery. An objection can be submitted before expiry:

```sh
curl --fail-with-body http://localhost:8081/applications/APP_ID/objections \
  -H "Authorization: Bearer $WORKFLOW_CLIENT_TOKEN" \
  -H 'Content-Type: application/json' --data-binary @/path/to/objection.json
```

Objection JSON contains a nonblank `reason`. The process ends at the original Objection event and records terminal `OBJECTION`. Without an objection, wait for the modeled one-month timer; it ends at Accepted and activates the policy. No objection-resolution step exists.

## 5. Follow the execution

In Cockpit, open the individual engine instance rather than aggregate definition statistics. In the backend logs:

```sh
docker compose logs -f app
```

Match `applicationId` / `processInstanceId`, then `tokenId`, `activityInstanceId`, activity name and phase. Parallel paths have distinct execution IDs. `variablesChanged` shows initial values followed by changes. Sensitive fields are redacted by default. Engine commands and mail statuses are also available through `GET /applications/{id}`.

## 6. Verify persistence after each step

Run the overview from the repository root after startup or product creation. Both modes print full rows as formatted JSON, including personal and medical data, email bodies and internal comments. Keep the output private. The overview includes all records in the 11 business tables without a history limit.

```sh
docker compose exec -T postgres psql -X -U insurance -d insurance < tools/dev/inspect_database.sql
```

After submission, replace APPLICATION_UUID with the full `id` from section 02 (`insurance_application`). Rerun after each checkpoint for the complete event and CIB7 history. Each run reads one consistent snapshot. Empty results for later stages are normal. If the first query returns no rows, check the UUID and database.

```sh
docker compose exec -T postgres psql -X -U insurance -d insurance -v app_id=APPLICATION_UUID < tools/dev/inspect_database.sql
```

| Checkpoint               | Expected records                                                                                                                     |
| ------------------------ | ------------------------------------------------------------------------------------------------------------------------------------ |
| Submission               | Application, product and snapshot IDs agree. Process ID links to engine history.                                                     |
| Customer file processing | Check for `APPLICANT_CREATED` or `APPLICANT_UPDATED` in section 10. The application links to the customer at policy issuance.                                    |
| Manual review            | Each completed task adds a review. A request opens a document round for the chosen party.                                            |
| Evidence                 | Request becomes RECEIVED with a response and timestamp. The engine command should reach SENT and history should show another review. |
| Issuance                 | Policy stores the decision, premium, coverage and contract. Delivery creates a notification.                                         |
| End                      | Objection adds a policy objection. Timer expiry activates the policy. Decline or lapse ends without issuance.                        |
| Throughout               | Check application events, callback keys, engine activity times and delivery attempts. Rerun after asynchronous delivery.             |

### Verify customer creation and updates

Submit two applications with the same identity document country and number and different submission keys. Change the phone number on the second application. Both must pass eligibility. Compare the `events` returned by `GET /applications/{id}` or section 10 of the report for each application. A new identity produces `APPLICANT_CREATED`. The second submission produces `APPLICANT_UPDATED` with the same `applicantId`. Section 11 shows one `APPLICANT_FILE` result per application, even if the engine retries the customer step.
