"""Generate missing local service credentials without replacing existing settings.

Invocation: python3 scripts/configure-local.py (from the repository root).
Caller: scripts/start.sh invokes this before starting containers; operators may also run it.
When/state: initial environment setup, before any application instance is required.
Purpose/result: create missing client, staff and engine tokens in local .env and restrict
its permissions. Existing credentials and business/process state remain unchanged.
"""

from pathlib import Path
import secrets

root = Path(__file__).resolve().parents[1]
env = root / ".env"
content = env.read_text() if env.exists() else ""
lines = content.splitlines()
values = dict(line.split("=", 1) for line in lines if "=" in line and not line.startswith("#"))
for name in ["WORKFLOW_CLIENT_TOKEN", "WORKFLOW_STAFF_TOKEN", "WORKFLOW_ENGINE_TOKEN"]:
    # Keep configured secrets intact; replace only missing or empty assignments.
    if not values.get(name, "").strip():
        lines = [line for line in lines if not line.startswith(name + "=")]
        lines.append(name + "=" + secrets.token_urlsafe(48))
content = "\n".join(lines) + "\n"
env.write_text(content)
# Restrict the credential file to its owner.
env.chmod(0o600)
print("Local service credentials configured in .env")
