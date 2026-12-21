# python3 tools/dev/send_mock_application.py  # Choose a product, then submit a random applicant.
# --product-id UUID skips the menu. Add --interactive to enter answers.
# --input application.json --key KEY replays a fixed submission.
# --email ADDRESS sets applicant contact data only.

import sys
from pathlib import Path

if __package__ in (None, ""):
    sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from tools.dev.mock_messages import main

if __name__ == "__main__":
    main("application")
