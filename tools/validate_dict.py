#!/usr/bin/env python3
"""Validate assets/dict.json for syntax, duplicate keys, placeholders, HTML tags,
known mistranslations, and template-hijack regression safety."""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DICT_PATH = ROOT / "assets" / "dict.json"

FMT_PAT = re.compile(r"%(\d+\$)?[sd]")
ICU_VAR_PAT = re.compile(r"\{([a-zA-Z_][a-zA-Z0-9_]*)\}")
HTML_TAG_PAT = re.compile(r"</?([a-zA-Z][a-zA-Z0-9]*)\b[^>]*>")

FORBIDDEN_TRANSLATIONS = {
    "Turn activity": "开启活动",
    "Checked": "已检查",
    "Not checked": "未检查",
}

REQUIRED_KEYS = [
    "Run terminal command?",
    "Connect error",
    "Model: %1$s, %2$s",
    "Showing first %1$s of %2$s.",
    "Install this skill from %1$s on %2$s?",
    "Allow the agent to access this file?",
    "Command Approval Required",
    "File Access Request",
    "You can attach up to %1$d file per message.",
    "You can attach up to %1$d files per message.",
    "%1$d background task",
    "%1$d background tasks",
    "%1$d/%2$d step · %3$d failed",
    "%1$d/%2$d steps · %3$d failed",
    "%1$d subagent running",
    "%1$d subagents running",
    "Thought (%1$d step)",
    "Thought (%1$d steps)",
    "Used %1$s and %2$d more",
    "Used %1$s, %2$s, and %3$d more",
    "Computer is offline.",
    "Remote Control is disabled by your organization administrator.",
]


def load_no_dups(text: str):
    dups = []

    def hook(pairs):
        obj = {}
        for k, v in pairs:
            if k in obj:
                dups.append(k)
            obj[k] = v
        return obj

    data = json.loads(text, object_pairs_hook=hook)
    return data, dups


def fmt_set(s: str):
    out = []
    auto = 1
    for m in FMT_PAT.finditer(s):
        idx = m.group(1)
        kind = m.group(0)[-1]
        if idx:
            out.append((idx, kind))
        else:
            out.append((f"auto{auto}", kind))
            auto += 1
    return sorted(out)


def main() -> int:
    if not DICT_PATH.exists():
        print(f"ERROR: missing {DICT_PATH}", file=sys.stderr)
        return 1
    raw = DICT_PATH.read_text(encoding="utf-8")
    data, dups = load_no_dups(raw)
    errors = []

    if not isinstance(data, dict):
        errors.append("dict.json root must be a JSON object")
    if dups:
        errors.append(f"Duplicate keys found: {dups}")

    for k, v in data.items():
        if not isinstance(k, str) or not isinstance(v, str):
            errors.append(f"Non-string entry: {k!r} -> {v!r}")
            continue
        if not k.strip():
            errors.append("Empty key found")
        if not v.strip():
            errors.append(f"Empty translation for key: {k!r}")
        if k != k.strip():
            errors.append(f"Leading/trailing whitespace in key: {k!r}")
        if k == v:
            errors.append(f"Identity translation (en==zh): {k!r}")
        # Check newline parity
        if k.count("\n") != v.count("\n"):
            errors.append(f"Newline count mismatch: {k!r} -> {v!r}")
        # Check placeholder parity for non-ICU printf templates
        if "plural" not in k:
            kf = fmt_set(k)
            vf = fmt_set(v)
            if kf != vf:
                errors.append(f"Placeholder mismatch: {k!r} ({kf}) vs {v!r} ({vf})")
        # Check ICU named variables parity (ignoring plural/one/other keywords)
        if "plural" in k:
            for var in re.findall(r"\{([a-zA-Z_][a-zA-Z0-9_]*)\}", k):
                if var not in ("plural", "count", "total") and f"{{{var}}}" not in v:
                    errors.append(f"Missing ICU var {{{var}}} in: {k!r} -> {v!r}")
        # Check HTML tag parity
        kt = sorted(m.group(1).lower() for m in HTML_TAG_PAT.finditer(k))
        vt = sorted(m.group(1).lower() for m in HTML_TAG_PAT.finditer(v))
        if kt != vt:
            errors.append(f"HTML tag mismatch: {k!r} ({kt}) vs {v!r} ({vt})")

    for k, bad_v in FORBIDDEN_TRANSLATIONS.items():
        if data.get(k) == bad_v:
            errors.append(f"Forbidden mistranslation still present: {k!r} -> {bad_v!r}")

    for rk in REQUIRED_KEYS:
        if rk not in data:
            errors.append(f"Missing required v0.2.0 key: {rk!r}")

    if errors:
        print(f"DICT VALIDATION FAILED ({len(errors)} errors):", file=sys.stderr)
        for e in errors[:50]:
            print(f"  - {e}", file=sys.stderr)
        return 1

    plural_keys = sum(1 for k in data if "plural" in k and "{" in k)
    fmt_keys = sum(1 for k in data if "plural" not in k and FMT_PAT.search(k))
    print(f"DICT VALIDATION OK: total={len(data)} exact={len(data)-plural_keys-fmt_keys} templates={fmt_keys} icu_plurals={plural_keys}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
