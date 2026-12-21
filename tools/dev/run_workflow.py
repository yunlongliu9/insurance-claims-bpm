# python3 tools/dev/run_workflow.py  # Walk through the BPMN and complete reviews in Tasklist.
# --application-id UUID resumes an existing application. Notifications use real SMTP.

import argparse
import json
import subprocess
import sys
import time
import urllib.parse
import uuid
import xml.etree.ElementTree as ET
from pathlib import Path

if __package__ in (None, ""):
    sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from scripts.deploy_models import deploy
from tools.dev.create_product import create_product, prompt_product, random_product
from tools.dev.prompts import choose, choose_product, json_file, prompt_application, text, yes
from tools.dev.api_client import ROOT, api, request, setting
from tools.dev.mock_messages import (
    send_application,
    send_documents,
    send_objection,
    random_application,
    random_answers,
    random_reason,
)

TERMINAL = {"ACCEPTED", "OBJECTION", "DECLINED", "LAPSED", "CANCELLED"}
STAGES = {
    "SUBMITTED": "Client Info Received / process startup",
    "ELIGIBILITY_CHECK": "Eligibility → customer file → automatic underwriting",
    "MANUAL_REVIEW": "Manual Underwriting → Manual Review (Tasklist)",
    "REVIEW_SUBMITTED": "Review validated; engine is continuing the diagram",
    "AWAITING_DOCUMENTS": "Collect Requested Documents / receive tasks",
    "POLICY_ISSUED": "Policy Issuance → Deliver Policy Documents",
    "OBJECTION_PERIOD": "Wait for Objection Received or objection-period expiry",
    "START_UNCONFIRMED": "Start response uncertain; backend reconciler is checking the engine",
}


def application_id():
    """Read and validate a business application UUID before resuming it."""
    while True:
        try:
            return str(uuid.UUID(text("Application UUID to resume")))
        except ValueError:
            print("Enter the business application UUID, not a task ID or process ID.")


def engine(path, data=None):
    """Use local engine REST for history and explicitly selected development timer execution."""
    return request(setting("CIBSEVEN_PUBLIC_URL", "http://localhost:8080/engine-rest"), path, data)


def product():
    """Select an active product or explicitly create its business configuration as staff."""
    while True:
        mode = choose(
            "Insurance product",
            [
                "Select an active product",
                "Create from JSON",
                "Enter product configuration",
                "Create a random product",
            ],
        )
        if mode == 0:
            products = api("/products")
            fragment = text("Filter product code/name (blank = all)", optional=True).lower()
            products = [p for p in products if fragment in (p["code"] + " " + p["name"]).lower()]
            if not products:
                print("No matching active products. Create one or choose another filter.")
                continue
            return choose_product(products)["id"]
        if mode == 1:
            data = json_file("Product JSON path")
        elif mode == 2:
            data = prompt_product()
        else:
            data = random_product()
        try:
            saved = create_product(data)
            print("Created product:", saved["id"])
            return saved["id"]
        except (RuntimeError, OSError) as error:
            print(error)


def application_data():
    """Generate an applicant or use explicit application inputs."""
    mode = choose(
        "Application input",
        [
            "Generate random answers",
            "Load application JSON",
            "Enter application answers interactively",
        ],
    )
    if mode == 0:
        return random_application(product())
    if mode == 1:
        data = json_file("Application JSON path")
        if not data.get("insuranceTypeId") or yes(
            "Select/create a product instead of the product ID in the file?"
        ):
            data["insuranceTypeId"] = product()
        return data
    return prompt_application(product())


def submit():
    """Reuse the application mock; retain the exact payload/key when retrying uncertain responses."""
    while True:
        data = application_data()
        key = text("Idempotency key (retain this for retries)", default=str(uuid.uuid4()))
        print("Submission key:", key)
        while True:
            try:
                return send_application(data, key)["applicationId"]
            except (RuntimeError, OSError) as error:
                print(error)
                if (
                    choose(
                        "Submission did not return successfully",
                        ["Retry the same payload and key", "Enter another submission"],
                    )
                    == 1
                ):
                    break


def details(value):
    """Normalize audit JSON supplied by current or older backend representations."""
    return json.loads(value) if isinstance(value, str) else value or {}


