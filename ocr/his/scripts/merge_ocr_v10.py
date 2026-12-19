import json
import re
from pathlib import Path
from debug_ocr_v9 import FIELDS, normalize

def load(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))

def save(path, data):
    Path(path).write_text(
        json.dumps(data, ensure_ascii=False, indent=2),
        encoding="utf-8"
    )

ocr = load("v9-ocr-fields.json")
old = load("v9-result.json")
detailed = load("ocr-detailed.json")
ai_response = load("v9-ai-raw.json")
ai = json.loads(ai_response["response"])

items = detailed["observations"]

QUESTIONS = {
    "chronicConditionFlag": r"Chronische",
    "inpatientTreatmentFlag": r"Stationäre",
    "psychotherapyFlag": r"Psychother",
    "outpatientTreatment": r"Ambulante",
}

def box(item):
    return {
        "x": item["x"],
        "y": item["y"],
        "width": item["width"],
        "height": item["height"]
    }

def center_y(item):
    return item["y"] + item["height"] / 2

def parse_bool(raw):
    value = raw.strip().lower()
    if value == "ja":
        return True, False
    if value == "nein":
        return False, False
    if value == "jạ":
        return None, True
    return None, True

# 只选取健康问答区域的独立答案
answers = [
    (i, item) for i, item in enumerate(items)
    if 0.20 <= item["y"] <= 0.40
    and re.fullmatch(r"ja|jạ|nein", item["text"].strip(), re.I)
    and item["x"] > 0.40
]

evidence = {}
spatial_review = []
used = set()

for field, pattern in QUESTIONS.items():
    questions = [
        item for item in items
        if re.search(pattern, item["text"], re.I)
    ]

    if len(questions) != 1:
        spatial_review.append({
            "field": field,
            "reason": "QUESTION_NOT_UNIQUELY_FOUND"
        })
        continue

    q = questions[0]
    q_right = q["x"] + q["width"]

    candidates = []
    for index, answer in answers:
        if index in used:
            continue

        distance = abs(center_y(q) - center_y(answer))
        gap = answer["x"] - q_right

        if distance <= 0.035 and gap >= 0.08:
            candidates.append((distance, index, answer))

    candidates.sort(key=lambda t: t[0])

    if not candidates:
        spatial_review.append({
            "field": field,
            "reason": "NO_SPATIAL_MATCH"
        })
        continue

    distance, index, answer = candidates[0]
    used.add(index)

    value, ambiguous = parse_bool(answer["text"])

    evidence[field] = {
        "rawText": answer["text"],
        "confidence": answer["confidence"],
        "boundingBox": box(answer),
        "questionText": q["text"],
        "questionBoundingBox": box(q),
        "verticalDistance": round(distance, 5),
        "reviewRequired": ambiguous
    }

    # 只填补原本没有 OCR 结果的字段
    if ocr.get(field) is None:
        ocr[field] = value

    if ambiguous:
        spatial_review.append({
            "field": field,
            "reason": "AMBIGUOUS_OCR_CHARACTER",
            "ocrRaw": answer["text"],
            "status": "PENDING_HUMAN_REVIEW"
        })

# 旧 review 去除已被空间映射成功解决的缺失项
review = []
for item in old["review"]:
    if item["reason"] == "OCR_AI_DISAGREEMENT":
        continue
    if (
        item["reason"] == "OCR_FIELD_NOT_MAPPED"
        and ocr.get(item["field"]) is not None
    ):
        continue
    review.append(item)

review.extend(spatial_review)

agreements = []
disagreements = []
unmapped = []

for field in FIELDS:
    ocr_value = ocr.get(field)
    ai_value = ai.get(field)

    if ocr_value is None:
        unmapped.append(field)
        continue

    if normalize(field, ocr_value) == normalize(field, ai_value):
        agreements.append(field)
    else:
        disagreements.append(field)
        review.append({
            "field": field,
            "reason": "OCR_AI_DISAGREEMENT",
            "ocrValue": ocr_value,
            "aiValue": ai_value,
            "status": "PENDING_HUMAN_REVIEW"
        })

result = {
    "data": ocr,
    "ocrRaw": old.get("ocrRaw", {}),
    "spatialEvidence": evidence,
    "review": review,
    "comparison": {
        "agreements": agreements,
        "disagreements": disagreements,
        "ocrUnmapped": unmapped
    }
}

save("v10-result.json", result)

print("一致:", len(agreements), agreements)
print("不一致:", len(disagreements), disagreements)
print("OCR 未映射:", len(unmapped), unmapped)
print("空间证据:", json.dumps(evidence, ensure_ascii=False, indent=2))
print("结果已保存: v10-result.json")
