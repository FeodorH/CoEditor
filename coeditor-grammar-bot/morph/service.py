#!/usr/bin/env python3
"""Persistent JSON-lines helper; morphology and spelling suggestions only."""
import json
import re
import sys
import pymorphy3
from spellchecker import SpellChecker

morph = pymorphy3.MorphAnalyzer()
spell = SpellChecker(language="ru")

def analyze(word):
    return [
        {"normal_form": p.normal_form, "pos": str(p.tag.POS or ""),
         "grammemes": sorted(str(x) for x in p.tag.grammemes),
         "score": float(p.score)}
        for p in morph.parse(word)
    ]

def inflect(word, grammemes):
    """Return unique adjective forms matching the requested grammemes."""
    requested = set(grammemes)
    forms = set()
    for parsed in morph.parse(word):
        if parsed.tag.POS not in ("ADJF", "ADJS"):
            continue
        form = parsed.inflect(requested)
        if form is not None:
            value = form.word
            if word.isupper():
                value = value.upper()
            elif word.istitle():
                value = value.capitalize()
            forms.add(value)
    return sorted(forms)

def spelling(word):
    # Conservative: don't touch names, abbreviations, mixed-case, short tokens.
    if not re.fullmatch(r"[а-яё]{4,}", word):
        return {"suggestion": word, "confident": False}
    if word in spell:
        return {"suggestion": word, "confident": False}
    candidates = spell.candidates(word)
    if len(candidates) != 1:
        return {"suggestion": word, "confident": False}
    candidate = next(iter(candidates))
    if not morph.parse(candidate):
        return {"suggestion": word, "confident": False}
    return {"suggestion": candidate, "confident": True}

for line in sys.stdin:
    try:
        req = json.loads(line)
        word = str(req.get("word", ""))
        if req.get("action") == "analyze":
            result = {"analyses": analyze(word)}
        elif req.get("action") == "spell":
            result = spelling(word)
        elif req.get("action") == "inflect":
            result = {"forms": inflect(word, req.get("grammemes", []))}
        else:
            result = {"error": "unknown_action"}
        print(json.dumps(result, ensure_ascii=False), flush=True)
    except Exception as exc:
        print(json.dumps({"error": str(exc)}, ensure_ascii=False), flush=True)
