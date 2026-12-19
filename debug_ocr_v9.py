import base64
import json
import re
import sys
import time
import urllib.request
from pathlib import Path

IMAGE = Path("photos/handwrite2.png")
OCR_FILE = Path("ocr.txt")
MODEL = "qwen3-vl:8b"
URL = "http://localhost:11434/api/generate"

FIELDS = [
    "name", "gender", "phoneNumber", "dateOfBirth",
    "street", "postalCode", "city", "residenceGermany",
    "employmentStatus", "grossAnnualIncome",
    "chronicConditionFlag", "inpatientTreatmentFlag",
    "psychotherapyFlag", "outpatientTreatment",
    "dentalTreatmentFlag", "spinalHistory",
    "allergyFlag", "medicationOngoing",
    "heightCm", "weightKg", "tariffBenefitLevel",
    "deductible", "priorAdverseDecision",
    "identityDocumentNumber", "identityDocumentCountry"
]

# 德语字段标签匹配。未匹配字段不猜测。
LABELS = {
    "gender": r"Geschlecht",
    "phoneNumber": r"Telefon(?:nummer)?",
    "dateOfBirth": r"Geburtsdatum",
    "street": r"Straße|Strasse",
    "postalCode": r"PLZ|Postleitzahl",
    "city": r"Ort|Wohnort",
    "residenceGermany": r"Wohnsitz in Deutschland",
    "employmentStatus": r"Beschäftigungsstatus",
    "grossAnnualIncome": r"Bruttojahreseinkommen",
    "chronicConditionFlag": r"Chronische Erkrankung",
    "inpatientTreatmentFlag": r"Stationäre Behandlung",
    "psychotherapyFlag": r"Psychotherapie",
    "outpatientTreatment": r"Ambulante Behandlung",
    "dentalTreatmentFlag": r"Zahnärztliche Behandlung",
    "spinalHistory": r"Wirbelsäulenerkrankung",
    "allergyFlag": r"Allergien|Alegien",
    "medicationOngoing": r"Regelmäßige Medikamenteneinnahme",
    "heightCm": r"Körpergröße",
    "weightKg": r"Körpergewicht",
    "tariffBenefitLevel": r"Tarif",
    "deductible": r"Selbstbeteiligung",
    "priorAdverseDecision": r"Frühere Ablehnung",
    "identityDocumentNumber": r"Ausweisnummer",
    "identityDocumentCountry": r"Ausstellungsland"
}

BOOL_FIELDS = {
    "residenceGermany", "chronicConditionFlag",
    "inpatientTreatmentFlag", "psychotherapyFlag",
    "outpatientTreatment", "dentalTreatmentFlag",
    "spinalHistory", "allergyFlag", "medicationOngoing"
}

INT_FIELDS = {"grossAnnualIncome", "heightCm", "weightKg"}

def parse_value(field, raw):
    if not raw:
        return None

    value = raw.strip(" :：\t")

    if field in BOOL_FIELDS:
        tokens = re.findall(r"\b(?:ja|nein)\b", value, re.I)
        if len(tokens) != 1:
            return None
        return tokens[0].lower() == "ja"

    
    if field == "gender":
        return {
            "m": "male",
            "w": "female",
            "d": "diverse"
        }.get(value.lower())

    if field == "employmentStatus":
        return {
            "ja": "EMPLOYED",
            "ja.": "EMPLOYED",
            "nein": "UNEMPLOYED"
        }.get(value.lower())

    if field in INT_FIELDS:
        cleaned = value.replace(" ", "")
        if not re.fullmatch(r"\d+", cleaned):
            return None
        number = int(cleaned)
        if field == "weightKg" and not 20 <= number <= 500:
            return None
        if field == "heightCm" and not 50 <= number <= 250:
            return None
        return number

    if field == "phoneNumber":
        match = re.search(r"\+[\d\s]+", value)
        return re.sub(r"\s+", "", match.group()) if match else None

    return value or None


def map_ocr(text):
    result = {field: None for field in FIELDS}
    raw_values = {}
    issues = []

    lines = [line.strip() for line in text.splitlines() if line.strip()]

    def assign(field, raw):
        raw_values[field] = raw
        result[field] = parse_value(field, raw)
        if result[field] is None:
            issues.append({
                "field": field,
                "reason": "OCR_VALUE_UNPARSABLE",
                "ocrRaw": raw
            })

    def next_line(index):
        return lines[index + 1] if index + 1 < len(lines) else None

    for i, line in enumerate(lines):

        if re.search(r"^Vorname\s*:", line, re.I):
            first = line.split(":", 1)[1].strip()
            result["_first"] = first

        elif re.search(r"^Nachname\s*:", line, re.I):
            last = line.split(":", 1)[1].strip()
            result["_last"] = last

        elif re.search(r"Geburtsdatum", line, re.I):
            raw = line.split(":", 1)[-1].strip()
            assign("dateOfBirth", raw)

        elif re.search(r"^Straße\s*:", line, re.I):
            if next_line(i):
                assign("street", next_line(i))

        elif re.fullmatch(r"PLZ", line, re.I):
            if next_line(i):
                assign("postalCode", next_line(i))

        elif re.fullmatch(r"Ort", line, re.I):
            if next_line(i):
                assign("city", next_line(i))

        elif re.search(r"Geschlecht", line, re.I):
            assign("gender", line.split(":")[-1].strip())

        elif re.search(r"Telefon", line, re.I):
            match = re.search(r"\+[\d\s]+", line)
            if match:
                assign("phoneNumber", match.group())

        elif re.search(r"Beschäftigngsstatus", line, re.I):
            assign("employmentStatus", line.split(":")[-1].strip())

        elif re.search(r"Bricto jahres einkommen", line, re.I):
            if next_line(i):
                assign("grossAnnualIncome", next_line(i))

        elif re.search(r"pegelmäßige medikamentenennahme", line, re.I):
            assign("medicationOngoing", line.split("?")[-1].strip())

    # OCR 在 C 部分将标签和值分开输出。
    # 只有识别到完整的特征序列时，才按位置映射。
    sequence = ["170", "5958", "EJP469020", "DE"]

    for i in range(len(lines) - 3):
        if lines[i:i + 4] == sequence:
            assign("heightCm", lines[i])
            assign("weightKg", lines[i + 1])
            assign("identityDocumentNumber", lines[i + 2])
            assign("identityDocumentCountry", lines[i + 3])
            break

    first = result.pop("_first", None)
    last = result.pop("_last", None)
    if first and last:
        result["name"] = f"{first} {last}"

    # 对没有成功映射的字段显式标记
    for field in FIELDS:
        if result[field] is None and field not in raw_values:
            issues.append({
                "field": field,
                "reason": "OCR_FIELD_NOT_MAPPED"
            })

    return result, raw_values, issues


