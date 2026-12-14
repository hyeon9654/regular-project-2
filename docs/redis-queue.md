# Redis 스트림 큐로 서버1 → 서버2 호출하기

> 서버1(외부)이 서버2(내부, 원장)에 일을 시킬 때 mTLS HTTP 대신 Redis 스트림을 쓴다.
> 서버2가 외부 요청을 직접 받지 않게 하려는 것이다. 서버2는 Redis에서 일을 **가져가기만** 한다.
> 2026-12-13에 리스트에서 스트림으로 바꿨다. 리스트는 꺼내는 순간 요청이 사라져서, 서버2가 처리하다 꺼지면 요청을 잃었다.

## 한눈에 보기

```
서버1 LedgerQueue
  1) XADD stream:ledger {message: {id, type, memberId, body, deadline}}   ← 장부에 일 넣기
  2) BLPOP reply:{id}  (최대 5초)                                          ← 답 기다리기
                │
          Redis (스트림 + 리스트)
                │
서버2 QueueWorker (일꾼 4명, 그룹 ledger-workers)
  0) 30초 넘게 처리 중인 요청이 있으면 XCLAIM 으로 이어받기                  ← 하다 만 것
  1) XREADGROUP ... > (2초씩 기다림)                                       ← 새 일 꺼내기
  2) type 에 맞는 QueueHandler.handle() 실행
  3) LPUSH reply:{id} 답 + EXPIRE 30초                                     ← 답 돌려주기
     (마감 0인 요청은 SET result:{id} 답 EX 7일 도 함)                      ← 결과판
  4) XACK + XDEL                                                           ← 장부에서 치우기
```

| Redis 키 | 종류 | 누가 쓰나 | 남는 기간 |
|---|---|---|---|
| `stream:ledger` | 스트림 (그룹 `ledger-workers`) | 서버1 넣음, 서버2 꺼냄 | 처리 끝나면 지움 |
| `reply:{id}` | 리스트 | 서버2 넣음, 기다리는 서버1 꺼냄 | 30초 |
| `result:{id}` | 글자 | 서버2 적음, 서버1이 나중에 읽음 | 7일 |
| `busy:{type}:{memberId}` | 글자 (요청번호) | 서버1만 | 7일, 끝나면 뗌 |

- 그룹은 서버2가 켜질 때 만든다(`XGROUP CREATE ... MKSTREAM`). 이미 있으면 그대로 쓴다.
- 일꾼이 "끝났어요"(`XACK`)를 하기 전에 꺼지면 요청은 **처리 중 목록**에 남는다. 30초 뒤 다른 일꾼이 이어받는다.
- 요청 안에 비밀번호 해시가 들어 있을 수 있어서, 끝나면 `XDEL`로 내용까지 지운다.

## 두 가지 보내는 법: `ask` 와 `submit`

| | `ask` (마감 5초) | `submit` (마감 0 = 마감 없음) |
|---|---|---|
| 쓰는 곳 | 가입, 신분증 같은 사람 확인, 내 정보 보기·바꾸기 | **계좌 개설** |
| 5초 안에 답 옴 | 결과 | 결과 (같음) |
| 5초 안에 답 없음 | 서버1이 `XDEL`로 회수하고 **503 `LEDGER_DOWN`** | 장부에 **남겨 둠** → 빈 상자 → 서버1이 **202 + 요청번호** |
| 서버2가 마감 지난 요청을 꺼내면 | 처리하지 않고 버림 (서버1이 이미 포기함) | 마감이 없어 언제든 처리 |
| 서버2에서 예상 못 한 오류 (DB 끊김 등) | 바로 500 답 | 답 없이 남겨 둠 → 30초마다 다시, **5번째에 포기**(500 답 + 결과판) |
| 업무 규칙 오류 (`BusinessException`) | 바로 실패 답 | 바로 실패 답 + 결과판 |

`submit`은 **꼭 처리돼야 하는 일**(돈, 계좌)에만 쓴다. 조회처럼 다시 눌러도 되는 일은 `ask`로 충분하다.

## 마감 없는 일(`submit`)에 꼭 붙여야 하는 것

같은 요청이 두 번 처리되거나, 고객이 두 번 누를 수 있다. 일마다 아래 셋을 챙긴다. 계좌 개설이 예시다.

1. **같은 요청은 한 번만 (서버2)** — 다시 시도·이어받기 때문에 같은 요청번호가 두 번 올 수 있다.
   계좌 개설은 DB2 `account.request_id`(UNIQUE)로 막는다. 같은 번호면 만들어 둔 계좌로 답한다.
2. **두 번 누르기 막기 (서버1)** — 누를 때마다 요청번호가 새로 생겨서 1번으로는 못 막는다.
   `BusyStore.start(type, memberId, requestId)`로 쪽지를 **스트림에 넣기 전에** 건다(`SET ... NX`). 이미 있으면 409.
   실패하면 `finish`로 떼고, 202면 남겨 둔다.
3. **나중에 결과 묻는 주소 (서버1)** — 202를 받은 앱이 3초마다 묻는다.
   쪽지에서 요청번호를 꺼내(`BusyStore.find`) 결과판을 읽는다(`LedgerQueue.findResult`). 끝났으면 쪽지를 뗀다.
   계좌 개설은 `GET /api/customer/accounts/open` → 201 계좌번호 / 202 아직 / 404 쪽지 없음 / 502·503 실패.

쪽지(`busy:`)와 결과판(`result:`)의 기간은 **같아야 한다** (`BusyStore.KEEP_TIME` = `QueueWorker.RESULT_KEEP` = 7일). 결과판만 먼저 사라지면 앱이 영원히 "아직"을 받는다.
기간을 없애지 않는 이유: 쪽지를 건 뒤 서버1이 꺼지면 아무도 쪽지를 떼지 않아 고객이 영원히 막힌다.

