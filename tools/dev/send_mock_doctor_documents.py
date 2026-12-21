# python3 tools/dev/send_mock_doctor_documents.py --application-id UUID  # Answer an open doctor request.
# --answers '{"physicianReport":true}' or --input response.json supplies fixed answers.
# --request-id UUID targets a specific request.

import sys
from pathlib import Path

if __package__ in (None, ""):
    sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from tools.dev.mock_messages import main

if __name__ == "__main__":
    main("doctor_documents")
