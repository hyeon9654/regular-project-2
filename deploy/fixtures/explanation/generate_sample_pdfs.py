"""샘플 소명에 붙일 테스트용 PDF 만들기 ( 윈도우 PC 에서 실행 , 추가 설치 없음 )

넣는 것 : targets.csv ( export_targets.sql ) , names.csv ( export_names.sql )
나오는 것 : <out>/files/<UUID> ( 저장소 규칙 그대로 확장자 없음 ) , <out>/mapping.csv , <out>/SHA256SUMS
다시 돌려도 mapping.csv 에 이미 있는 UUID 를 그대로 쓰고 , 이미 만든 PDF 는 건너뛴다.
"""
import argparse, csv, hashlib, html, pathlib, shutil, subprocess, tempfile, uuid
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta

# 열 건마다 정상 6 · 금액 불일치 1 · 계좌 불일치 1 · 증빙 불충분 2 가 되게 섞는다
PATTERN = ["정상", "금액불일치", "정상", "증빙불충분", "정상", "계좌불일치", "정상", "증빙불충분", "정상", "정상"]
EXPECTED = {
    "정상": "금액 · 일시 · 수취 계좌 · 목적 일치",
    "금액불일치": "계약서 금액이 이체 금액과 달라 불일치",
    "계좌불일치": "계약서 대금 계좌가 실제 수취 계좌와 달라 불일치",
    "증빙불충분": "계약서에 금액 · 계좌 · 서명이 없어 확인불가",
}
ITEMS = ["사무용 의자", "포장 상자", "LED 조명", "진열 선반", "작업용 장갑", "복사 용지", "스테인리스 용기", "면 원단"]
COLUMNS = ["file_id", "explanation_id", "explanation_no", "case_no", "employee_no", "file_name",
           "scenario", "expected", "old_storage_key", "new_storage_key", "size", "sha256"]
CSS = """<meta charset="utf-8"><style>@page{size:A4;margin:20mm}
body{font-family:"Malgun Gothic";font-size:12pt;line-height:1.65;color:#111}
h1{text-align:center;font-size:22pt;letter-spacing:4px;margin:14px 0 22px}
.t{border:1px solid #888;padding:5px 10px;font-size:9.5pt;color:#444;text-align:center}
table{width:100%;border-collapse:collapse;margin:12px 0}
td,th{border:1px solid #444;padding:8px 11px;text-align:left}th{background:#f1f1f1;width:30%}
.r{text-align:right;margin-top:26px}ol{padding-left:22px}</style>"""
NOTICE = '<p class="t">테스트용 샘플 문서 - 가상 인물 · 가상 거래이며 실제 기관이 발급한 서류가 아닙니다</p>'


def table(rows):
    return "<table>" + "".join(f"<tr><th>{a}</th><td>{html.escape(str(b))}</td></tr>" for a, b in rows) + "</table>"


def won(amount):
    return f"{amount:,}원"


def korean_day(day):
    return f"{day.year}년 {day.month}월 {day.day}일"


# 1. 거래요청확인서 : 고객이 어떤 이체를 요청했는지
def request_page(row, names, scenario):
    asked = datetime.strptime(row["requested_at"], "%Y-%m-%d %H:%M")
    sender = names[row["from_account"]]
    rows = [("거래 유형", row["request_type"]), ("요청 번호", row["request_no"]), ("요청 일시", row["requested_at"]),
            ("출금 계좌", row["from_account"]), ("예금주", sender), ("수취 계좌", row["to_account"]),
            ("수취인", names[row["to_account"]]), ("거래 금액", won(int(row["amount"]))),
            ("거래 목적", "기재 없음" if scenario == "증빙불충분" else "물품대금 지급")]
    return (f"<h1>거래요청확인서</h1>{table(rows)}<p>위와 같이 {html.escape(row['request_type'])}를 요청하였음을 확인합니다.</p>"
            f'<p class="r">{korean_day(asked)}<br>요청인 {html.escape(sender)} (서명)</p>')


