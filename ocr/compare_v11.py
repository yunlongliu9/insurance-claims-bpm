import json
import re
from pathlib import Path

OCR_DIR = Path(__file__).resolve().parent

ocr = json.loads(
    (OCR_DIR / "v11-result.json").read_text()
)
raw_ai = json.loads(
    (OCR_DIR / "v9-ai-raw.json").read_text()
)
# Ollama /api/generate 的 response 通常是 JSON 字符串
ai = raw_ai
if isinstance(raw_ai, dict) and "response" in raw_ai:
    ai = raw_ai["response"]
if isinstance(ai, str):
    ai = json.loads(ai)

if not isinstance(ai, dict):
    raise ValueError("AI response must be a JSON object")

def normalize(value):
    if isinstance(value, bool):
        return value
    if value is None:
        return None
    if isinstance(value, (int, float)):
        return value
    s = str(value).strip().casefold()
    if s in ("ja", "true", "yes"):
        return True
    if s in ("nein", "false", "no"):
        return False
    s = re.sub(r"\s+", "", s)
    if re.fullmatch(r"\d+(?:\.\d+)?", s):
        return float(s)
    return s

report = {
    "agreements": [],
    "disagreements": [],
    "review": [],
}

for field, item in ocr["fields"].items():
    if item["status"] != "MAPPED":
        report["review"].append({
            "field": field,
            "reason": item["reason"],
            "ocrEvidence": item["evidence"],
        })
        continue

    ocr_value = item["value"]

    if field not in ai or ai[field] is None:
        report["review"].append({
            "field": field,
            "reason": "AI_VALUE_MISSING",
        })
        continue

    ai_value = ai[field]

    entry = {
        "field": field,
        "ocrValue": ocr_value,
        "aiValue": ai_value,
        "ocrEvidence": item["evidence"],
    }

    if normalize(ocr_value) == normalize(ai_value):
        report["agreements"].append(entry)
    else:
        report["disagreements"].append(entry)
        report["review"].append({
            **entry,
            "reason": "OCR_AI_DISAGREEMENT",
        })

Path("v11-comparison.json").write_text(
    json.dumps(report, ensure_ascii=False, indent=2),
    encoding="utf-8",
)

print("一致:", len(report["agreements"]))
print("不一致:", len(report["disagreements"]))
print("待复核:", len(report["review"]))
print("已保存: v11-comparison.json")