class Walkthrough:
    """Follow one persisted application, allowing only explicit human/external interactions."""

    def __init__(self, application_id=None):
        """Remember the selected application and already displayed engine history entries."""
        self.application_id = application_id
        self.seen = set()

    def startup(self):
        """Ask the user to run start.sh, check readiness, and recover a missing deployment."""
        if (
            choose(
                "First execute: sh scripts/start.sh",
                ["Run start.sh here now", "I have run it / services are already running"],
            )
            == 0
        ):
            subprocess.run(["sh", str(ROOT / "scripts/start.sh")], cwd=ROOT, check=True)
        while True:
            try:
                api("/products")
                engine("/version")
                break
            except (RuntimeError, OSError) as error:
                print("Services are not ready:", error)
                choose("Wait for startup, then retry", ["Check readiness again"])
        model = ET.parse(ROOT / "src/main/resources/bpmn/insurance_process_mod.bpmn")
        process = model.find("{http://www.omg.org/spec/BPMN/20100524/MODEL}process")
        key = setting("INSURANCE_APPLICATION_PROCESS_KEY", process.get("id"))
        query = urllib.parse.urlencode({"key": key, "latestVersion": "true"})
        while not engine("/process-definition?" + query):
            choose("No deployed process matches " + key, ["Deploy the models now"])
            deploy(base=setting("CIBSEVEN_PUBLIC_URL", "http://localhost:8080/engine-rest"))

    def history(self, state, repeat=False):
        """Display real engine activity entries/completions, including automatic diagram steps."""
        process = state.get("process_instance_id")
        if not process:
            return
        rows = engine(
            f"/history/activity-instance?processInstanceId={process}&sortBy=startTime&sortOrder=asc"
        )
        for row in rows:
            phase = "completed" if row.get("endTime") else "waiting/active"
            key = (row["id"], phase)
            if repeat or key not in self.seen:
                print(
                    f'  BPMN {phase}: {row.get("activityName") or row["activityId"]} ({row["activityId"]})'
                )
            self.seen.add(key)

    def wait(self, state):
        """Poll briefly for progress; never wait unattended for human tasks or month-long timers."""
        print("Waiting up to 15 seconds for normal engine/outbox progress...")
        marker = (state["status"], len(state["events"]))
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            updated = api("/applications/" + self.application_id)
            if (updated["status"], len(updated["events"])) != marker:
                return
            time.sleep(1)
        print("Still waiting. No task or timer was forced.")

    def review(self):
        """Show actual assignment and Tasklist decisions without submitting the user task."""
        tasks = api(f"/applications/{self.application_id}/tasks")
        base = setting("CIBSEVEN_PUBLIC_URL", "http://localhost:8080/engine-rest").rstrip("/")
        print(
            "Open Tasklist:", base.removesuffix("/engine-rest") + "/camunda/app/tasklist/default/"
        )
        for task in tasks:
            print(f'Task {task["id"]}; assigned to {task.get("assignee") or "unassigned"}.')
        print("In Tasklist, select My Tasks → Manual Review for this application.")
        print("Choose doctor, client or no further documents. Internal comments are optional.")
        print(
            "Only for no further documents, choose STANDARD, RATED (+ surcharge), EXCLUSION (+ terms) or DECLINED."
        )
        print(
            "Complete the form there, then choose refresh here. This script never completes reviews."
        )

    def respond(self, state):
        """Let the operator choose an open client/doctor branch and reuse its external mock."""
        requests = [r for r in state["requests"] if r["status"] == "REQUESTED"]
        if not requests:
            print("No open document requests yet; refresh after engine progress.")
            return
        selected = requests[
            choose(
                "Which external party responds?",
                [f'{r["party"]}: {r["requirements"]} — {r["id"]}' for r in requests],
            )
        ]
        answers = (
            random_answers(selected["party"])
            if choose("Evidence", ["Random answers", "Load JSON"]) == 0
            else json_file("Response JSON path")
        )
        stored = send_documents(
            self.application_id,
            selected["party"],
            answers,
            selected["id"],
        )
        print("Received response for request:", stored["id"], "— BPMN response queued.")

    def notifications(self, state):
        """Inspect automatic SMTP delivery status without a manual-send test operation."""
        for item in state["notifications"]:
            print(f'{item["id"]}: {item["status"]} — {item["subject"]} {item.get("error") or ""}')

    def timers(self, state):
        """List this instance's real timer jobs and optionally execute one early for development."""
        process = state.get("process_instance_id")
        if not process:
            return
        nodes = {
            e.get("id"): e
            for e in ET.parse(ROOT / "src/main/resources/bpmn/insurance_process_mod.bpmn").iter()
            if e.get("id")
        }
        names = {key: element.get("name") for key, element in nodes.items()}
        for key, element in nodes.items():
            attached = nodes.get(element.get("attachedToRef"))
            message = nodes.get(attached.get("messageRef")) if attached is not None else None
            if message is not None:
                names[key] = (
                    (message.get("name") or "Document response") + " / " + (names[key] or key)
                )
        jobs = []
        for job in engine("/job?processInstanceId=" + process):
            definition = engine("/job-definition/" + job["jobDefinitionId"])
            if definition.get("jobType", "").startswith("timer"):
                jobs.append((job, definition["activityId"]))
        if not jobs:
            print("No timer jobs yet. Refresh once the engine commits its current work.")
            return
        job, activity = jobs[
            choose(
                "Development only: choose a timer to execute early",
                [
                    f'{names.get(activity) or activity} ({activity}) — due {job.get("dueDate")}, retries {job["retries"]}'
                    for job, activity in jobs
                ],
            )
        ]
        print("This runs the existing timer now; it may send a reminder or END this instance.")
        if text("Type EXECUTE to confirm") == "EXECUTE":
            engine("/job/" + job["id"] + "/execute", {})
            print("Timer executed:", names.get(activity) or activity)

    def run(self):
        """Refresh persisted state after every choice and expose only the relevant BPMN actions."""
        self.startup()
        if not self.application_id:
            mode = choose(
                "Application instance",
                ["Submit a new application", "Resume an existing application"],
            )
            self.application_id = submit() if mode == 0 else application_id()
        while True:
            try:
                state = api("/applications/" + self.application_id)
                print(
                    f'\nApplication {self.application_id}\nProcess {state.get("process_instance_id")}\nState: {state["status"]} — {STAGES.get(state["status"], "Process ending / recorded outcome")}'
                )
                self.history(state)
                for command in state["commands"]:
                    if command["status"] == "FAILED":
                        print("FAILED engine command:", command["id"], command.get("error"))
                actions = [("Refresh / wait for progress", lambda: self.wait(state))]
                if state["status"] == "MANUAL_REVIEW":
                    self.review()
                elif state["status"] == "AWAITING_DOCUMENTS":
                    actions += [
                        ("Send mock client/doctor evidence", lambda: self.respond(state)),
                        (
                            "Advance a real reminder/lapse timer early (development)",
                            lambda: self.timers(state),
                        ),
                    ]
                elif state["status"] == "OBJECTION_PERIOD":
                    actions += [
                        (
                            "Send mock client objection",
                            lambda: send_objection(
                                self.application_id,
                                text("Client objection reason", default=random_reason()),
                            ),
                        ),
                        (
                            "No objection: execute expiry timer early (development)",
                            lambda: self.timers(state),
                        ),
                    ]
                if state["status"] in TERMINAL:
                    print(
                        "The BPMN outcome has been reached. There is no objection-resolution step."
                    )
                    actions = [("Finish walkthrough", None)]
                actions += [
                    (
                        "Inspect this application's automatic emails",
                        lambda: self.notifications(state),
                    ),
                    ("Show full BPMN activity history", lambda: self.history(state, repeat=True)),
                ]
                action = actions[choose("Next action", [label for label, _ in actions])][1]
                if action is None:
                    return
                action()
            except (RuntimeError, ValueError, OSError) as error:
                print("Operation did not complete:", error)
                choose("Inspect the error, then retry or pause", ["Refresh the application"])


def main():
    """Start/resume the terminal walkthrough and always print its resumable application ID."""
    parser = argparse.ArgumentParser(description="Guide an insurance application through the BPMN.")
    parser.add_argument("--application-id", type=uuid.UUID, help="Resume an existing application")
    args = parser.parse_args()
    walkthrough = Walkthrough(str(args.application_id) if args.application_id else None)
    try:
        walkthrough.run()
    except (KeyboardInterrupt, EOFError):
        print("\nWalkthrough paused. The engine keeps running; no instance was cancelled.")
    except (RuntimeError, OSError, subprocess.CalledProcessError) as error:
        print("Cannot continue:", error)
        return 1
    finally:
        if walkthrough.application_id:
            print(
                "Resume: python3 tools/dev/run_workflow.py --application-id",
                walkthrough.application_id,
            )
    return 0


if __name__ == "__main__":
    sys.exit(main())
