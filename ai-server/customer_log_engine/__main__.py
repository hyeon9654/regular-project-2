"""Check one JSON input: python -m customer_log_engine input.json [--text] [--candidates]"""
import argparse
import json
from pathlib import Path
import sys

from . import RuleEngine
from .config import CANDIDATE, DEFAULT
from .explain import to_text
from .strict_json import loads
from .validators import Invalid, instant


def main(argv=None):
    parser = argparse.ArgumentParser(prog="customer_log_engine")
    parser.add_argument("input", help="입력 JSON 파일. -는 표준 입력")
    parser.add_argument("--now", help="재현용 기준 시각(ISO 8601, 시간대 필수). 생략하면 현재 시각")
    parser.add_argument("--config", default=DEFAULT, help="규칙 설정 파일")
    parser.add_argument("--candidates", nargs="?", const=CANDIDATE, help="연구용 후보 규칙도 별도로 실행")
    parser.add_argument("--text", action="store_true", help="JSON 대신 한국어 설명 출력")
    args = parser.parse_args(argv)
    try:
        now = instant(args.now, "now") if args.now else None
        raw = sys.stdin.buffer.read() if args.input == "-" else Path(args.input).read_bytes()
        payload = loads(raw.decode("utf-8-sig"))
        engine = RuleEngine(args.config, args.candidates)
    except Invalid:
        parser.error("--now 형식이 올바르지 않음")
    except (OSError, ValueError, RecursionError) as error:
        # File contents may be sensitive. Print the kind of problem only.
        parser.error(f"입력 또는 설정을 읽을 수 없음 ({type(error).__name__})")
    report = engine.inspect(payload, now=now)
    text = to_text(report) if args.text else json.dumps(report, ensure_ascii=False, indent=2, allow_nan=False)
    sys.stdout.reconfigure(encoding="utf-8")
    print(text)
    return 0 if report["validation"]["status"] == "PASS" else 2


if __name__ == "__main__":
    sys.exit(main())
