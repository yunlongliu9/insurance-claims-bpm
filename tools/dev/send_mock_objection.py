# python3 tools/dev/send_mock_objection.py --application-id UUID  # Object during the objection period.
# --reason "Dispute terms" replaces the random reason.

import sys
from pathlib import Path

if __package__ in (None, ""):
    sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from tools.dev.mock_messages import main

if __name__ == "__main__":
    main("objection")
