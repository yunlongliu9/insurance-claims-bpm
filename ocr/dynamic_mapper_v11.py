import json
import re
import sys
import unicodedata
from pathlib import Path
from difflib import SequenceMatcher

OCR_DIR = Path(__file__).resolve().parent

SOURCE = OCR_DIR / "ocr-detailed.json"
OUTPUT = OCR_DIR / "v11-result.json"

# 字段定义：只描述字段语义，不描述某张表单的内容或坐标。
# aliases 是表单问题/标签的常见写法，而不是测试数据中的答案。
SCHEMA = {
    "name": {
        "type": "text",
        "aliases": ["Vorname", "Name", "Nachname"],
    },
    "dateOfBirth": {
        "type": "date",
        "aliases": ["Geburtsdatum", "Geboren am"],
    },
    "street": {
        "type": "text",
        "aliases": ["Straße", "Strasse", "Anschrift"],
    },
    "postalCode": {
        "type": "postal",
        "aliases": ["PLZ", "Postleitzahl"],
    },
    "city": {
        "type": "text",
        "aliases": ["Wohnort", "Ort", "Stadt"],
    },
    "gender": {
        "type": "gender",
        "aliases": ["Geschlecht"],
    },
    "phoneNumber": {
        "type": "phone",
        "aliases": ["Telefonnummer", "Telefon", "Mobilnummer"],
    },
    "residenceGermany": {
        "type": "bool",
        "aliases": [
            "Wohnsitz in Deutschland",
            "Wohnhaft in Deutschland",
            "Hauptwohnsitz Deutschland",
        ],
    },
    "employmentStatus": {
        "type": "text",
        "aliases": ["Beschäftigungsstatus", "Erwerbsstatus"],
    },
    "grossAnnualIncome": {
        "type": "money",
        "aliases": [
            "Bruttojahreseinkommen",
            "Brutto Jahreseinkommen",
            "Jahresbruttoeinkommen",
        ],
    },
    "chronicConditionFlag": {
        "type": "bool",
        "aliases": ["Chronische Erkrankungen", "Chronische Krankheit"],
    },
    "inpatientTreatmentFlag": {
        "type": "bool",
        "aliases": ["Stationäre Behandlung", "Krankenhausaufenthalt"],
    },
    "psychotherapyFlag": {
        "type": "bool",
        "aliases": ["Psychotherapie", "Psychotherapeutische Behandlung"],
    },
    "outpatientTreatment": {
        "type": "bool",
        "aliases": ["Ambulante Behandlung"],
    },
    "dentalTreatmentFlag": {
        "type": "bool",
        "aliases": ["Zahnbehandlung", "Zahnärztliche Behandlung"],
    },
    "spinalHistory": {
        "type": "bool",
        "aliases": ["Wirbelsäulenerkrankung", "Wirbelsäulen Erkrankung"],
    },
    "allergyFlag": {
        "type": "bool",
        "aliases": ["Allergien", "Allergische Erkrankungen"],
    },
    "medicationOngoing": {
        "type": "bool",
        "aliases": ["Regelmäßige Medikamenteneinnahme", "Dauermedikation"],
    },
    "heightCm": {
        "type": "number",
        "aliases": ["Körpergröße", "Größe in cm"],
    },
    "weightKg": {
        "type": "number",
        "aliases": ["Körpergewicht", "Gewicht in kg"],
    },
    "identityDocumentNumber": {
        "type": "id",
        "aliases": ["Ausweisnummer", "Dokumentennummer"],
    },
    "identityDocumentCountry": {
        "type": "country",
        "aliases": ["Ausstellungsland", "Ausstellender Staat"],
    },
    "tariffBenefitLevel": {
        "type": "text",
        "aliases": ["Tarif", "Leistungsstufe", "Versicherungstarif"],
    },
    "deductible": {
        "type": "money",
        "aliases": ["Selbstbeteiligung", "Selbstbehalt"],
    },
    "priorAdverseDecision": {
        "type": "bool",
        "aliases": ["Antrag abgelehnt", "Vorversicherung abgelehnt"],
    },
}

