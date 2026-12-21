# Shared authenticated HTTP client for the development scripts.

import json
import os
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def setting(key, default=""):
    """Read one setting, preferring the environment over local .env without displaying secrets."""
    if key in os.environ:
        return os.environ[key]
    path = ROOT / ".env"
    if path.exists():
        for line in path.read_text().splitlines():
            name, separator, value = line.partition("=")
            if separator and name.strip() == key:
                return value.strip().strip("\"'")
    return default


def service_token(role):
    """Select a client or staff service credential for an explicit API operation."""
    if role not in {"CLIENT", "STAFF"}:
        raise ValueError("Development API callers must select CLIENT or STAFF")
    key = "WORKFLOW_" + role + "_TOKEN"
    token = setting(key)
    if not token:
        raise RuntimeError("Configure " + key + " before calling the application")
    return token


def request(base, path, data=None, headers=None):
    """Send JSON to one configured service and decode its JSON response."""
    body = json.dumps(data).encode() if data is not None else None
    request_headers = {"Content-Type": "application/json"}
    request_headers.update(headers or {})
    http_request = urllib.request.Request(base.rstrip("/") + path, body, request_headers)
    try:
        with urllib.request.urlopen(http_request, timeout=60) as response:
            content = response.read()
            return json.loads(content) if content else None
    except urllib.error.HTTPError as error:
        raise RuntimeError(f"{path}: {error.code} {error.read().decode()}") from error


def api(path, data=None, headers=None, role="CLIENT"):
    """Call the business API using client credentials, or staff credentials when selected."""
    request_headers = {"Authorization": "Bearer " + service_token(role)}
    request_headers.update(headers or {})
    return request(
        setting("INSURANCE_API_URL", "http://localhost:8081"),
        path,
        data,
        request_headers,
    )
