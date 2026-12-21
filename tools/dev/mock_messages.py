# Shared CLI and API calls for the send_mock_*.py scripts.

import argparse
import json
import math
import random
import sys
import uuid
from datetime import date, timedelta
from pathlib import Path

from tools.dev.api_client import api
from tools.dev.prompts import MEDICAL_FLAGS, choose_product, prompt_application


def select_product(product_id=None):
    """Resolve an explicit product ID or let the applicant choose an active plan."""
    products = [p for p in api("/products") if not product_id or p["id"] == str(product_id)]
    if not products:
        raise ValueError(
            "No matching active product. Run python3 tools/dev/create_product.py first."
        )
    if product_id:
        return products[0]
    return choose_product(products)


def random_application(product_id=None, email=None):
    """Match active product limits and include at least one manual-review trigger."""
    product = select_product(product_id)
    suffix = uuid.uuid4().hex[:12]
    today = date.today()

    # Sample the full eligible birth-date interval, including birthdays later this year.
    def years_ago(years):
        year = max(1, today.year - years)
        return date(year, today.month, min(today.day, 28) if today.month == 2 else today.day)

    oldest = years_ago(product["maximum_age"] + 1) + timedelta(days=1)
    youngest = min(today - timedelta(days=1), years_ago(product["minimum_age"]))
    if oldest > youngest:
        raise ValueError("Selected product has no supported birth dates")
    birthday = oldest + timedelta(days=random.randint(0, (youngest - oldest).days))
    start = today + timedelta(days=random.randint(1, 60))
    employment = random.choice(product["allowed_employment"].split(","))
    minimum = math.ceil(product["minimum_employee_income"]) if employment == "EMPLOYED" else 0
    if minimum > 2147483647:
        raise ValueError("Product income threshold exceeds the applicant database limit")
    flags = dict.fromkeys(MEDICAL_FLAGS, False)
    for field in random.sample(list(flags), random.randint(1, 3)):
        flags[field] = True
    return {
        "insuranceTypeId": product["id"],
        "name": random.choice(["Alex", "Sam", "Max", "Robin"])
        + " "
        + random.choice(["Fischer", "Weber", "Schmidt", "Klein"]),
        "dateOfBirth": birthday.isoformat(),
        "coverageStart": start.isoformat(),
        "coverageEnd": (start + timedelta(days=364)).isoformat(),
        "identityDocumentNumber": "MOCK-" + uuid.uuid4().hex[:12],
        "identityDocumentCountry": "DE",
        "email": email or f"client-{suffix}@example.test",
        "doctorEmail": f"doctor-{suffix}@example.test",
        "gender": random.choice(["Male", "Female", "Unspecified"]),
        "phoneNumber": f"+120255501{random.randrange(100):02d}",
        "residenceGermany": True,
        "employmentStatus": employment,
        "grossAnnualIncome": min(2147483647, minimum + random.randrange(10000, 50001, 1000)),
        "tariffBenefitLevel": random.choice(["STANDARD", "PREMIUM"]),
        "deductible": random.choice([500, 750, 1000, 1250]),
        "bmi": round(random.uniform(18, 34), 1),
        **flags,
    }


def random_answers(party):
    """Only provide recentTherapy when the questionnaire is complete."""
    fields = {
        "DOCTOR": ["dentalReport", "physicianReport", "dischargeLetter", "therapyReport"],
        "CLIENT": [
            "mentalHealthQuestionnaire",
            "spineQuestionnaire",
            "allergyQuestionnaire",
            "medicationList",
            "labResults",
            "medicalExamination",
            "incomeProof",
            "priorDecisionDetails",
        ],
    }
    answers = {key: random.choice([True, False]) for key in fields[party]}
    if answers.get("mentalHealthQuestionnaire"):
        answers["recentTherapy"] = random.choice([True, False])
    return answers


def random_reason():
    """Choose one synthetic objection to the issued policy."""
    return random.choice(
        [
            "I dispute the monthly premium.",
            "The coverage start date is incorrect.",
            "The deductible differs from my application.",
        ]
    )