def normalize_text(value):
    s = unicodedata.normalize("NFKC", str(value)).casefold()
    s = s.replace("ß", "ss")
    s = s.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
    return re.sub(r"[^a-z0-9]+", " ", s).strip()

def similarity(a, b):
    a, b = normalize_text(a), normalize_text(b)
    if not a or not b:
        return 0.0
    if a == b:
        return 1.0
    if b in a or a in b:
        return min(len(a), len(b)) / max(len(a), len(b))
    return SequenceMatcher(None, a, b).ratio()

def bounds(o):
    return {
        k: o[k] for k in ("x", "y", "width", "height")
    }

def cx(o):
    return o["x"] + o["width"] / 2

def cy(o):
    return o["y"] + o["height"] / 2

def parse_value(raw, kind):
    s = raw.strip()
    lower = normalize_text(s)

    if kind == "bool":
        if lower == "ja":
            return True
        if lower == "nein":
            return False
        return None

    if kind == "gender":
        mapping = {
            "m": "male", "maennlich": "male",
            "w": "female", "weiblich": "female",
            "d": "diverse", "divers": "diverse",
        }
        return mapping.get(lower)

    if kind == "number":
        s = s.replace(",", ".").strip()
        if re.fullmatch(r"\d{1,3}(?:\.\d+)?", s):
            return float(s) if "." in s else int(s)
        return None

    if kind == "money":
        s = re.sub(r"[\s€]", "", s)
        if re.fullmatch(r"\d{1,9}", s):
            return int(s)
        return None

    if kind == "postal":
        return s if re.fullmatch(r"\d{5}", s) else None

    if kind == "phone":
        clean = re.sub(r"[\s()/-]", "", s)
        return clean if re.fullmatch(r"\+?\d{6,16}", clean) else None

    if kind == "date":
        clean = re.sub(r"\s+", "", s)
        return clean if re.fullmatch(
            r"\d{1,2}\.\d{1,2}\.\d{4}", clean
        ) else None

    if kind == "country":
        return s.upper() if re.fullmatch(r"[A-Za-z]{2}", s) else None

    if kind == "id":
        return s if re.fullmatch(r"[A-Za-z0-9 -]{5,30}", s) else None

    if kind == "text":
        return s if s and len(s) <= 100 else None

    return None

def label_score(text, aliases):
    return max(similarity(text, alias) for alias in aliases)

def find_labels(items):
    found = {}
    for field, spec in SCHEMA.items():
        candidates = []

        for i, item in enumerate(items):
            raw = item["text"].strip()
            score = label_score(raw, spec["aliases"])

            # 标签可能与填写内容位于同一 OCR observation：
            # 例如 "Geschlecht (m/w/d): m"。
            prefix = re.split(r"[:：?？]", raw, maxsplit=1)[0]
            score = max(score, label_score(prefix, spec["aliases"]))

            if score >= 0.72:
                candidates.append({
                    "index": i,
                    "score": score,
                    "observation": item,
                })

        candidates.sort(key=lambda c: c["score"], reverse=True)
        found[field] = candidates
    return found

def candidate_value(label, candidate, kind):
    # 同一 OCR 文本中的冒号后内容优先
    if label is candidate:
        parts = re.split(r"[:：]", label["text"], maxsplit=1)
        if len(parts) != 2:
            return None, None
        raw = parts[1].strip()
        return parse_value(raw, kind), raw

    return parse_value(candidate["text"], kind), candidate["text"]

def spatial_score(label, candidate):
    dx = candidate["x"] - (label["x"] + label["width"])
    dy = abs(cy(candidate) - cy(label))

    # 支持同行右侧答案，也容许不同文字框的基线错位。
    if dx >= -0.02 and dy <= 0.055:
        return max(0.0, 1.0 - dy / 0.055) * 0.75 + 0.25

    # 下一行、近似同列的输入区域
    below = cy(label) - cy(candidate)
    if 0 < below <= 0.055 and abs(cx(label) - cx(candidate)) < 0.22:
        return max(0.0, 0.65 - below * 5)

    return 0.0

