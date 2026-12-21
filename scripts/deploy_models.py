"""Deploy BPMN, DMN, form and listener resources without starting any instances.

Invocation: python3 scripts/deploy_models.py (from the repository root).
Caller: scripts/start.sh or an operator updating models on a running engine.
When/state: CIB seven must be reachable, before deployment.
Purpose/result: upload the insurance BPMN, its DMNs, Manual Review form and workflow-trace.js together. This
leaves existing instances unchanged and skips identical deployments.
"""

import json
import uuid
import urllib.request
import urllib.error
import os
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MODELS = ROOT / "src/main/resources/bpmn"
BASE = os.getenv("CIBSEVEN_PUBLIC_URL", "http://localhost:8080/engine-rest")


def deploy(base=None):
    """
    Upload the BPMN, DMN and shared listener resources together as one multipart engine deployment.
    Deploy definitions without creating process instances. An optional base selects the
    same engine endpoint used by an importing interactive walkthrough.
    """
    boundary = "insurance-" + uuid.uuid4().hex
    # Compare the complete bundle so unchanged startup runs can reuse a deployment.
    chunks = [
        f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n\r\n{value}\r\n'.encode()
        for key, value in (("deployment-name", "insurance-workflow"), ("enable-duplicate-filtering", "true"))
    ]
    for p in (
        list(MODELS.glob("*.dmn"))
        + list(MODELS.glob("*.js"))
        + [MODELS / "manual-review.html", MODELS / "insurance_process_mod.bpmn"]
    ):
        chunks.append(
            f'--{boundary}\r\nContent-Disposition: form-data; name="{p.name}"; filename="{p.name}"\r\nContent-Type: application/octet-stream\r\n\r\n'.encode()
            + p.read_bytes()
            + b"\r\n"
        )
    chunks.append(f"--{boundary}--\r\n".encode())
    r = urllib.request.Request(
        (base or BASE).rstrip("/") + "/deployment/create",
        b"".join(chunks),
        {"Content-Type": "multipart/form-data; boundary=" + boundary},
    )
    try:
        with urllib.request.urlopen(r, timeout=60) as f:
            result = json.load(f)
            if result.get("id"):
                print("Deployment", result["id"])
            else:
                print("Models unchanged. Using existing deployment.")
    except urllib.error.HTTPError as e:
        raise RuntimeError(e.read().decode())


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(description=__doc__)
    parser.parse_args()
    deploy()
