"""Korean text for an existing report. Presentation only: nothing here is checked or decided."""

GROUPS = {"identity": "본인 확인", "credential": "인증수단", "session": "세션", "device": "기기",
          "network": "접속 주소", "amount": "금액", "velocity": "빈도", "clock": "시간",
          "relationship": "수취인", "flow": "자금 흐름", "account": "계좌"}
PATTERNS = {"NEW_PEER_AND_AMOUNT": "처음 보는 수취인과 금액 신호가 함께 있음",
            "NEW_PEER_AND_UNUSUAL_HOUR": "처음 보는 수취인과 평소와 다른 시간대가 함께 있음",
            "VELOCITY_AND_AMOUNT": "빈도 신호와 금액 신호가 함께 있음",
            "ACCESS_AND_PAYMENT": "인증·접속 신호와 거래 신호가 함께 있음"}
STATES = {"ESTABLISHED": "개인 기준과 비교할 이력이 충분함", "SPARSE": "이력이 부족해 개인 기준 규칙은 판정을 보류함",
          "NO_HISTORY": "관측 기간에 완료 거래가 없어 개인 기준과 비교하지 못함",
          "INCOMPLETE": "이력 일부가 빠져 개인 기준과 비교하지 못함", "NOT_AVAILABLE": "거래 이력이 제공되지 않음"}
WARNINGS = {"INCOMPLETE": "일부 로그가 빠져 있음", "UNOBSERVED_TAIL": "요청 직전 구간은 조회되지 않아 짧은 반복을 놓칠 수 있음",
            "SAME_INSTANT_EXCLUDED": "요청과 같은 시각의 로그를 제외함", "POSSIBLE_DUPLICATE": "내용이 같은 거래가 중복 기록됐을 수 있음",
            "SHORT_OBSERVATION": "관측 기간이 짧음"}
NOTE = "규칙에 맞는 근거를 정리한 결과이며 이상거래 확률이나 거래 판정이 아님. 임계값은 연구용임"


def _value(value, unit):
    if unit == "KRW":
        return f"{value:,.0f}원"
    if unit == "SHARE":
        return f"{value:.1%}"
    if unit == "SECONDS":
        return f"{value / 86400:.1f}일" if abs(value) >= 86400 else f"{value:,.0f}초"
    return f"{value:,.4g}건" if value != int(value) else f"{int(value):,}건"


def _line(result):
    text = f"[{result['rule_id']}] {result['name']}: {result['reason']}"
    e = result["evidence"]
    if e:
        side = "이상" if e["sense"] == "AT_LEAST" else "이하"
        text += f" (관측 {_value(e['observed'], e['unit'])}, 기준 {_value(e['threshold'], e['unit'])} {side}"
        text += f", 평소 {_value(e['baseline'], e['unit'])})" if e["baseline"] is not None else ")"
    return text


def explain(report):
    """Return display strings. Amounts stay inside, so treat the text like the report itself."""
    check = report["validation"]
    if check["status"] != "PASS":
        issue = check["issues"][0]
        return {"summary": f"입력 검증을 통과하지 못해 검사하지 않음 ({issue['field']}: {issue['code']})",
                "signals": [], "patterns": [], "candidates": [], "limits": [], "note": NOTE}
    signals, combined, quality = report["signals"], report["combination"], report["quality"]
    if signals:
        names = ", ".join(GROUPS[s["group"]] for s in signals)
        summary = f"서로 다른 신호 {combined['groups']}종 발견({names}). 가장 높은 수준은 {combined['highest_level']}"
    elif any(r["status"] == "ERROR" for r in report["rules"]):
        summary = "일부 규칙이 실패해 신호 유무를 판단하지 못함"
    elif report["profile"]["state"] == "ESTABLISHED":
        summary = "확인할 수 있는 규칙에서 신호 없음. 정상 거래라는 확정은 아님"
    else:
        summary = "자료가 부족해 판단하지 못함. 정상이라는 뜻이 아님"
    limits = [STATES[report["profile"]["state"]]]
    limits += list(dict.fromkeys(WARNINGS[w["code"]] for w in quality["warnings"]))
    limits.append(f"요청한 규칙 {quality['requested']}개 중 {quality['checked']}개를 판정함")
    extra = report["candidates"] or {"rules": []}
    return {"summary": summary, "signals": [_line(r) for r in report["rules"] if r["signal"]],
            "patterns": [PATTERNS[p] for p in combined["patterns"]],
            "candidates": [_line(r) for r in extra["rules"] if r["signal"]], "limits": limits, "note": NOTE}


def to_text(report):
    parts = explain(report)
    lines = [parts["summary"]]
    for title, key in (("근거", "signals"), ("함께 나타난 신호", "patterns"),
                       ("연구용 후보 규칙(판정에 미반영)", "candidates"), ("한계", "limits")):
        if parts[key]:
            lines += ["", title, *(f"- {x}" for x in parts[key])]
    return "\n".join([*lines, "", parts["note"]])
