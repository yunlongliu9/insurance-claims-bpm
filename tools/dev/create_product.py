# python3 tools/dev/create_product.py  # Save a random product.
# --interactive prompts for terms. --input product.json submits fixed terms.

import argparse
import json
import random
import sys
import uuid
from pathlib import Path

if __package__ in (None, ""):
    sys.path.insert(0, str(Path(__file__).resolve().parents[2]))

from tools.dev.api_client import api
from tools.dev.prompts import number, text, yes


def random_product():
    """Generate synthetic terms with thresholds compatible with the walkthrough applicant."""
    suffix = uuid.uuid4().hex[:12].upper()
    return {
        "code": f"DEMO-{suffix}",
        "name": f"Demo Health {suffix}",
        "currency": "EUR",
        "contractTerms": "Synthetic health coverage for development use only.",
        "allowedEmployment": "EMPLOYED,SELF_EMPLOYED",
        "requireGermanResidence": True,
        "monthlyPremium": random.randrange(150, 501, 10),
        "minimumEmployeeIncome": random.randrange(65000, 90001, 1000),
        "minimumAge": random.randint(18, 25),
        "manualReviewAge": random.randint(45, 55),
        "maximumAge": random.randint(60, 70),
        "automaticMinimumBmi": random.choice([17.5, 18, 18.5]),
        "automaticMaximumBmi": random.randint(28, 32),
        "premiumMinimumDeductible": random.choice([500, 750, 1000, 1250]),
    }


def prompt_product():
    """Collect product terms and underwriting thresholds without preset business values."""
    data = {
        field: text(label)
        for field, label in [
            ("code", "Product code"),
            ("name", "Product name"),
            ("currency", "Currency code, e.g. EUR"),
            ("contractTerms", "Contract terms"),
            ("allowedEmployment", "Allowed employment categories, comma-separated"),
        ]
    }
    for field, label in [
        ("monthlyPremium", "Monthly premium"),
        ("minimumEmployeeIncome", "Minimum employee annual income"),
        ("automaticMinimumBmi", "Automatic minimum BMI"),
        ("automaticMaximumBmi", "Automatic maximum BMI"),
        ("premiumMinimumDeductible", "Minimum deductible for automatic premium tariff"),
    ]:
        data[field] = number(label)
    for field, label in [
        ("minimumAge", "Minimum entry age"),
        ("maximumAge", "Maximum entry age"),
        ("manualReviewAge", "Age above which manual review is required"),
    ]:
        data[field] = number(label, integer=True)
    data["requireGermanResidence"] = yes("Require German residence?")
    return data


def create_product(data):
    """Submit one configuration as staff and return the persisted product, including its UUID."""
    if not isinstance(data, dict) or not data:
        raise ValueError("Expected a nonempty product JSON object")
    return api("/products", data, role="STAFF")


def main():
    """Create one product using the selected mode and print the saved record."""
    parser = argparse.ArgumentParser(description="Save a random product by default.")
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument(
        "--interactive", action="store_true", help="Enter and confirm terms manually"
    )
    modes.add_argument("--input", type=Path, help="Product configuration JSON file")
    args = parser.parse_args()
    try:
        if args.interactive:
            data = prompt_product()
            if not yes("Create this product in the configured database?"):
                return
        elif args.input:
            data = json.loads(args.input.read_text())
        else:
            data = random_product()
        print(json.dumps(create_product(data), indent=2))
    except (KeyboardInterrupt, EOFError):
        parser.exit(130, "Interrupted. Check existing products before retrying.\n")
    except (OSError, ValueError, RuntimeError) as error:
        parser.exit(1, f"Product creation failed: {error}\n")


if __name__ == "__main__":
    main()
