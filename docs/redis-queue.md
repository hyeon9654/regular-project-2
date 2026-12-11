# Redis 큐로 서버1 → 서버2 호출하기

> 서버1(외부)이 서버2(내부, 원장)에 일을 시킬 때 mTLS HTTP 대신 Redis 큐를 쓴다.
> 서버2가 외부 요청을 직접 받지 않게 하려는 것이다. 서버2는 Redis에서 일을 **가져가기만** 한다.

## 한눈에 보기

```
서버1 LedgerQueue.ask()
  1) LPUSH queue:ledger  {id, type, body, deadline}   ← 일 넣기
  2) BLPOP reply:{id}    (최대 5초)                    ← 답 기다리기
                │
          Redis (리스트)
                │
서버2 QueueWorker (일꾼 4명)
  1) BRPOP queue:ledger  (2초씩)                       ← 일 꺼내기
  2) type 에 맞는 QueueHandler.handle() 실행
  3) LPUSH reply:{id} 답 + EXPIRE 30초                 ← 답 돌려주기
```

- `deadline`(지금 + 5초)이 지난 요청은 서버2가 버린다. 서버1은 이미 포기했기 때문이다.
- 5초 안에 답이 없으면 서버1이 `LREM`으로 요청을 회수하고 **503 `LEDGER_DOWN`** 을 낸다.
- 서버2가 꺼져 있어도 요청이 쌓이지 않는다 (회수하므로).

## 새 일 하나 붙이는 법 (3곳)

예: `SAME_PERSON` 같은 새 일 종류를 만들 때.

1. **일 종류 이름 추가** — 두 서버의 `QueueTypes`에 같은 글자로 추가한다.
   - `external-server/.../queue/QueueTypes.java`
   - `internal-server/.../queue/QueueTypes.java`
2. **서버2 처리기 만들기** — `QueueHandler`를 구현한 `@Component`.
   ```java
   @Component
   @RequiredArgsConstructor
   class AddMemberHandler implements QueueHandler {
       private final MemberService memberService;
       private final QueueJson queueJson;

       public String type() { return QueueTypes.ADD_MEMBER; }

       public QueueReply handle(QueueMessage message) {
           MemberAddRequest request = queueJson.read(message.body(), MemberAddRequest.class);
           MemberAddResponse response = memberService.addMember(request);
           return QueueReply.ok(response.created() ? 201 : 200, queueJson.write(response));
       }
   }
   ```
   - 업무 규칙에 걸리면 `BusinessException`을 던진다. 실패 답은 일꾼이 만든다.
3. **서버1에서 부르기** — `LedgerQueue.ask()`.
   ```java
   InternalMemberResponse res =
       ledgerQueue.ask(QueueTypes.ADD_MEMBER, null, request, InternalMemberResponse.class);
   ```
   - 실패는 `QueueAnswerException`(status, code)로 온다. 코드별로 나눠 처리한다.
     (예: `PHONE_TAKEN` → 409, `TRY_AGAIN` → 503, 그 밖 → 502)

## 설정

| 항목 | 서버1 | 서버2 |
|---|---|---|
| `spring.data.redis.host/port` | 같은 Redis | 같은 Redis |
| `spring.data.redis.timeout` | `10s` (답 5초 기다리므로 더 길게) | `10s` (BRPOP 2초보다 길게) |
| `lettuce.pool.max-active` | `32` (동시에 답 기다리는 사람 수) | – |
| `lettuce.pool.max-wait` | `2s` | – |

- **`commons-pool2` 의존성이 꼭 필요하다.** 없으면 BRPOP/BLPOP마다 새 연결을 만들고 `TCP_KEEP...` 경고가 계속 나온다.
- 서버2는 시작할 때 연결 풀을 만들며 `TCP_KEEP` 경고가 **한 번** 뜰 수 있다. 정상이다.
- 서버2를 끄면 `큐 일꾼 멈춤` 로그가 찍힌다.

## 지금 큐로 옮긴 것 / 아직 아닌 것

| 일 | 상태 |
|---|---|
| 회원 가입 (`ADD_MEMBER`) | 큐 사용 |
| 신분증 확인 (`SAME_PERSON`) | 아직 mTLS HTTP (옮길 예정) |
| 계좌 개설 (`OPEN_ACCOUNT`) | 아직 mTLS HTTP (옮길 예정) |
| 원장 조회·이체 (`LedgerClient`) | 아직 mTLS HTTP (팀 합의 후) |

그래서 `InternalClientConfig`의 mTLS 설정과 인증서는 **지우면 안 된다.**

## 직접 시험하기

```powershell
# 서버1, 서버2, Redis 를 켜고 가입 요청 (전화번호는 꼭 따옴표로: 앞의 0 이 사라지지 않게)
# 정상 → 201, 같은 사람 다른 기기 → 409 ALREADY_SIGNED_UP, 남의 번호 → 409 PHONE_TAKEN
# 서버2 를 끄고 요청 → 5초 뒤 503 LEDGER_DOWN, 그리고 redis-cli LLEN queue:ledger 가 0
```

## 배포할 때 챙길 것

- Redis는 **프라이빗 서브넷 + 보안그룹**으로 서버1·서버2에서만 접근되게 한다.
- `requirepass`(AUTH)를 켜고 비밀번호는 `.env`로 넣는다 (커밋 금지).
- 구간 암호화(TLS)가 필요하다. EC2에 직접 설치하면 사설 CA로 Redis mTLS가 가능하고, ElastiCache는 서버 TLS만 가능하다.
- 큐 구간(서버1 → Redis → 서버2)은 Nginx를 거치지 않는다.

## 팀에서 정해야 할 것

- 신분증·계좌·원장 호출도 큐로 옮길지 (옮기면 README의 "메시지 큐 안 씀" 문구를 고쳐야 한다)
- Redis를 어디에 둘지 (EC2 직접 설치 vs ElastiCache), 인증·TLS 방식
