"""Only use customer-bound evidence. No token parsing, login decisions or challenge calls."""
from ..schemas import Rule
from .common import missing, outcome, unknown


def mismatches(ctx, window_s, min_count):
    gap = ctx.coverage("identity_checks", window_s)
    if gap:
        return gap
    rows = ctx.recent("identity_checks", window_s)
    if not rows:
        return unknown("NO_RECENT_CHECKS")
    if all(x.mismatch is None for x in rows):
        return unknown("NO_CONCLUSIVE_CHECKS")
    count = sum(x.mismatch is True for x in rows)
    return outcome(count >= min_count, f"최근 {window_s}초 본인 확인 불일치 {count}회", count, min_count, "COUNT")


def pin_streak(ctx, min_count):
    snapshot = ctx.data.snapshots.get("credential")
    if snapshot is None:
        return missing("NO_CREDENTIAL_SNAPSHOT")
    n = snapshot["failed_count"]
    return outcome(n >= min_count, f"조회 시점 연속 PIN 오류 {n}건. 성공 전 실패 이력은 알 수 없음",
                   n, min_count, "COUNT")


def token_age(ctx, max_age_s):
    jwt = ctx.data.snapshots.get("jwt")
    if jwt is None:
        return missing("NO_VERIFIED_CLAIMS")
    if ctx.current.at >= jwt["expires_at"]:
        return unknown("EXPIRED_CLAIMS")
    age = (ctx.current.at - jwt["issued_at"]).total_seconds()
    return outcome(age <= max_age_s, f"발급 후 {max_age_s}초 이내 여부. 실제 로그인 시각은 별도 확인 필요",
                   age, max_age_s, "SECONDS", sense="AT_MOST")


def expiry(ctx):
    jwt = ctx.data.snapshots.get("jwt")
    if jwt is None:
        return missing("NO_VERIFIED_CLAIMS")
    return outcome(jwt["expires_at"] <= ctx.current.at, "요청 시각과 검증된 토큰 만료 시각 비교",
                   (jwt["expires_at"] - ctx.current.at).total_seconds(), 0, "SECONDS", sense="AT_MOST")


def registration(ctx, max_age_s):
    reg = ctx.data.snapshots.get("registration")
    if reg is None:
        return missing("NO_REGISTRATION")
    age = (ctx.current.at - reg["created_at"]).total_seconds()
    return outcome(age <= max_age_s, f"등록 후 {max_age_s}초 이내 여부. 실제 접속 기기 일치 여부는 미확인",
                   age, max_age_s, "SECONDS", sense="AT_MOST")


def ip_change(ctx, window_s, min_changes):
    if not ctx.data.ip_key:
        return missing("NO_CURRENT_NETWORK_KEY")
    gap = ctx.coverage("accesses", window_s)
    if gap:
        return gap
    rows = ctx.recent("accesses", window_s)
    if not rows:
        return unknown("NO_BASELINE_IP")
    if any(a.at == b.at and a.ip_key != b.ip_key for a, b in zip(rows, rows[1:])):
        return unknown("AMBIGUOUS_ORDER")
    sequence = [e.ip_key for e in rows] + [ctx.data.ip_key]
    n = sum(a != b for a, b in zip(sequence, sequence[1:]))
    return outcome(n >= min_changes, f"최근 {window_s}초 관측 접속 주소 변경 {n}회", n, min_changes, "COUNT")


# Explicit coverage gaps. No speculative IP-to-member matches or invented device logs.
RULES = (
    Rule("AUTH01", "본인 확인 반복 불일치", "authentication", "identity",
         ("identity_checks.action", "identity_checks.success", "identity_checks.error_code"), mismatches),
    Rule("AUTH02", "연속 PIN 실패 누계", "authentication", "credential",
         ("credential.failed_count",), pin_streak),
    Rule("AUTH03", "고객별 반복 로그인 실패", "authentication", "credential", (),
         lambda ctx: missing("LOGIN_MEMBER_BINDING_UNCONFIRMED")),
    Rule("AUTH04", "인증수단 변경 직후 거래", "authentication", "credential", (),
         lambda ctx: missing("NO_CREDENTIAL_CHANGE_HISTORY")),
    Rule("SES01", "토큰 발급 직후 요청", "session", "session",
         ("jwt.issued_at", "jwt.expires_at", "request.requested_at"), token_age),
    Rule("SES02", "만료 시각 경과", "session", "session",
         ("jwt.expires_at", "request.requested_at"), expiry),
    Rule("SES03", "실제 로그인 직후 요청", "session", "session", (),
         lambda ctx: missing("NO_BOUND_LOGIN_TIME")),
    Rule("DEV01", "기기 등록 직후 거래", "device", "device", ("registration.created_at",), registration),
    Rule("DEV02", "신규 기기 접속", "device", "device", (),
         lambda ctx: missing("NO_CURRENT_DEVICE_BINDING")),
    Rule("DEV03", "기기 환경 변경", "device", "device", (),
         lambda ctx: missing("NO_DEVICE_ENVIRONMENT_HISTORY")),
    Rule("NET01", "접속 주소 급변", "network", "network",
         ("request.ip_key", "accesses.ip_key", "accesses.created_at"), ip_change),
)
