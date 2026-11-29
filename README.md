# Insurance claims BPM

Quarkus hosts the insurance REST APIs; a separate CIB seven 2.2.0 engine executes the BPMN and DMN resources. PostgreSQL stores engine and application data. Camel routes applicant create/renew requests through the Artemis JMS broker. The document agent is not part of this stack.

## Start the local development stack

Install and start Docker Desktop (with Docker Compose). From this repository's root in PowerShell:

```powershell
docker compose up --build -d
docker compose ps
docker compose logs -f app cibseven
```

The first build downloads Java/Maven dependencies; wait until the Quarkus app and CIB seven have started before deploying. The app runs in Quarkus dev mode with the source mounted into the container. Docker supplies Java 17 and Maven; neither is needed on the host for this workflow.

| Service | Host address | Address inside Compose |
| --- | --- | --- |
| Quarkus APIs | http://localhost:8081 | http://app:8081 |
| CIB seven dashboard | http://localhost:8080/webapp/ | http://cibseven:8080/webapp/ |
| CIB seven REST | http://localhost:8080/engine-rest/ | http://cibseven:8080/engine-rest/ |
| PostgreSQL | localhost:5434 | postgres:5432 |
| Artemis console / JMS | http://localhost:8161 / localhost:61616 | artemis:8161 / artemis:61616 |

The Compose file supplies the local database and broker credentials. No separate `.env` or companion checkout is required. Do not expose these development passwords or the engine dashboard to the internet.

On a **new, empty** Postgres volume, [config/app-schema.sql](config/app-schema.sql) creates the application's `applicant` and `policy` tables. CIB seven separately creates its own engine tables. Existing Postgres volumes do **not** rerun initialization scripts. If you have an existing database, inspect its tables and apply the application SQL only if its schema is compatible; do not delete the volume to reset it unless you are willing to lose its data.

## Deploy and run workflows

Quarkus does **not** automatically deploy files from [src/main/resources/bpmn](src/main/resources/bpmn) to the separate engine. Once the stack is ready, deploy both BPMN processes, all three DMN decisions, and the form in one request:

```powershell
.\scripts\deploy-workflows.ps1
```

The script calls the **local** CIB seven REST API. For a separately hosted engine, pass `-EngineRestUrl` with its reachable `/engine-rest` URL, but first ensure that engine can reach the Quarkus API: the main BPMN currently calls `http://app:8081`, which only resolves inside this Compose network. Each BPMN edit must be redeployed; editing a file on disk does not update the engine. A deployed workflow is not started automatically.

### Coverage check (small process)

[coverage-check.bpmn](src/main/resources/bpmn/coverage-check.bpmn) has process key `coverageCheck`. `POST /claims` passes three dates to CIB seven, which calls Quarkus at `/coverage/check` and completes through one of two end events:

```powershell
$claim = @{ policyStart = '2026-01-01'; policyEnd = '2026-12-31'; treatmentDate = '2026-06-15' } | ConvertTo-Json
Invoke-RestMethod -Uri http://localhost:8081/claims -Method Post -ContentType 'application/json' -Body $claim
```

A response with `ended: true` means the synchronous process ended, not which branch was chosen. Check CIB seven history for that.

### Main insurance application (message-start process)

[insurance_process_mod.bpmn](src/main/resources/bpmn/insurance_process_mod.bpmn) has process key `Process_05fiect` and starts on the message **`applicationSubmitted`**, not through `/claims`. Its start form is [candidate-input.form](src/main/resources/bpmn/candidate-input.form); [eligibilityCheck.dmn](src/main/resources/bpmn/eligibilityCheck.dmn) decides initial eligibility. [manualReviewRules.dmn](src/main/resources/bpmn/manualReviewRules.dmn) and [evaluateRequirements.dmn](src/main/resources/bpmn/evaluateRequirements.dmn) support later underwriting steps.

The following minimal message exercises the **ineligible** branch, which ends without creating an applicant:

```powershell
$message = @{
  messageName = 'applicationSubmitted'
  resultEnabled = $true
  processVariables = @{
    residenceGermany = @{ value = $false; type = 'Boolean' }
    age = @{ value = 35; type = 'Integer' }
    employmentStatus = @{ value = 'employed'; type = 'String' }
    grossAnnualIncome = @{ value = 50000; type = 'Integer' }
  }
} | ConvertTo-Json -Depth 6
Invoke-RestMethod -Uri http://localhost:8080/engine-rest/message -Method Post -ContentType 'application/json' -Body $message
```

To take the **eligible** branch, supply the additional applicant, identity-document, medical, and underwriting variables required by the BPMN; the current start form covers only initial eligibility. Applicant create/renew calls go through Artemis and the application database, and a manual-review path waits for a user task. **Full policy issuance is not yet end-to-end:** applicant creation is asynchronous and neither applicant API nor BPMN supplies the required `applicantId` to the policy task. Some document/delivery activities are still placeholders. Do not interpret successful deployment or an HTTP message response as proof that the full business process completed.

Use the CIB seven dashboard for process history, tasks, and incidents. Its developer login may be `demo`/`demo` in a fresh development image; change credentials before any external access.

## Tests and shutdown

The coverage date-check unit test lives under [src/test](src/test). With the app running, run it in the dev container using `docker compose exec app mvn test`. Stop the stack with `docker compose down` (retains PostgreSQL and Artemis volumes). Do not use `docker compose down -v` unless you intend to delete persistent data.

Production packaging is separate: `src/main/docker/` contains alternative JVM/native Dockerfiles for previously built Quarkus artifacts; the Compose development setup uses [Dockerfile.dev](Dockerfile.dev) instead.
