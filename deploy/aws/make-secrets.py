# 배포용 비밀 값 파일 만들기 ( 값은 화면에 찍지 않는다 , 이름과 개수만 찍는다 )
import base64, secrets, shutil, string
from pathlib import Path

KIT = Path("C:/BANK/deploy-kit")
SEC = KIT / "kit" / "secrets"
SEC.mkdir(parents=True, exist_ok=True)
REPO = Path("C:/KDT/main2/regular-project-2")

def alnum(n):
    abc = string.ascii_letters + string.digits
    return "".join(secrets.choice(abc) for _ in range(n))

def b64(n):
    return base64.b64encode(secrets.token_bytes(n)).decode()

def read_props(path):
    out = {}
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            k, v = line.split("=", 1)
            out[k.strip()] = v.strip()
    return out

s1 = read_props(REPO / "external-server/src/main/resources/application.properties")
ai = read_props(REPO / "ai-server/.env")

# 1. 새로 만드는 값 ( 이미 있으면 그대로 써서 두 번 돌려도 바뀌지 않게 )
keep = KIT / "generated.env"
gen = read_props(keep) if keep.exists() else {}
def get(name, maker):
    if name not in gen:
        gen[name] = maker()
    return gen[name]

g = {
    "DB1_MASTER_PASSWORD": get("DB1_MASTER_PASSWORD", lambda: alnum(28)),
    "DB2_MASTER_PASSWORD": get("DB2_MASTER_PASSWORD", lambda: alnum(28)),
    "REDIS_AUTH": get("REDIS_AUTH", lambda: alnum(40)),
    "SERVICE_APP_PW": get("SERVICE_APP_PW", lambda: alnum(28)),
    "LEDGER_APP_PW": get("LEDGER_APP_PW", lambda: alnum(28)),
    "AI_APP_PW": get("AI_APP_PW", lambda: alnum(28)),
    "JWT_SECRET": get("JWT_SECRET", lambda: b64(48)),
    "FINK_LEDGER_PAYLOAD_KEY": get("FINK_LEDGER_PAYLOAD_KEY", lambda: b64(32)),
    "MARKET_INTERNAL_TOKEN": get("MARKET_INTERNAL_TOKEN", lambda: secrets.token_hex(32)),
    "MARKET_INBOUND_TOKEN": get("MARKET_INBOUND_TOKEN", lambda: secrets.token_hex(32)),
    "ORIGIN_SECRET": get("ORIGIN_SECRET", lambda: secrets.token_hex(32)),
}
keep.write_text("".join(f"{k}={v}\n" for k, v in gen.items()), encoding="utf-8")

# 2. 이 PC 설정에서 가져오는 바깥 키
ext = {
    "SMS_API_KEY": s1.get("sms.api-key", ""),
    "SMS_API_SECRET": s1.get("sms.api-secret", ""),
    "SMS_FROM": s1.get("sms.from", ""),
    "GOOGLE_VISION_KEY": s1.get("google.vision.api-key", ""),
    "ECOS_API_KEY": s1.get("market.ecos.api-key", ""),
    "KRX_API_KEY": s1.get("market.krx.api-key", ""),
    "GEMINI_API_KEY_SERVER1": s1.get("market.gemini.api-key", ""),
    "GEMINI_API_KEY_RULE": ai.get("GEMINI_API_KEY", ""),
}

def write(name, pairs):
    path = SEC / name
    path.write_text("".join(f"{k}={v}\n" for k, v in pairs), encoding="utf-8", newline="\n")
    empty = [k for k, v in pairs if v == ""]
    print(f"{name:<16} {len(pairs)} 줄" + (f"  ( 빈 값 : {', '.join(empty)} )" if empty else ""))