# 2. 거래계약서 : 왜 그 돈을 보냈는지 ( 상황에 따라 금액 · 계좌가 다르거나 빠진다 )
def contract_page(row, names, scenario):
    asked = datetime.strptime(row["requested_at"], "%Y-%m-%d %H:%M")
    signed = asked - timedelta(days=1 + int(row["explanation_id"]) % 3)
    buyer, seller = names[row["from_account"]], names[row["to_account"]]
    amount, account = int(row["amount"]), row["to_account"]
    item = ITEMS[int(row["explanation_id"]) % len(ITEMS)]
    if scenario == "금액불일치":
        amount = max(amount * 7 // 10 // 10000 * 10000, 10000)
    if scenario == "계좌불일치":
        account = "110-000-" + account[-6:][::-1]
    if scenario == "증빙불충분":
        rows = [("매도인", seller), ("매수인", buyer), ("거래 물품", item), ("수량", "별도 협의"),
                ("계약 금액", "별도 협의"), ("대금 입금 계좌", "추후 통지")]
        terms = ["세부 조건은 양 당사자가 추후 협의하여 정한다."]
        sign = f"계약일 미기재<br>매도인 {html.escape(seller)} (서명 없음)<br>매수인 {html.escape(buyer)} (서명 없음)"
    else:
        count = next(n for n in (30, 20, 15, 12, 10, 6, 5, 4, 3, 2, 1) if amount % n == 0 and amount // n >= 1000)
        rows = [("매도인", seller), ("매수인", buyer), ("거래 물품", item), ("수량", f"{count}개"),
                ("단가", won(amount // count)), ("계약 금액", won(amount)), ("대금 입금 계좌", account),
                ("대금 지급 예정일", korean_day(asked))]
        terms = [f"매수인은 물품대금 {won(amount)}을 위 계좌로 이체한다.", "매도인은 대금 확인 후 3일 안에 물품을 인도한다."]
        sign = f"계약일 {korean_day(signed)}<br>매도인 {html.escape(seller)} (서명)<br>매수인 {html.escape(buyer)} (서명)"
    return (f"<h1>물품거래계약서</h1>{table(rows)}<ol>{''.join(f'<li>{t}</li>' for t in terms)}</ol>"
            f'<p class="r">{sign}</p>')


PAGES = {"거래요청확인서.pdf": request_page, "거래계약서.pdf": contract_page}


def browser():
    for path in (r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe",
                 r"C:\Program Files\Google\Chrome\Application\chrome.exe"):
        if pathlib.Path(path).exists():
            return path
    raise SystemExit("Edge 나 Chrome 이 있어야 합니다")


# 3. HTML 을 브라우저로 인쇄해서 PDF 한 개 만들기
def print_pdf(exe, text, target):
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as temp:
        page, made = pathlib.Path(temp, "page.html"), pathlib.Path(temp, "page.pdf")
        page.write_text(CSS + NOTICE + text, encoding="utf-8")
        subprocess.run([exe, "--headless=new", "--disable-gpu", "--no-pdf-header-footer", "--no-first-run",
                        f"--user-data-dir={temp}/profile", f"--print-to-pdf={made}", page.as_uri()],
                       check=True, timeout=90, capture_output=True)
        if not made.read_bytes().startswith(b"%PDF-"):
            raise RuntimeError("PDF 가 아닙니다")
        shutil.move(made, target)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("targets"); parser.add_argument("names"); parser.add_argument("out")
    parser.add_argument("--jobs", type=int, default=6)
    args = parser.parse_args()
    out = pathlib.Path(args.out); files = out / "files"; files.mkdir(parents=True, exist_ok=True)
    targets = list(csv.DictReader(open(args.targets, encoding="utf-8-sig")))
    names = {r["account_no"]: r["name"] for r in csv.DictReader(open(args.names, encoding="utf-8-sig"))}
    mapping = out / "mapping.csv"
    old = {r["file_id"]: r for r in csv.DictReader(open(mapping, encoding="utf-8"))} if mapping.exists() else {}

    # 4. 계정마다 최신 소명부터 순서대로 상황을 정한다 ( 이미 정한 것은 그대로 )
    order, scenarios = {}, {}
    for row in targets:
        key = row["explanation_id"]
        if key not in scenarios:
            rank = order.get(row["employee_no"], 0); order[row["employee_no"]] = rank + 1
            scenarios[key] = PATTERN[rank % len(PATTERN)]
    rows = []
    for row in targets:
        before = old.get(row["file_id"])
        scenario = before["scenario"] if before else scenarios[row["explanation_id"]]
        rows.append((row, {"file_id": row["file_id"], "explanation_id": row["explanation_id"],
                           "explanation_no": row["explanation_no"], "case_no": row["case_no"],
                           "employee_no": row["employee_no"], "file_name": row["file_name"],
                           "scenario": scenario, "expected": EXPECTED[scenario], "old_storage_key": row["storage_key"],
                           "new_storage_key": before["new_storage_key"] if before else f"explanation/{uuid.uuid4()}"}))

    def save():
        with open(mapping, "w", encoding="utf-8", newline="") as f:
            writer = csv.DictWriter(f, COLUMNS, lineterminator="\n"); writer.writeheader(); writer.writerows(m for _, m in rows)
    save()                                            # UUID 를 먼저 적어 두면 중간에 끊겨도 이어서 만든다

    exe = browser()

    def make(pair):
        row, info = pair
        target = files / info["new_storage_key"].removeprefix("explanation/")
        if not target.exists():
            print_pdf(exe, PAGES[row["file_name"]](row, names, info["scenario"]), target)
        data = target.read_bytes()
        info["size"], info["sha256"] = len(data), hashlib.sha256(data).hexdigest()

    with ThreadPoolExecutor(args.jobs) as pool:
        for done, _ in enumerate(pool.map(make, rows), 1):
            if done % 50 == 0:
                print(done, "/", len(rows), flush=True)
    save()
    with open(out / "SHA256SUMS", "w", encoding="utf-8", newline="\n") as f:
        f.writelines(f"{m['sha256']}  {m['new_storage_key'].removeprefix('explanation/')}\n" for _, m in rows)
    print("서류", len(rows), "개 , 합계", sum(m["size"] for _, m in rows) // 1024, "KB")


if __name__ == "__main__":
    main()