def send_application(data, key):
    """Submit external client JSON with the caller's stable idempotency key."""
    return api("/applications", data, headers={"Idempotency-Key": key})


def send_documents(application, party, answers, request_id=None):
    """Send JSON answers to the selected party request and resume its BPMN receive task."""
    state = api(f"/applications/{application}")
    if state["status"] != "AWAITING_DOCUMENTS":
        raise ValueError("Application must be AWAITING_DOCUMENTS")
    requests = [
        request
        for request in state["requests"]
        if request["party"] == party
        and request["status"] == "REQUESTED"
        and (request_id is None or request["id"] == request_id)
    ]
    if len(requests) != 1:
        raise ValueError("Select one open " + party + " request with --request-id")
    if not isinstance(answers, dict) or not answers:
        raise ValueError("Provide a non-empty JSON object")
    return api(f'/applications/{application}/requests/{requests[0]["id"]}/documents', answers)


def send_objection(application, reason):
    """Submit a client's objection; the backend queues its process-specific engine message."""
    return api(f"/applications/{application}/objections", {"reason": reason})


def main(kind):
    """Parse one named external-message invocation and print its backend result."""
    parser = argparse.ArgumentParser(description="Simulate one external " + kind + " request")
    if kind == "application":
        source = parser.add_mutually_exclusive_group()
        source.add_argument("--input", type=Path, help="Application JSON file")
        source.add_argument(
            "--interactive", action="store_true", help="Enter applicant details manually"
        )
        parser.add_argument(
            "--product-id", type=uuid.UUID, help="Skip the menu and use this active product"
        )
        parser.add_argument(
            "--email",
            help="Applicant contact address only. Mail delivery uses the fixed backend inbox.",
        )
        parser.add_argument("--key", help="Stable submission key. Defaults to a fresh UUID.")
    elif kind in {"client_documents", "doctor_documents", "objection"}:
        parser.add_argument("--application-id", required=True)
        if kind == "objection":
            parser.add_argument("--reason", help="Override the random objection")
        else:
            source = parser.add_mutually_exclusive_group()
            source.add_argument("--input", type=Path, help="JSON response file")
            source.add_argument("--answers", help="Inline JSON object with Boolean evidence fields")
            parser.add_argument("--request-id")
    else:
        raise ValueError("Unsupported external message kind: " + kind)
    args = parser.parse_args()
    try:
        if kind == "application":
            if args.input:
                if args.product_id or args.email:
                    parser.error("--input already supplies product and email fields")
                data = json.loads(args.input.read_text())
            elif args.interactive:
                if args.email:
                    parser.error("--interactive already prompts for email")
                data = prompt_application(select_product(args.product_id)["id"])
            else:
                data = random_application(args.product_id, args.email)
            if not isinstance(data, dict) or not data:
                parser.error("Provide a nonempty application JSON object")
            key = args.key or str(uuid.uuid4())
            print(f"Submission key (reuse with --key for retries): {key}", file=sys.stderr)
            result = send_application(data, key)
        elif kind == "objection":
            reason = random_reason() if args.reason is None else args.reason
            if args.reason is None:
                print("Generated reason:", reason, file=sys.stderr)
            result = send_objection(args.application_id, reason)
        else:
            party = "CLIENT" if kind == "client_documents" else "DOCTOR"
            if args.input or args.answers is not None:
                answers = json.loads(args.input.read_text() if args.input else args.answers)
            else:
                answers = random_answers(party)
                print("Generated answers:", json.dumps(answers), file=sys.stderr)
            result = send_documents(args.application_id, party, answers, args.request_id)
    except (ValueError, RuntimeError, OSError) as error:
        parser.exit(1, f"Submission failed: {error}\n")
    except (KeyboardInterrupt, EOFError):
        parser.exit(130, "Interrupted. Check application state before retrying.\n")
    print(json.dumps({"mockMessage": kind, "result": result}, indent=2))