## 새 일 하나 붙이는 법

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
   - 회원이 누구인지는 봉투의 `message.memberId()`를 쓴다 (서버1이 토큰에서 넣은 값).
3. **서버1에서 부르기**
   ```java
   // 마감 5초
   InternalMemberResponse res =
       ledgerQueue.ask(QueueTypes.ADD_MEMBER, null, request, InternalMemberResponse.class);

   // 마감 없음 (요청번호는 부르는 쪽이 만든다)
   Optional<InternalAccountResponse> res =
       ledgerQueue.submit(requestId, QueueTypes.OPEN_ACCOUNT, memberId, request, InternalAccountResponse.class);
   ```
   - 실패는 `QueueAnswerException`(status, code)로 온다. 코드별로 나눠 처리한다.
     (예: `PHONE_TAKEN` → 409, `TRY_AGAIN` → 503, 그 밖 → 502)
   - `submit`이면 위의 "꼭 붙여야 하는 것" 세 가지를 같이 만든다.

## 설정

| 항목 | 서버1 | 서버2 |
|---|---|---|
| `spring.data.redis.host/port` | 같은 Redis | 같은 Redis |
| `spring.data.redis.timeout` | `10s` (답 5초 기다리므로 더 길게) | `10s` (스트림 2초 기다림보다 길게) |
| `lettuce.pool.max-active` | `32` (동시에 답 기다리는 사람 수) | – |
| `lettuce.pool.max-wait` | `2s` | – |

- **`commons-pool2` 의존성이 꼭 필요하다.** 없으면 기다리는 명령마다 새 연결을 만들고 `TCP_KEEP...` 경고가 계속 나온다.
- 서버2는 시작할 때 연결 풀을 만들며 `TCP_KEEP` 경고가 **한 번** 뜰 수 있다. 정상이다.
- 서버2를 끄면 `큐 일꾼 멈춤` 로그가 찍힌다.
- **브랜치를 합치거나 바꾼 뒤에는 서버1·서버2를 둘 다 새로 켠다.** 한쪽만 리스트 코드면 요청이 서로 다른 곳으로 간다.

## 지금 큐로 옮긴 것 / 아직 아닌 것

| 일 | 상태 |
|---|---|
| 회원 가입 (`ADD_MEMBER`) | 큐 `ask` |
| 신분증 같은 사람 확인 (`SAME_PERSON`) | 큐 `ask` |
| 계좌 개설 (`OPEN_ACCOUNT`) | 큐 `submit` (202 접수 + 앱이 결과 물음) |
| 내 정보 보기·바꾸기 (`FIND_PROFILE`, `CHANGE_INFO`) | 서버2 처리기 있음, 서버1 만드는 중 |
| 원장 조회·이체 (`LedgerClient`) | 아직 mTLS HTTP (팀 합의 후) |

그래서 `InternalClientConfig`의 mTLS 설정과 인증서는 **지우면 안 된다.**

## 직접 시험하기 (redis-cli 창에서)

```
XLEN stream:ledger                                  # 장부에 남은 요청 수 (평소 0)
XINFO GROUPS stream:ledger                          # 그룹 ledger-workers 가 있는지
XPENDING stream:ledger ledger-workers - + 10        # 처리 중 목록 (번호표, 맡은 일꾼, 몇 번 꺼냈는지)
GET result:{요청번호}                                # 마감 없는 일의 결과
GET busy:OPEN_ACCOUNT:{회원번호}                     # 계좌 개설 쪽지
```

- 가입: 정상 201, 같은 사람 409 `ALREADY_SIGNED_UP`, 서버2 끄고 요청 → 5초 뒤 503 + `XLEN` 0
- 계좌 개설: 서버2 끄고 요청 → 5초 뒤 202 + `XLEN` 1 → 서버2 켜면 계좌 생기고 `result` 201
- PowerShell 에서 `redis-cli` 인자로 `*` 를 넘기면 글자가 바뀐다. `XADD ... *` 는 redis-cli 창 안에서 친다.

## 배포할 때 챙길 것

- Redis가 꺼졌다 켜져도 스트림이 남게 **`appendonly yes`**, 메모리가 차도 요청을 지우지 않게 **`maxmemory-policy noeviction`**.
- Redis는 **프라이빗 서브넷 + 보안그룹**으로 서버1·서버2에서만 접근되게 한다.
- `requirepass`(AUTH)를 켜고 비밀번호는 `.env`로 넣는다 (커밋 금지).
- 구간 암호화(TLS)가 필요하다. EC2에 직접 설치하면 사설 CA로 Redis mTLS가 가능하고, ElastiCache는 서버 TLS만 가능하다.
- 큐 구간(서버1 → Redis → 서버2)은 Nginx를 거치지 않는다.
- Redis 하나가 꺼지면 큐 전체가 멈춘다(단일 장애점). 시연 규모에서는 받아들이고, 꺼진 동안 서버1은 503을 낸다.

## 팀에서 정해야 할 것

- 원장 조회·이체도 큐로 옮길지 (옮기면 README의 "메시지 큐 안 씀" 문구를 고쳐야 한다). 이체를 `submit`으로 옮기면 쪽지는 회원 대신 계좌나 거래번호 기준으로 다시 정해야 한다 (한 사람이 이체를 연달아 할 수 있으므로).
- Redis를 어디에 둘지 (EC2 직접 설치 vs ElastiCache), 인증·TLS 방식