write("server1.env", [
    ("DB1_USER", "fink_service_app"), ("DB1_PASSWORD", g["SERVICE_APP_PW"]),
    ("REDIS_PASSWORD", g["REDIS_AUTH"]), ("JWT_SECRET", g["JWT_SECRET"]),
    ("SMS_API_KEY", ext["SMS_API_KEY"]), ("SMS_API_SECRET", ext["SMS_API_SECRET"]), ("SMS_FROM", ext["SMS_FROM"]),
    ("GOOGLE_VISION_KEY", ext["GOOGLE_VISION_KEY"]),
    ("ECOS_API_KEY", ext["ECOS_API_KEY"]), ("KRX_API_KEY", ext["KRX_API_KEY"]), ("GEMINI_API_KEY", ext["GEMINI_API_KEY_SERVER1"]),
    ("MARKET_INTERNAL_TOKEN", g["MARKET_INTERNAL_TOKEN"]), ("MARKET_INBOUND_TOKEN", g["MARKET_INBOUND_TOKEN"]),
    ("FINK_LEDGER_PAYLOAD_KEY", g["FINK_LEDGER_PAYLOAD_KEY"]),
])
write("server2.env", [
    ("DB2_USER", "fink_ledger_app"), ("DB2_PASSWORD", g["LEDGER_APP_PW"]),
    ("REDIS_PASSWORD", g["REDIS_AUTH"]), ("FINK_LEDGER_PAYLOAD_KEY", g["FINK_LEDGER_PAYLOAD_KEY"]),
])
write("server3.env", [
    ("RULE_DB_USER", "fink_ai_app"), ("RULE_DB_PASSWORD", g["AI_APP_PW"]), ("RULE_DB_NAME", "fink_service"), ("RULE_DB_PORT", "5432"),
    ("REDIS_AUTH", g["REDIS_AUTH"]),
    ("GEMINI_API_KEY", ext["GEMINI_API_KEY_RULE"]), ("GOOGLE_VISION_API_KEY", ext["GOOGLE_VISION_KEY"]),
    ("EXPLANATION_LLM_URL", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"),
    ("EXPLANATION_LLM_MODEL", "gemini-3.1-flash-lite"), ("EXPLANATION_LLM_API_KEY", ext["GEMINI_API_KEY_SERVER1"]),   # 시황과 같은 키
])
write("db-admin.env", [
    ("DB_MASTER_USER", "fink_admin"),
    ("DB1_MASTER_PASSWORD", g["DB1_MASTER_PASSWORD"]), ("DB2_MASTER_PASSWORD", g["DB2_MASTER_PASSWORD"]),
    ("SERVICE_APP_PW", g["SERVICE_APP_PW"]), ("LEDGER_APP_PW", g["LEDGER_APP_PW"]), ("AI_APP_PW", g["AI_APP_PW"]),
])
(SEC / "origin-secret.conf").write_text(
    "# CloudFront 비밀 머리글 확인 ( 값은 CloudFront 원본 머리글 X-Fink-Origin 과 같음 )\n"
    f"if ( $http_x_fink_origin != \"{g['ORIGIN_SECRET']}\" ) {{\n    return 403;\n}}\n", encoding="utf-8", newline="\n")
print("origin-secret.conf")

# 3. 직원 PC 인증서 CA ( 이 PC 의 BANK-PC-001 인증서를 배포에서도 그대로 쓰려고 )
for src, dst in (("C:/fink-pc-certs/ca.crt", "pc-ca.crt"), ("C:/fink-pc-certs/ca.key", "pc-ca.key")):
    shutil.copyfile(src, SEC / dst)
    print(dst)

# 4. AWS CloudFormation 화면에 붙여 넣을 값 ( 이 PC 에만 둔다 )
(KIT / "aws-params.txt").write_text(
    "# CloudFormation 스택 만들 때 매개변수 칸에 그대로 붙여 넣기 ( 이 파일은 올리지 않는다 )\n"
    f"Db1MasterPassword={g['DB1_MASTER_PASSWORD']}\n"
    f"Db2MasterPassword={g['DB2_MASTER_PASSWORD']}\n"
    f"RedisAuthToken={g['REDIS_AUTH']}\n"
    f"OriginSecret={g['ORIGIN_SECRET']}\n", encoding="utf-8")
print("aws-params.txt ( 매개변수 4개 )")
