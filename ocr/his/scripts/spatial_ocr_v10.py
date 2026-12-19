import json
import re
from pathlib import Path

source = json.loads(
    Path("ocr-detailed.json").read_text(encoding="utf-8")
)
items = source["observations"]

FIELDS = {
    "chronicConditionFlag": r"Chronische",
    "inpatientTreatmentFlag": r"Stationäre",
    "psychotherapyFlag": r"Psychother",
    "outpatientTreatment": r"Ambulante",
}

# 针对当前表单校准的空间阈值
MAX_VERTICAL_DISTANCE = 0.035
MIN_HORIZONTAL_GAP = 0.08

def is_answer(text):
    return bool(re.fullmatch(
        r"ja|jạ|nein", text.strip(), re.I
    ))

def parse_answer(text):
    value = text.strip().lower()
    if value in ("ja", "jạ"):
        return True
    if value == "nein":
        return False
    return None

questions = {}
for field, pattern in FIELDS.items():
    matches = [
        item for item in items
        if re.search(pattern, item["text"], re.I)
    ]
    if len(matches) == 1:
        questions[field] = matches[0]

answers = [
    item for item in items
    if is_answer(item["text"])
]

# 每个答案只能分配给一个问题
used = set()
result = {}
review = []

for field, question in questions.items():
    qx = question["x"] + question["width"]
    qy = question["y"] + question["height"] / 2

    candidates = []

    for i, answer in enumerate(answers):
        if i in used:
            continue

        ax = answer["x"]
        ay = answer["y"] + answer["height"] / 2

        vertical = abs(qy - ay)
        horizontal = ax - qx

        if (
            vertical <= MAX_VERTICAL_DISTANCE
            and horizontal >= MIN_HORIZONTAL_GAP
        ):
            candidates.append((vertical, i, answer))

    candidates.sort(key=lambda x: x[0])

    if candidates:
        _, index, answer = candidates[0]
        used.add(index)
        result[field] = parse_answer(answer["text"])
    else:
        result[field] = None
        review.append({
            "field": field,
            "reason": "NO_SPATIAL_MATCH"
        })

Path("v10-spatial-fields.json").write_text(
    json.dumps(result, ensure_ascii=False, indent=2)
)

print("=== SPATIAL OCR RESULT ===")
print(json.dumps(result, ensure_ascii=False, indent=2))
print("=== REVIEW ===")
print(json.dumps(review, ensure_ascii=False, indent=2))
