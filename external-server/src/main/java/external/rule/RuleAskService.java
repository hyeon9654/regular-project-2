package external.rule;

import external.ai.AiJobs;
import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.market.MarketRedis;
import external.rule.dto.*;
import io.lettuce.core.ScriptOutputType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RuleAskService {

    static final String KIND = "rule";                 // 작업 큐 종류 (서버3 rule_worker.py의 JobQueue(redis, "rule")와 같아야 함)
    private static final long WAIT_MILLIS = 50000;     // 답을 기다리는 최대 시간 50초 (Nginx 60초보다 짧게)
    private static final long CHECK_MILLIS = 500;      // 결과 칸을 보는 간격 0.5초
    private static final String KEEP_SECONDS = "600";  // 일감을 Redis에 두는 최대 시간 600초 (10분)

    private final AiJobs jobs;                 // 서버3 작업 큐에 넣기·읽기 (불러다 쓰기만)
    private final MarketRedis marketRedis;     // 다 쓴 일감 지우기 (시황 코드, 불러다 쓰기만)
    private final JsonMapper jsonMapper;

    private final CaseCheckService caseCheckService;   // 사건 비교 숫자 세기
    private final CaseReasonService caseReasonService; // 고객 소명을 가려서 꺼내기
    private final CaseTradeService caseTradeService;   // 이어진 거래를 한 건씩 찾기
    private final MyCaseService myCaseService;         // 급한 내 사건 찾기


    // 결과 칸을 0.5초마다 보다가 답을 돌려줌 (서버3 실패, 50초 넘김, 서버 꺼짐이면 null)
    private <T> T waitAnswer(String id, Class<T> type) {             // type = 결과를 담을 클래스, T = 그 클래스 모양으로 돌려줌
        long deadline = System.currentTimeMillis() + WAIT_MILLIS;    // 이 시각까지만 기다림
        try {
            while (System.currentTimeMillis() < deadline) {          // 기다릴 시간이 남아 있으면 계속
                Map<String, String> job = jobs.read(KIND, id);       // 일감 칸 전체 읽기 (status, result 등)
                String status = job.get("status");                   // 지금 상태
                if ("SUCCEEDED".equals(status)) {                    // 서버3이 끝냈으면
                    return jsonMapper.readValue(job.get("result"), type);    // 결과 JSON을 받은 클래스 모양으로 바꿔 돌려줌
                }
                if ("FAILED".equals(status)) {                       // 서버3이 실패로 남겼으면 (일꾼이 죽어 30초 잡아 두기가 3번 끝남 등)
                    return null;                                     // 답 없음
                }
                Thread.sleep(CHECK_MILLIS);                          // 0.5초 쉬고 다시 보기
            }
            return null;                                             // 50초가 지남
        } catch (InterruptedException e) {                           // 서버가 꺼지는 중이라 기다리기가 끊김
            Thread.currentThread().interrupt();                      // 끊겼다는 표시를 다시 세워 둠 (자바 스레드 규칙)
            return null;                                             // 답 없음
        }
    }

    // 일감이 10분 뒤 저절로 지워지게 하기 (서버1이 꺼져도 고객 소명이 안 남게)
    private void setTimeOver(String id) {
        jobs.evaluate(
                "return redis.call('EXPIRE', KEYS[1], ARGV[1])",   // Redis 명령: 이 칸을 정한 초 뒤에 지워라
                ScriptOutputType.INTEGER,                          // 돌려받는 값은 숫자
                new String[]{"ai:jobs:" + KIND + ":job:" + id},    // KEYS[1] = 이 일감이 든 칸 이름
                KEEP_SECONDS);                                     // ARGV[1] = 600초
    }

    // 다 쓴 일감을 Redis에서 지움 (아직 안 꺼낸 일감이면 대기 줄에서도 뺌, 실패해도 로그만 남김)
    private void deleteJob(String id, Object job) {                  // Object = 어떤 일감이든 받음 (RuleJob, TalkJob)
        try {
            marketRedis.finish(KIND, id, jsonMapper.writeValueAsString(job));   // 넣을 때와 같은 JSON 글자를 줘야 지워짐
        } catch (RuntimeException e) {                                              // Redis가 끊겼으면
            log.warn("규정 일감 지우기 실패 {}", e.getClass().getSimpleName());        // 오류 종류만 남김 (질문 글은 로그에 안 남김)
        }
    }

    // 일감을 서버3에 보내고 결과 받기 (못 받으면 null)
    private <T> T sendJob(Object job, Class<T> type) {
        String id = UUID.randomUUID().toString();                       // 일감마다 새 번호
        T answer = null;                                                // 받은 결과 (못 받으면 null 그대로)
        try {
            if (jobs.submit(KIND, id, job) == 1) {                      // 일감 넣기 (1 = 새로 넣음)
                setTimeOver(id);                                        // 10분 만료 걸기
                answer = waitAnswer(id, type);                          // 결과 기다리기
            }
        } catch (RuntimeException e) {                                  // Redis 끊김, 결과 JSON 모양이 틀림
            log.warn("규정 도우미 실패 {}", e.getClass().getSimpleName()); // 오류 종류만 남김 (질문 글은 안 남김)
        } finally {                                                     // 결과를 받았든 못 받았든 꼭 실행
            deleteJob(id, job);                                         // 다 쓴 일감 지우기
        }
        return answer;                                                  // 결과 돌려주기
    }


    // 대화방 번호 만들기 (직원마다, 사건마다 방이 따로)
    private String makeRoom(long employeeId, String caseNo) {
        if (caseNo == null) {                    // 사건 화면이 아니면
            return employeeId + ":";             // 직원 번호만 쓰기 (예: "12:")
        }
        return employeeId + ":" + caseNo;        // 직원 번호와 사건 번호 잇기 (예: "12:MK-20261223-0558C")
    }

    // 규정 질문을 서버3에 묻고 답 받기
    public RuleAskResponse ask(RuleAskRequest request, long employeeId) {
        if (!jobs.enabled()) {                                          // 작업 큐 설정(ai.jobs.redis.url)이 비어 있으면
            throw new BusinessException(RuleErrorCode.RULE_OFF);        // 503
        }
        CaseFacts caseFacts = null;                                     // 사건 화면이 아니면 null 그대로
        CaseReason caseReason = null;                                   // 사건 화면이 아니면 null 그대로
        CaseTrades caseTrades = null;                                   // 사건 화면이 아니면 null 그대로
        List<MyCase> myCases = null;                                    // [자동]이 아니면 null 그대로

        if (request.kind() == RuleKind.AUTO && request.caseNo() != null) {          // [자동]이고 사건 번호가 왔으면
            caseFacts = caseCheckService.findFacts(request.caseNo(), employeeId);   // 내 사건인지 확인하고 숫자 세기 (아니면 404)
            caseReason = caseReasonService.findReason(request.caseNo());            // 내 사건이 맞으니 소명 꺼내기
            caseTrades = caseTradeService.findTrades(request.caseNo(), caseFacts.type());   // 거래 목록 찾기
        }
        if (request.kind() == RuleKind.AUTO) {                          // [자동]이면 (사건 화면이 아니어도)
            myCases = myCaseService.findMyCases(employeeId);            // 급한 내 사건 5건 찾기
        }
        String room = makeRoom(employeeId, request.caseNo());           // 이 직원, 이 사건의 대화방 번호
        String question = TextHider.hide(request.question(), null, null);   // 질문 속 긴 번호 가리기 (비교할 계좌번호는 없으니 null)
        RuleJob job = new RuleJob(question, request.kind(), caseFacts, caseReason, caseTrades, myCases, room); // 서버3에 보낼 일감
        RuleAskResponse answer = sendJob(job, RuleAskResponse.class);   // 일감을 보내고 답 받기
        if (answer == null || answer.answer() == null) {                // 답이 없거나 서버3이 실패로 답했으면
            throw new BusinessException(RuleErrorCode.RULE_NO_ANSWER);  // 502
        }
        return answer;                                                  // 답과 찾은 조항 돌려주기
    }


    // 대화방에 할 일을 서버3에 보내고 대화 받기
    private TalkList sendTalk(TalkWork work, String caseNo, long employeeId) {
        if (!jobs.enabled()) {                                                     // 작업 큐가 꺼져 있으면
            throw new BusinessException(RuleErrorCode.RULE_OFF);                   // 503
        }
        if (caseNo != null && !caseCheckService.isMine(caseNo, employeeId)) {      // 사건 화면인데 내 사건이 아니면
            throw new BusinessException(CommonErrorCode.NOT_FOUND);                // 404
        }
        TalkJob job = new TalkJob(work, makeRoom(employeeId, caseNo));             // 할 일과 대화방 번호를 담은 일감
        TalkList talks = sendJob(job, TalkList.class);                             // 일감을 보내고 대화 받기
        if (talks == null) {                                                       // 못 받았으면
            throw new BusinessException(RuleErrorCode.RULE_NO_ANSWER);             // 502
        }
        return talks;                                                              // 대화 돌려주기
    }

    // 대화 불러오기
    public TalkList readTalks(String caseNo, long employeeId) {
        return sendTalk(TalkWork.READ, caseNo, employeeId);                        // 할 일 = 불러오기
    }

    // 대화 지우기 (빈 목록이 돌아옴)
    public TalkList deleteTalks(String caseNo, long employeeId) {
        return sendTalk(TalkWork.DELETE, caseNo, employeeId);                      // 할 일 = 지우기
    }
}