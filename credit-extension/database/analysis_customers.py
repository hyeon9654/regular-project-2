"""'나의 금융 분석' 확인용 시험 고객을 격리 DB(여신 15432, 은행 15433)에만 만드는 도구.

위험 점수는 만들지 않는다. 과거 날짜의 신청·승인·인출·상환·이자·청구 이력만 만들고, 점수는 실제 분석이 계산한다.
이력은 기존 DB 함수를 그대로 불러 만든다. 과거 날짜가 필요하므로 거래 하나 안에서만 clock_timestamp() 를
과거로 옮기고, 커밋 전에 함수와 기본값을 원래대로 되돌린 뒤 처음과 똑같은지 대조한다(다르면 전부 취소).

    python analysis_customers.py create     고객 A(안정)·B(불안정)·C(기간 부족) 새로 만들기 (다시 실행하면 새 고객)
    python analysis_customers.py flow       기능 확인용 고객 D(자동 납부)·E(잔액 부족)·F(종료)·N(계약 없음) 만들기
    python analysis_customers.py copies     서버1의 실제 조회 경로로 DB1 원장 사본 채우기, 두 번 불러 중복 확인
    python analysis_customers.py check      DB1·DB2·여신 원장이 서로 맞는지 대조

먼저 local_bank.py(은행)와 pg_runtime.py(여신)로 두 DB를 준비한다. copies 는 서버1·서버2가 켜져 있어야 한다.
create 와 flow 는 여신 API(18080)를 끄고 실행한다. 켜져 있으면 자동 처리기가 과거 날짜의 거래를 '기한이 지난 거래'로 보고 가져간다.
로그인에 쓸 시험용 기기 번호와 비밀번호는 .local 폴더의 *-customers.json 에만 남긴다.
"""
from __future__ import annotations

import base64
import hashlib
import hmac
import http.client
import json
import secrets
import socket
import ssl
import sys
from contextlib import contextmanager
from datetime import date, datetime, time, timedelta, timezone
from uuid import uuid4

import psycopg

import local_bank as bank
import pg_runtime as credit

KST = timezone(timedelta(hours=9))
SAVED = {"create": credit.LOCAL / "analysis-customers.json", "flow": credit.LOCAL / "flow-customers.json"}
LIMIT, RATE, OBSERVED = 3_000_000, "0.06", 95
TERMS = "FINK-EDU-CREDIT-2026-01"

# (며칠 전, 종류, 금액). IN 입금, OUT 남길 잔액만 두고 출금, DRAW 인출, REPAY 상환(이자 먼저, 나머지는 원금)
STABLE = [(94, "IN", 2_600_000), (92, "OUT", 1_900_000), (88, "DRAW", 500_000), (86, "OUT", 1_500_000),
          (63, "IN", 2_600_000), (60, "REPAY", 200_000), (52, "OUT", 1_800_000), (45, "DRAW", 200_000),
          (33, "IN", 2_600_000), (30, "REPAY", 200_000), (20, "OUT", 1_700_000), (12, "REPAY", 150_000),
          (3, "IN", 2_600_000), (2, "OUT", 3_100_000)]
UNSTABLE = [(94, "IN", 420_000), (91, "OUT", 30_000), (88, "DRAW", 1_500_000), (87, "OUT", 40_000), (80, "DRAW", 500_000),
            (78, "OUT", 260_000), (72, "REPAY", 200_000), (68, "DRAW", 400_000), (67, "OUT", 35_000), (57, "IN", 380_000),
            (54, "DRAW", 300_000), (53, "OUT", 210_000), (48, "REPAY", 150_000), (44, "DRAW", 300_000), (43, "OUT", 20_000),
            (33, "DRAW", 100_000), (32, "OUT", 15_000), (26, "IN", 240_000), (21, "DRAW", 150_000), (19, "OUT", 25_000),
            (9, "DRAW", 50_000), (8, "OUT", 6_000)]
