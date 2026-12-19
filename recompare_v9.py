import json
from pathlib import Path
from debug_ocr_v9 import FIELDS, normalize

ocr = json.loads(Path("v9-ocr-fields.json").read_text())
raw_response = json.loads(Path("v9-ai-raw.json").read_text())

ai = json.loads(raw_response["response"])

old = json.loads(Path("v9-result.json").read_text())

review = [
    item for item in old["review"]
    if item["reason"] != "OCR_AI_DISAGREEMENT"
]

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
    "review": review,
    "comparison": {
        "agreements": agreements,
        "disagreements": disagreements,
        "ocrUnmapped": unmapped
    }
}

Path("v9-recompared.json").write_text(
    json.dumps(result, ensure_ascii=False, indent=2)
)

print("一致:", len(agreements), agreements)
print("真正不一致:", len(disagreements), disagreements)
print("OCR 未映射:", len(unmapped), unmapped)
print("结果已保存: v9-recompared.json")
