package external.rule;

import external.common.audit.Audit;
import external.common.audit.AuditTarget;
import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.employee.RoleEntity;
import external.employee.RoleRepository;
import external.incident.explanation.ReviewWorkflow;
import external.rule.dto.CaseFacts;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 사건의 거래를 같은 계좌의 지난 거래와 비교하기
@Service
@RequiredArgsConstructor
public class CaseCheckService {

    // 사건 번호 하나로 비교 숫자를 세는 SQL (결과는 한 줄)
    private static final String COUNT_SQL = """
            WITH this_trade AS (
                SELECT t.account_id, t.request_type, t.amount, t.to_account_no, t.created_at
                FROM public.incident i
                JOIN public.transfer t ON t.request_id = i.request_id
                WHERE i.case_no = ?
            )
            SELECT n.request_type, n.amount, n.created_at,
                   count(p.request_id)           AS past_count,
                   min(p.created_at)::date       AS first_day,
                   round(avg(p.amount))::bigint  AS average_amount,
                   max(p.amount)::bigint         AS max_amount,
                   count(*) FILTER (WHERE floor(extract(hour FROM p.created_at) / 6)
                                        = floor(extract(hour FROM n.created_at) / 6)) AS same_time_count,
                   (CASE WHEN n.request_type = '이체'
                         THEN count(*) FILTER (WHERE p.to_account_no = n.to_account_no) END)::int AS sent_count,
                   (SELECT count(*) FROM public.incident i2
                    JOIN public.transfer t2 ON t2.request_id = i2.request_id
                    WHERE t2.account_id = n.account_id AND i2.created_at < n.created_at) AS past_case_count,
                                   (SELECT count(*) FROM public.ledger g
                                    WHERE g.account_id = n.account_id AND g.entry_type IN ('입금', '이체입금')
                                      AND g.occurred_at >= n.created_at - INTERVAL '24 hours'
                                      AND g.occurred_at < n.created_at) AS received_count,
                                   (SELECT coalesce(sum(g.amount), 0)::bigint FROM public.ledger g
                                    WHERE g.account_id = n.account_id AND g.entry_type IN ('입금', '이체입금')
                                      AND g.occurred_at >= n.created_at - INTERVAL '24 hours'
                                      AND g.occurred_at < n.created_at) AS received_amount
            FROM this_trade n
            LEFT JOIN public.transfer p
                   ON p.account_id = n.account_id
                  AND p.request_type = n.request_type
                  AND p.status = '완료'
                  AND p.processed_at < n.created_at
                  AND p.created_at >= n.created_at - INTERVAL '6 months'
              GROUP BY n.account_id, n.request_type, n.amount, n.to_account_no, n.created_at
            """;

    private final JdbcTemplate db;                 //  SQL을 실행하고 결과를 돌려줌
    private final RoleRepository roleRepository;   // 직원의 지금 직급 찾기
    private final ReviewWorkflow reviewWorkflow;   // 직원이 볼 수 있는 사건 목록 (소명 담당 코드, 불러다 쓰기만)

    // 내가 볼 수 있는 사건인지 보기 (볼 수 있으면 true)
    public boolean isMine(String caseNo, long employeeId) {
        boolean leader = roleRepository.findNowRole(employeeId, LocalDateTime.now())   // 지금 직급 찾기
                .map(RoleEntity::isLeader)                                             // 팀장이면 true
                .orElse(false);                                                        // 직급이 없으면 false
        return reviewWorkflow.queue(employeeId, leader).stream()                       // 볼 수 있는 사건을 하나씩 보기
                .anyMatch(item -> item.caseNo().equals(caseNo)                         // 번호가 같고
                        && !"미배정".equals(item.stage()));                             // 맡은 사람이 있는 사건이면 true
    }

    // 내 사건이면 비교 숫자 돌려주기 (누가 어느 사건을 조사했는지 감사로그에 남음)
    @Audit("사건 조사")
    public CaseFacts findFacts(@AuditTarget("사건") String caseNo, long employeeId) {
        if (!isMine(caseNo, employeeId)) {                                             // 내 사건이 아니면
            throw new BusinessException(CommonErrorCode.NOT_FOUND);                    // 404
        }
        return countFacts(caseNo);                                                     // 비교 숫자 세기
    }

    // 사건 번호로 비교 숫자 세기
    private CaseFacts countFacts(String caseNo) {
        return db.queryForObject(COUNT_SQL, (row, number) -> new CaseFacts(   // 결과 한 줄을 CaseFacts로 바꾸기
                row.getString("request_type"),                                // 거래 종류
                row.getLong("amount"),                                        // 금액
                row.getObject("created_at", LocalDateTime.class),             // 요청 시각
                row.getInt("past_count"),                                     // 지난 거래 수
                row.getObject("first_day", LocalDate.class),                  // 가장 오래된 날 (없으면 null)
                row.getObject("average_amount", Long.class),                  // 평균 (없으면 null)
                row.getObject("max_amount", Long.class),                      // 최대 (없으면 null)
                row.getInt("same_time_count"),                                // 같은 시간대 수
                row.getObject("sent_count", Integer.class),                   // 보낸 횟수 (이체가 아니면 null)
                row.getInt("past_case_count"),                                // 지난 사건 수
                row.getInt("received_count"),                                 // 24시간 안에 받은 횟수
                row.getLong("received_amount")                                // 24시간 안에 받은 돈의 합
        ), caseNo);                                                           // SQL의 ? 자리에 사건 번호 넣기
    }
}