AUTO = [(39, "IN", 2_000_000), (35, "DRAW", 1_000_000), (34, "OUT", 600_000)]
POOR = [(39, "IN", 500_000), (35, "DRAW", 1_500_000), (3, "OUT", 3_000)]
CLOSING = [(39, "IN", 900_000), (35, "DRAW", 300_000), (32, "REPAY", 300_000)]
SHORT = [(12, "IN", 1_800_000), (10, "DRAW", 300_000), (7, "OUT", 900_000), (4, "REPAY", 100_000)]


def require_within_limit(events: list) -> None:
    """DB에 쓰기 전에 계획한 원금이 0원과 한도 사이인지 본다."""
    principal = 0
    for ago, kind, amount in sorted(events, key=lambda event: -event[0]):
        principal += {"DRAW": amount, "REPAY": -amount}.get(kind, 0)
        if not 0 <= principal <= LIMIT:
            raise RuntimeError(f"Planned principal {principal:,} is outside the limit ({ago} days ago)")


def moment(day: date, hour: int, minute: int = 0) -> datetime:
    return datetime.combine(day, time(hour, minute), KST)


class Clock:
    """한 DB에서 거래 하나 동안만 clock_timestamp() 를 과거 시각으로 바꾼다."""

    def __init__(self, conn, schemas: list[str], home: str):
        self.conn, self.schemas, self.name = conn, schemas, home + ".fixture_clock"
        functions = conn.execute(
            """SELECT pg_get_functiondef(p.oid) FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
               WHERE n.nspname=ANY(%s) AND p.prokind='f' AND p.prosrc LIKE '%%clock_timestamp()%%'""", (schemas,)).fetchall()
        defaults = conn.execute(
            """SELECT a.attrelid::regclass::text, quote_ident(a.attname), pg_get_expr(d.adbin,d.adrelid)
               FROM pg_attrdef d JOIN pg_attribute a ON a.attrelid=d.adrelid AND a.attnum=d.adnum
               JOIN pg_class c ON c.oid=a.attrelid JOIN pg_namespace n ON n.oid=c.relnamespace
               WHERE n.nspname=ANY(%s) AND pg_get_expr(d.adbin,d.adrelid) LIKE '%%clock_timestamp()%%'""", (schemas,)).fetchall()
        original = [f[0] for f in functions] + [f"ALTER TABLE {t} ALTER COLUMN {c} SET DEFAULT {e}" for t, c, e in defaults]
        self.restore_sql = ";\n".join(original)
        self.shift_sql = self.restore_sql.replace("pg_catalog.clock_timestamp()", "clock_timestamp()").replace(
            "clock_timestamp()", self.name + "()")
        self.expected = self.fingerprint()
        conn.rollback()

    def fingerprint(self) -> str:
        return self.conn.execute(
            """SELECT md5(coalesce((SELECT string_agg(pg_get_functiondef(p.oid)||p.proowner||coalesce(p.proacl::text,''),'' ORDER BY p.oid)
                 FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname=ANY(%s) AND p.prokind='f'),'')
               ||coalesce((SELECT string_agg(d.adrelid||':'||d.adnum||pg_get_expr(d.adbin,d.adrelid),'' ORDER BY d.adrelid,d.adnum)
                 FROM pg_attrdef d JOIN pg_class c ON c.oid=d.adrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                 WHERE n.nspname=ANY(%s)),''))""", (self.schemas, self.schemas)).fetchone()[0]

    def set(self, at: datetime) -> None:
        back = (datetime.now(timezone.utc) - at).total_seconds()
        self.conn.execute("SELECT set_config('fixture.back',%s,true)", (f"{back:.6f} seconds",))

    @contextmanager
    def at(self, when: datetime):
        with self.conn.transaction():
            self.conn.execute("SELECT pg_advisory_xact_lock(hashtextextended('analysis-customers',0))")
            self.conn.execute(f"CREATE FUNCTION {self.name}() RETURNS timestamptz LANGUAGE sql VOLATILE AS "
                              "'SELECT pg_catalog.clock_timestamp()-pg_catalog.current_setting(''fixture.back'')::interval'")
            self.conn.execute(self.shift_sql)
            self.set(when)
            yield self.conn
            self.conn.execute("SET CONSTRAINTS ALL IMMEDIATE")
            self.conn.execute(self.restore_sql)
            self.conn.execute(f"DROP FUNCTION {self.name}()")
            if self.fingerprint() != self.expected:
                raise RuntimeError("Database functions were not restored; everything rolled back")