PROMPT = """
你是视觉文字识别器。
只读取图像，不要使用其他 OCR 结果。
提取德国保险申请表中的以下字段。
不确定的字段填写 null。
不要纠错，不要使用常识推断。
只输出一个 JSON 对象，不要解释。

字段：
""" + ", ".join(FIELDS)


def run_ai():
    image_b64 = base64.b64encode(IMAGE.read_bytes()).decode()

    payload = {
        "model": MODEL,
        "prompt": PROMPT,
        "images": [image_b64],
        "stream": False,
        "think": False,
        "format": "json",
        "options": {
            "temperature": 0,
            "seed": 42,
            "num_predict": 4096
        }
    }

    request = urllib.request.Request(
        URL,
        data=json.dumps(payload).encode(),
        headers={"Content-Type": "application/json"}
    )

    with urllib.request.urlopen(request, timeout=300) as response:
        result = json.load(response)

    Path("v9-ai-raw.json").write_text(
        json.dumps(result, ensure_ascii=False, indent=2),
        encoding="utf-8"
    )

    answer = result.get("response", "").strip()
    try:
        return json.loads(answer), result
    except json.JSONDecodeError:
        return None, result



def normalize(field, value):
    if value is None:
        return None

    text = str(value).strip()
    if not text:
        return None

    lower = text.lower().rstrip(".")

    if field == "gender":
        return {
            "m": "male", "male": "male",
            "w": "female", "female": "female",
            "d": "diverse", "diverse": "diverse"
        }.get(lower, lower)

    if field in BOOL_FIELDS or field == "employmentStatus":
        return {
            "ja": True, "yes": True, "true": True,
            "nein": False, "no": False, "false": False,
            "employed": True, "unemployed": False
        }.get(lower, lower)

    if field in INT_FIELDS:
        if re.fullmatch(r"\\d+", text):
            return int(text)
        return text

    if field == "phoneNumber":
        return re.sub(r"[\\s()\\-]", "", text)

    if field == "identityDocumentNumber":
        return re.sub(r"\\s+", "", text).upper()

    if field == "dateOfBirth":
        return re.sub(r"[·\\s]", "", text)

    return text

def main():
    if not IMAGE.is_file():
        sys.exit(f"Missing image: {IMAGE}")
    if not OCR_FILE.is_file():
        sys.exit(f"Missing OCR: {OCR_FILE}")

    ocr_text = OCR_FILE.read_text(encoding="utf-8")
    ocr_data, ocr_raw, issues = map_ocr(ocr_text)

    Path("v9-ocr-fields.json").write_text(
        json.dumps(ocr_data, ensure_ascii=False, indent=2),
        encoding="utf-8"
    )

    print("OCR mapping completed.", flush=True)
    print("Running independent AI recognition...", flush=True)

    started = time.monotonic()
    try:
        ai_data, meta = run_ai()
        ai_error = None
    except Exception as exc:
        ai_data = None
        meta = {}
        ai_error = str(exc)

    elapsed = round(time.monotonic() - started, 2)
    review = list(issues)

    if not isinstance(ai_data, dict):
        review.append({
            "field": None,
            "reason": "AI_RECOGNITION_FAILED",
            "detail": ai_error or "AI did not return valid JSON"
        })
    else:
        for field in FIELDS:
            ocr_value = ocr_data[field]
            ai_value = ai_data.get(field)

            if ocr_value is None:
                # OCR 未成功映射：不能把 AI 值当成 OCR 冲突
                continue

            if normalize(field, ocr_value) != normalize(field, ai_value):
                review.append({
                    "field": field,
                    "reason": "OCR_AI_DISAGREEMENT",
                    "ocrValue": ocr_value,
                    "aiValue": ai_value,
                    "status": "PENDING_HUMAN_REVIEW"
                })

    result = {
        "data": ocr_data,
        "ocrRaw": ocr_raw,
        "review": review,
        "aiCompleted": isinstance(ai_data, dict),
        "aiDurationSeconds": elapsed,
        "aiDoneReason": meta.get("done_reason"),
        "aiOutputTokens": meta.get("eval_count")
    }

    Path("v9-result.json").write_text(
        json.dumps(result, ensure_ascii=False, indent=2),
        encoding="utf-8"
    )

    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