def make_evidence(label, answer, raw, score):
    return {
        "questionRaw": label["text"],
        "questionBox": bounds(label),
        "answerRaw": raw,
        "answerBox": bounds(answer),
        "ocrConfidence": answer.get("confidence"),
        "mappingScore": round(score, 4),
    }

def map_field(field, spec, labels, items, all_labels):
    if not labels:
        return {
            "value": None,
            "status": "UNMAPPED",
            "reason": "LABEL_NOT_FOUND",
            "evidence": [],
        }

    # 不自动猜测重复标签对应哪一个字段实例。
    if len(labels) > 1 and labels[1]["score"] >= labels[0]["score"] - 0.04:
        return {
            "value": None,
            "status": "REVIEW",
            "reason": "MULTIPLE_LABELS",
            "evidence": [],
        }

    label_entry = labels[0]
    label = label_entry["observation"]
    label_index = label_entry["index"]

    candidates = []

    for i, item in enumerate(items):
        if i != label_index and i in all_labels:
            continue

        value, raw = candidate_value(label, item, spec["type"])
        if value is None:
            continue

        score = 1.0 if i == label_index else spatial_score(label, item)
        if score <= 0:
            continue

        candidates.append({
            "index": i,
            "value": value,
            "raw": raw,
            "score": score,
            "item": item,
        })

    candidates.sort(key=lambda c: c["score"], reverse=True)

    if not candidates:
        return {
            "value": None,
            "status": "UNMAPPED",
            "reason": "NO_VALID_ANSWER",
            "evidence": [{
                "questionRaw": label["text"],
                "questionBox": bounds(label),
            }],
        }

    best = candidates[0]
    evidence = make_evidence(
        label, best["item"], best["raw"], best["score"]
    )

    # 分数相近时，不能任意选一个。
    ambiguous = (
        len(candidates) > 1
        and candidates[1]["score"] >= best["score"] - 0.10
    )

    if ambiguous:
        return {
            "value": None,
            "status": "REVIEW",
            "reason": "MULTIPLE_ANSWER_CANDIDATES",
            "evidence": [
                evidence,
                make_evidence(
                    label,
                    candidates[1]["item"],
                    candidates[1]["raw"],
                    candidates[1]["score"],
                ),
            ],
        }

    # 低可信空间关联只给候选，不自动确认。
    if best["score"] < 0.70:
        return {
            "value": None,
            "status": "REVIEW",
            "reason": "LOW_MAPPING_CONFIDENCE",
            "evidence": [evidence],
        }

    return {
        "value": best["value"],
        "status": "MAPPED",
        "reason": None,
        "evidence": [evidence],
    }

def main():
    data = json.loads(SOURCE.read_text(encoding="utf-8"))
    items = data["observations"]

    labels = find_labels(items)

    # 防止将其他字段的标签误当作当前字段的答案
    all_labels = {
        entry["index"]
        for matches in labels.values()
        for entry in matches
        if entry["score"] >= 0.85
    }

    result = {
        "engine": "Apple Vision",
        "mapper": "dynamic-v11",
        "fields": {},
        "review": [],
    }

    for field, spec in SCHEMA.items():
        mapped = map_field(
            field, spec, labels[field], items, all_labels
        )
        result["fields"][field] = mapped

        if mapped["status"] != "MAPPED":
            result["review"].append({
                "field": field,
                "reason": mapped["reason"],
            })

    OUTPUT.write_text(
        json.dumps(result, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )

    counts = {}
    for item in result["fields"].values():
        counts[item["status"]] = counts.get(item["status"], 0) + 1

    print("=== V11 DYNAMIC OCR ===")
    print("状态统计:", counts)
    for field, item in result["fields"].items():
        print(
            f"{field:30} "
            f"{item['status']:10} "
            f"{str(item['value']):20} "
            f"{item['reason'] or ''}"
        )
    print("已保存:", OUTPUT)

if __name__ == "__main__":
    main()