class Customer:
    def __init__(self, credit_clock: Clock, bank_clock: Clock, bank1, staff: int, key: str, name: str, start: date, payment_day: int):
        self.credit, self.bank, self.bank1 = credit_clock, bank_clock, bank1
        self.staff, self.key, self.name, self.start, self.payment_day = staff, key, name, start, payment_day
        self.balance, self.operations, self.closed_until, self.contract = 0, [], start, None
        self.pin, self.account_pin = f"{secrets.randbelow(900000) + 100000}", f"{secrets.randbelow(9000) + 1000}"
        self.device = str(uuid4())

    # ---- 은행 회원과 계좌 ----
    def open_account(self) -> None:
        opened = moment(self.start - timedelta(days=1), 10)
        local = opened.replace(tzinfo=None)
        with self.bank.at(opened) as db:
            number = f"M-{opened:%Y%m%d}-{secrets.randbelow(10000):04d}"
            self.member = db.execute("INSERT INTO public.member(member_no,name,birth_date,created_at) VALUES(%s,%s,'1995-05-05',%s) RETURNING member_id",
                                     (number, self.name, local)).fetchone()[0]
            # 010-0000 으로 시작하는 번호는 실제로 쓰이지 않는다.
            db.execute("INSERT INTO public.profile(member_id,version,phone,email,address,withdrawn,created_at) VALUES(%s,1,%s,NULL,'시험용 주소',false,%s)",
                       (self.member, f"0100000{self.member % 10000:04d}", local))
            self.account_no = f"110-{secrets.randbelow(1000):03d}-{secrets.randbelow(1000000):06d}"
            self.account, self.opened = db.execute(
                """INSERT INTO public.account(account_no,member_id,password_hash,request_id,created_at)
                   VALUES(%s,%s,public.crypt(%s,public.gen_salt('bf',10)),%s,%s) RETURNING account_id,created_at""",
                (self.account_no, self.member, self.account_pin, str(uuid4()), local)).fetchone()
            self.credential = db.execute("SELECT credential_version FROM public.credit_account_lifecycle WHERE account_id=%s AND state='ACTIVE'",
                                         (self.account,)).fetchone()[0]
            pin_hash = db.execute("SELECT public.crypt(%s,public.gen_salt('bf',10))", (self.pin,)).fetchone()[0]
        with self.bank1.transaction():
            self.bank1.execute("INSERT INTO credential(member_id,pin_hash,failed_count) VALUES(%s,%s,0)", (self.member, pin_hash))
            self.bank1.execute("INSERT INTO device(member_id,device_uuid,created_at) VALUES(%s,%s,%s)", (self.member, self.device, local))
            self.bank1.execute("INSERT INTO account(account_id,account_no,member_id,created_at) VALUES(%s,%s,%s,%s)",
                               (self.account, self.account_no, self.member, self.opened))

    def post(self, db, deposit: bool, amount: int, at: datetime, memo: str | None):
        """은행 원장 한 줄. 잔액은 바로 앞 줄에서 이어진다."""
        after = self.balance + amount if deposit else self.balance - amount
        if after < 0:
            raise RuntimeError(f"{self.key}: bank balance would become negative")
        row = db.execute("""INSERT INTO public.ledger(tx_no,account_id,entry_type,amount,balance_after,memo,created_at)
                            VALUES(%s,%s,%s,%s,%s,%s,%s) RETURNING entry_id,tx_no,entry_type,amount,balance_after,memo,created_at""",
                         ("TX-" + uuid4().hex[:27], self.account, "입금" if deposit else "출금", amount, after, memo,
                          at.astimezone(KST).replace(tzinfo=None))).fetchone()
        self.balance = after
        return row

    def ordinary(self, at: datetime, deposit: bool, amount: int) -> None:
        with self.bank.at(at) as db:
            row = self.post(db, deposit, amount, at, "급여" if deposit else "생활비")
        with self.bank1.transaction():
            self.bank1.execute("""INSERT INTO ledger(entry_id,tx_no,account_id,entry_type,amount,balance_after,memo,occurred_at)
                                  VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""", (row[0], row[1], self.account, *row[2:]))

    # ---- 여신 신청부터 약정까지 ----
    def snapshot(self, at: datetime) -> str:
        return json.dumps({"source": "FINK_LIVE", "memberSubject": self.member, "memberVerified": True, "contactVersion": self.contact,
                           "observedAt": (at - timedelta(seconds=1)).isoformat(), "fds": "CLEAR", "explanation": "CLEAR",
                           "accounts": [{"accountId": self.account, "accountState": "ACTIVE", "frozen": "CLEAR",
                                         "credentialVersion": str(self.credential), "stateVersion": 1}]})

    def activate(self) -> None:
        at = moment(self.start, 11)
        until = at + timedelta(seconds=25)
        self.contact = hashlib.sha256(f"fixture-contact:{self.member}".encode()).hexdigest()
        proof = self.snapshot(at)
        with self.credit.at(at) as db:
            one = lambda text, args: db.execute(text, args).fetchone()[0]
            self.actor = one("SELECT credit.resolve_fink_identity('CUSTOMER',%s)", (self.member,))
            staff = one("SELECT credit.resolve_fink_identity('STAFF',%s)", (self.staff,))
            application = one("SELECT application_id FROM credit.submit_fink_application(%s,%s,%s,%s,%s,%s,%s::jsonb,%s)",
                              (self.actor, self.account, LIMIT, self.payment_day, LIMIT, RATE, proof, until))
            db.execute("SELECT application_id FROM credit.review_fink_application(%s,%s,true,%s,%s,'분석 확인용 시험 고객',true,%s,%s::jsonb)",
                       (staff, application, LIMIT, RATE, until, proof))
            version, self.contract = db.execute(
                "SELECT conditions_version,pending_contract_id FROM credit.fink_application_overview WHERE application_id=%s", (application,)).fetchone()
            db.execute("SELECT credit.fink_accept_consent(%s,%s,%s,%s,%s)", (self.actor, application, version, TERMS, until))
            challenge, code = uuid4(), secrets.token_hex(32)  # 문자는 보내지 않는다. 확인값만 DB 함수로 확인한다.
            db.execute("SELECT challenge_id FROM credit.fink_issue_otp(%s,%s,%s,%s,%s)", (self.actor, application, challenge, code, until))
            db.execute("SELECT credit.fink_bind_otp_contact(%s,%s,%s,%s)", (self.actor, challenge, self.contact, until))
            db.execute("SELECT credit.fink_otp_delivery(%s,'SENT')", (challenge,))
            if one("SELECT credit.fink_verify_otp(%s,%s,%s,%s,%s,false)", (self.actor, application, challenge, code, until)) != "VERIFIED":
                raise RuntimeError("Fixture agreement was not verified")
            db.execute("SELECT contract_id FROM credit.activate_live_contract(%s,%s,%s,%s,%s::jsonb,%s)",
                       (self.actor, self.contract, challenge, version, proof, until))

    # ---- 매일 이자와 월 청구 ----
    def close_days(self, until: date) -> None:
        """until 전날까지 하루씩 이자를 확정하고, 납부일이 되면 청구서를 만든다."""
        if self.closed_until >= until:
            return
        with self.credit.at(moment(self.closed_until + timedelta(days=1), 0, 6)) as db:
            while self.closed_until < until:
                day, following = self.closed_until, self.closed_until + timedelta(days=1)
                self.credit.set(moment(following, 0, 6))
                db.execute("""SELECT credit.record_daily_interest(contract_id,%s::date,credit.interest_half_even(used_principal,annual_rate,
                                extract(doy FROM make_date(extract(year FROM %s::date)::int,12,31))::int))
                              FROM credit.loan_contract WHERE contract_id=%s""", (day, day, self.contract))
                if following.day == self.payment_day and following > self.start:
                    self.credit.set(moment(following, 0, 11))
                    db.execute("SELECT credit.finalize_interest_invoice(%s,%s::date)", (self.contract, following))
                self.closed_until = following

    def unpaid(self) -> tuple[int, date | None]:
        row = self.credit.conn.execute("""SELECT coalesce(sum(normal_unpaid+overdue_unpaid),0),min(effective_due) FROM credit.invoice_balance
                                          WHERE contract_id=%s AND normal_unpaid+overdue_unpaid>0""", (self.contract,)).fetchone()
        self.credit.conn.rollback()
        return int(row[0]), row[1]

    # ---- 인출·상환: 여신 승인 → 은행 원장 → 여신 원장 (실제 순서와 같다) ----
    def fund(self, at: datetime, kind: str, amount: int) -> None:
        token = uuid4()
        with self.credit.at(at) as db:
            operation = db.execute("SELECT intent_id FROM credit.prepare_live_funding(%s,%s,%s,%s,%s,%s::jsonb,%s)",
                                   (self.actor, self.contract, kind, amount, f"fixture:{at:%Y%m%d%H%M}:{kind}", self.snapshot(at),
                                    at + timedelta(seconds=25))).fetchone()[0]
            db.execute("SELECT credit.live_funding_authorized(%s,%s)", (self.actor, operation))
            self.claim(db, token, operation)
            db.execute("SELECT credit.record_fink_funding(%s,%s,'REMOTE_UNKNOWN',NULL,NULL,NULL)", (token, operation))
            payload, signature, key_id = db.execute("SELECT payload,signature,key_id FROM credit.fink_funding_command WHERE intent_id=%s", (operation,)).fetchone()
        at += timedelta(seconds=5)
        with self.bank.at(at) as db:
            db.execute("SELECT public.credit_import_authorization(%s::jsonb,%s,%s)", (json.dumps(payload), signature, key_id))
            expires = int(at.timestamp()) + 60
            text = f"FINK-AUTH-V1|{operation}|{self.credential}|{expires}"
            proof = hmac.digest(base64.b64decode(bank.auth()["bank_auth_key_base64"]), text.encode(), "sha256")
            db.execute("SELECT public.credit_register_delegation(%s,%s,%s,%s,%s)", (operation, self.credential, expires, proof, bank.KEYS["BANK_AUTH"]))
            row = self.post(db, kind == "DRAW", amount, at, None)
            child = ("CI" if kind == "DRAW" else "CD") + hashlib.sha256(str(operation).encode()).hexdigest()[:28]
            db.execute("INSERT INTO public.ledger_request_link(request_no,member_id,account_id,tx_no) VALUES(%s,%s,%s,%s)",
                       (child, self.member, self.account, row[1]))
            db.execute("SELECT public.credit_finish_funding(%s,%s::varchar)", (operation, row[1]))
        # 은행이 이미 커밋한 결과에만 서명해 준다.
        receipt = self.bank.conn.execute("SELECT public.credit_result_proof(%s)", (operation,)).fetchone()[0]
        self.bank.conn.rollback()
        arguments = (operation, receipt["payload"], base64.b64decode(receipt["signatureBase64"]), receipt["keyId"])
        at += timedelta(seconds=5)
        with self.credit.at(at) as db:
            db.execute("SELECT credit.commit_live_funding(%s,%s,%s,%s,%s)", (token, *arguments))
            again = uuid4()
            self.claim(db, again, operation)
            db.execute("SELECT credit.reconcile_live_funding(%s,%s,%s,%s,%s)", (again, *arguments))
        self.operations.append(str(operation))

    @staticmethod
    def claim(db, token, operation) -> None:
        if db.execute("SELECT intent_id FROM credit.claim_live_funding(%s,1)", (token,)).fetchall() != [(operation,)]:
            raise RuntimeError("Another funding request is waiting; let the worker finish first")

    # ---- 하루씩 진행 ----
    def live(self, today: date, events: list, late_days: int | None) -> None:
        """late_days: 청구일로부터 며칠 뒤에 이자를 내는가 (0이면 납부일 당일). None이면 여신 계약 없이 은행 계좌만 만든다."""
        self.open_account()
        plan = {}
        for ago, kind, amount in events:
            plan.setdefault(today - timedelta(days=ago), []).append((kind, amount))
        day, waiting = self.start - timedelta(days=1), []
        while day <= today:
            if late_days is not None and day == self.start:
                self.activate()
            if self.contract and day >= self.start:
                self.close_days(day)
                due, since = self.unpaid()
                if due and since + timedelta(days=late_days) <= day and day < today:
                    self.fund(moment(day, 10), "GENERAL_REPAY", due)
                    due = 0
                overdue = bool(due and since < day)
            else:
                overdue = False
            todo, waiting = waiting + plan.get(day, []), []
            for order, (kind, amount) in enumerate(todo):
                at = moment(day, 12 + order)
                if kind == "IN":
                    self.ordinary(at, True, amount)
                elif kind == "OUT":
                    if self.balance > amount:
                        self.ordinary(at, False, self.balance - amount)
                elif kind == "DRAW" and overdue:
                    waiting.append((kind, amount))  # 연체 중에는 서비스가 인출을 막는다. 갚은 뒤로 미룬다.
                else:
                    self.fund(at, "DRAW" if kind == "DRAW" else "GENERAL_REPAY", amount)
            day += timedelta(days=1)

    def saved(self) -> dict:
        return {"key": self.key, "name": self.name, "memberId": self.member, "device": self.device, "pin": self.pin,
                "accountPin": self.account_pin, "accountId": self.account, "accountNo": self.account_no,
                "contractId": self.contract and str(self.contract), "operations": self.operations}


