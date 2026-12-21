"""Shared terminal prompts for product setup and the interactive BPMN walkthrough."""

import json
import math
from pathlib import Path


def text(label, default=None, optional=False):
    """Read a value; q exits safely and blank input only accepts an explicit default."""
    while True:
        value = input(label + (f" [{default}]" if default is not None else "") + ": ").strip()
        if value.lower() in {"q", "quit"}:
            raise KeyboardInterrupt
        if value:
            return value
        if default is not None:
            return default
        if optional:
            return ""
        print("A value is required.")


def choose(title, options):
    """Present numbered choices without selecting any business outcome implicitly."""
    print("\n" + title)
    for index, option in enumerate(options, 1):
        print(f"  {index}. {option}")
    print("  0. Pause / exit")
    while True:
        value = text("Choose")
        if value == "0":
            raise KeyboardInterrupt
        if value.isdigit() and 1 <= int(value) <= len(options):
            return int(value) - 1
        print("Choose one of the displayed numbers.")


def choose_product(products):
    """Display every API field and return the selected product unchanged."""
    options = [
        "Product\n" + json.dumps(product, indent=2, ensure_ascii=False) + "\n"
        for product in products
    ]
    return products[choose("Select an insurance product", options)]


def yes(label):
    """Require an explicit yes/no answer, including every medical answer and send confirmation."""
    return choose(label, ["Yes", "No"]) == 0


def number(label, integer=False):
    """Read a finite, nonnegative number; domain-specific limits remain backend validation."""
    while True:
        try:
            value = int(text(label)) if integer else float(text(label))
            if value >= 0 and math.isfinite(value):
                return value
        except (ValueError, OverflowError):
            pass
        print("Enter a nonnegative " + ("whole number." if integer else "finite number."))


def json_file(label):
    """Load a caller-supplied JSON object without persisting or displaying its full contents."""
    while True:
        try:
            value = json.loads(Path(text(label)).expanduser().read_text())
            if isinstance(value, dict):
                return value
            print("The file must contain one JSON object.")
        except (OSError, ValueError) as error:
            print("Could not load JSON:", error)


MEDICAL_FLAGS = {
    "dentalTreatmentFlag": "Current dental treatment",
    "chronicConditionFlag": "Chronic condition",
    "inpatientTreatmentFlag": "Inpatient treatment",
    "psychotherapyFlag": "Psychotherapy",
    "spinalHistory": "Spinal history",
    "allergyFlag": "Allergies",
    "medicationOngoing": "Ongoing medication",
    "priorAdverseDecision": "Previous adverse insurance decision",
    "outpatientTreatment": "Outpatient treatment",
}


def prompt_application(product_id):
    """Read the client fields for a selected product without preset medical answers."""
    data = {"insuranceTypeId": product_id}
    for field, label in [
        ("name", "Applicant name"),
        ("email", "Client email"),
        ("dateOfBirth", "Birth date YYYY-MM-DD"),
        ("coverageStart", "Coverage start YYYY-MM-DD"),
        ("coverageEnd", "Coverage end YYYY-MM-DD"),
        ("identityDocumentNumber", "Identity document number"),
        ("identityDocumentCountry", "Identity issuing country"),
    ]:
        data[field] = text(label)
    for field, label in [
        ("doctorEmail", "Doctor email (blank if not supplied)"),
        ("gender", "Gender (optional)"),
        ("phoneNumber", "Phone number (optional)"),
    ]:
        value = text(label, optional=True)
        if value:
            data[field] = value
    employment = ["EMPLOYED", "SELF_EMPLOYED", "UNEMPLOYED", "STUDENT", "RETIRED"]
    data["employmentStatus"] = employment[choose("Employment", employment)]
    data["tariffBenefitLevel"] = ["STANDARD", "PREMIUM"][choose("Tariff", ["STANDARD", "PREMIUM"])]
    data["residenceGermany"] = yes("Resident in Germany?")
    data["grossAnnualIncome"] = number("Gross annual income", integer=True)
    data["bmi"] = number("BMI")
    data["deductible"] = number("Deductible")
    for field, label in MEDICAL_FLAGS.items():
        data[field] = yes(label + "?")
    return data
