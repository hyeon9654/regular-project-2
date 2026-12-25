package external.rule;

import external.rule.dto.MyCase;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

// 내가 맡은 사건 중 급한 것 찾기
@Service
@RequiredArgsConstructor
public class MyCaseService {

    // 급한 순서로 내 사건을 5건 찾는 SQL (wait_until = 고객을 기다리는 기한, 내 차례면 null)
    private static final String FIND_SQL = """
            SELECT i.case_no, p.stage, i.risk_level, t.amount, i.created_at,
                   CASE WHEN p.stage IN ('탐지', '재소명요청') THEN i.deadline END AS wait_until
            FROM public.incident i
            JOIN public.transfer t ON t.request_id = i.request_id
            JOIN LATERAL (
                SELECT stage FROM public.progress WHERE case_id = i.case_id
                ORDER BY created_at DESC, event_id DESC LIMIT 1
            ) p ON true
            LEFT JOIN LATERAL (
                SELECT status FROM public.report WHERE case_id = i.case_id
                ORDER BY created_at DESC, report_id DESC LIMIT 1
            ) r ON true
            WHERE i.assignee_id = ?
              AND (p.stage = '소명도착'
                   OR (p.stage = '탐지' AND i.deadline IS NULL)
                   OR (p.stage = '동결유지' AND r.status = '반려')
                   OR (p.stage IN ('탐지', '재소명요청')
                       AND i.deadline >= CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul'))
            ORDER BY wait_until NULLS FIRST, (i.risk_level = '고위험') DESC, i.created_at, i.case_id
            LIMIT 5
            """;

    private final JdbcTemplate db;

    // 급한 내 사건을 5건까지 찾기 (없으면 빈 목록)
    public List<MyCase> findMyCases(long employeeId) {
        return db.query(FIND_SQL, (row, number) -> new MyCase(         // 결과를 한 줄씩 MyCase로 바꾸기
                row.getString("case_no"),                              // 사건 번호
                row.getString("stage"),                                // 지금 단계
                row.getString("risk_level"),                           // 위험 정도
                row.getLong("amount"),                                 // 거래 금액
                row.getObject("created_at", LocalDateTime.class),      // 탐지된 시각
                row.getObject("wait_until", LocalDateTime.class)       // 고객을 기다리는 기한 (내 차례면 null)
        ), employeeId);                                                // SQL의 ? 자리에 직원 번호 넣기
    }
}