def create(command: str = "create") -> None:
    with socket.socket() as probe:
        if probe.connect_ex(("127.0.0.1", 18080)) == 0:
            raise RuntimeError("Stop the credit API (18080) first; its worker would claim backdated requests")
    for events in (STABLE, UNSTABLE, SHORT, AUTO, POOR, CLOSING):
        require_within_limit(events)
    now = datetime.now(KST)
    today = now.date()
    if now.time() < time(0, 15):
        raise RuntimeError("Run after 00:15 so that today's invoice can be finalized")
    if today.day > 28:
        print("오늘은 29일 이후라 '오늘이 납부일'인 고객을 만들 수 없다. 고객 B·D·E는 미납이 없는 상태로 만들어진다.")
    payday = min(today.day, 28)
    # (구분, 이름, 며칠 전 계약, 납부일, 이력, 이자를 며칠 늦게 내는가)
    plans = {"create": [("A", "분석안정", OBSERVED - 1, 20, STABLE, 0), ("B", "분석불안정", OBSERVED - 1, payday, UNSTABLE, 6),
                        ("C", "분석신규", 12, 15, SHORT, 0)],
             "flow": [("D", "자동납부", 38, payday, AUTO, 0), ("E", "잔액부족", 38, payday, POOR, 0), ("F", "종료확인", 38, payday, CLOSING, 0),
                      ("N", "신규신청", 5, payday, [(5, "IN", 1_000_000)], None)]}[command]
    with credit.connection("fink_credit_migrator") as c, bank.connect(bank.state()["db2"]) as b2, bank.connect(bank.DB1) as b1:
        b2.isolation_level = psycopg.IsolationLevel.SERIALIZABLE
        staff = b1.execute("SELECT employee_id FROM employee WHERE employee_no='TEST-011'").fetchone()[0]
        b1.rollback()
        clocks = Clock(c, ["credit", "credit_funding_guard"], "credit_funding_guard"), Clock(b2, ["public", "credit_bank_guard"], "credit_bank_guard")
        customers = []
        for key, name, observed, payment_day, events, late in plans:
            events = [(min(ago, observed + 1), kind, amount) for ago, kind, amount in events]
            customer = Customer(*clocks, b1, staff, key, name, today - timedelta(days=observed), payment_day)
            customer.live(today, events, late)
            customers.append(customer.saved())
            print(f"{key} {name}: member {customer.member}, contract {customer.contract}, funding {len(customer.operations)}건", flush=True)
    SAVED[command].write_text(json.dumps({"createdOn": today.isoformat(), "customers": customers}, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"로그인 정보는 .local/{SAVED[command].name} 에만 저장했다.")


def load() -> list[dict]:
    found = [customer for path in SAVED.values() if path.exists() for customer in json.loads(path.read_text(encoding="utf-8"))["customers"]]
    if not found:
        raise RuntimeError("Run create first")
    return [customer for customer in found if customer["contractId"]]


def copied(b1, operations_tx: list[str]) -> list[tuple]:
    rows = b1.execute("""SELECT entry_id,tx_no,account_id,entry_type,amount,balance_after,memo,occurred_at FROM ledger
                         WHERE tx_no=ANY(%s) ORDER BY entry_id""", (operations_tx,)).fetchall()
    b1.rollback()
    return rows


def copies() -> None:
    """과거 여신 거래는 DB2에만 있고 DB1 사본은 없다. 거래를 다시 실행하지 않고 조회만으로 채워지는지 본다."""
    tls = bank.TLS
    context = ssl.create_default_context(cafile=str(tls / "ca.crt"))
    context.load_cert_chain(str(tls / "credit-client.crt"), str(tls / "credit-client.key"))
    operations = [op for customer in load() for op in customer["operations"]]
    with credit.connection("fink_credit_migrator") as c, bank.connect(bank.state()["db2"]) as b2, bank.connect(bank.DB1) as b1:
        commands = c.execute("SELECT payload,encode(signature,'base64'),key_id FROM credit.fink_funding_command WHERE intent_id=ANY(%s::uuid[])", (operations,)).fetchall()
        source = b2.execute("""SELECT l.entry_id,l.tx_no,l.account_id,l.entry_type,l.amount,l.balance_after,l.memo,l.created_at
                               FROM credit_funding_leg f JOIN ledger l USING(tx_no) WHERE f.operation_id=ANY(%s::uuid[]) ORDER BY l.entry_id""", (operations,)).fetchall()
        size = lambda: (b2.execute("SELECT count(*) FROM ledger").fetchone()[0], b2.rollback())[0]
        numbers, before_bank = [row[1] for row in source], size()
        print(f"조회 전: DB2 확정 거래 {len(source)}줄, DB1 사본 {len(copied(b1, numbers))}줄")
        for attempt in (1, 2):
            for payload, signature, key_id in commands:
                connection = http.client.HTTPSConnection("127.0.0.1", 18443, context=context, timeout=20)
                connection.request("POST", "/internal/credit-platform/funding/lookup", headers={"Content-Type": "application/json"},
                                   body=json.dumps({"payload": payload, "signatureBase64": signature.replace("\n", ""), "keyId": key_id}))
                response = connection.getresponse()
                body = json.loads(response.read())
                connection.close()
                if response.status != 200 or body.get("state") != "SUCCEEDED":
                    raise RuntimeError(f"Lookup failed: HTTP {response.status}")
            rows = copied(b1, numbers)
            print(f"조회 {attempt}번째: DB1 사본 {len(rows)}줄, DB2와 {'모든 값이 같음' if rows == source else '다름'}")
            if rows != source:
                raise RuntimeError("DB1 copies differ from DB2")
        if size() != before_bank:
            raise RuntimeError("Lookup changed the bank ledger")
        print("조회로 DB2 원장은 늘지 않음")


def check() -> None:
    with credit.connection("fink_credit_migrator") as c, bank.connect(bank.state()["db2"]) as b2, bank.connect(bank.DB1) as b1:
        for customer in load():
            contract, account = customer["contractId"], customer["accountId"]
            used, limit, status = c.execute("SELECT used_principal,agreed_limit,status FROM credit.loan_contract WHERE contract_id=%s", (contract,)).fetchone()
            journal = c.execute("""SELECT coalesce(sum(l.debit-l.credit),0) FROM credit.loan_contract k JOIN credit.journal_line l ON l.ledger_account_id=k.principal_ledger_account_id
                                   JOIN credit.journal j USING(journal_id) WHERE k.contract_id=%s AND j.status='POSTED'""", (contract,)).fetchone()[0]
            booked = c.execute("SELECT coalesce(sum(borrowed),0),coalesce(sum(principal_paid),0),coalesce(sum(normal_paid+overdue_paid),0) FROM credit.fink_booking WHERE contract_id=%s AND state='SUCCEEDED'", (contract,)).fetchone()
            legs = b2.execute("""SELECT coalesce(sum(f.amount) FILTER(WHERE f.kind='CREDIT'),0),coalesce(sum(f.amount) FILTER(WHERE f.kind='DEBIT'),0)
                                 FROM credit_funding_leg f JOIN credit_funding_authorization a USING(operation_id) WHERE a.contract_id=%s""", (contract,)).fetchone()
            query = "SELECT entry_id,tx_no,entry_type,amount,balance_after,counterparty_account_no,memo,{} FROM ledger WHERE account_id=%s ORDER BY entry_id"
            bank2, bank1 = b2.execute(query.format("created_at"), (account,)).fetchall(), b1.execute(query.format("occurred_at"), (account,)).fetchall()
            balance, chain = 0, True
            for row in bank2:
                balance += row[3] if row[2] in ("입금", "이체입금") else -row[3]
                chain &= balance == row[4]
            results = {"여신 원금 = 분개 합계": used == journal, "인출-상환 원금 = 원금": booked[0] - booked[1] == used,
                       "은행 입금 = 여신 인출": legs[0] == booked[0], "은행 출금 = 여신 상환": legs[1] == booked[1] + booked[2],
                       "은행 잔액 이어짐": chain, "DB1 사본 = DB2 원장": bank1 == bank2}
            print(f"{customer['key']} {status} 한도 {limit:,} 원금 {used:,} 은행 잔액 {balance:,} 원장 {len(bank2)}줄 ->",
                  "모두 일치" if all(results.values()) else [name for name, ok in results.items() if not ok])


if __name__ == "__main__":
    commands = {"create": create, "flow": lambda: create("flow"), "copies": copies, "check": check}
    if len(sys.argv) != 2 or sys.argv[1] not in commands:
        raise SystemExit(__doc__)
    try:
        commands[sys.argv[1]]()
    except psycopg.Error as error:
        raise SystemExit("ANALYSIS_CUSTOMERS_FAILED " + (error.diag.message_primary or type(error).__name__)) from None
    except RuntimeError as error:
        raise SystemExit("ANALYSIS_CUSTOMERS_FAILED " + str(error)) from None
