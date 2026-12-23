package external.incident.explanation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

// 사건의 소명을 읽어 주기 (업무 도우미가 씀)
@Service
@RequiredArgsConstructor
public class ExplanationReader {

    // 사건 번호로 마지막 소명 하나를 찾는 SQL
    private static final String LAST_SQL = """
            SELECT x.explanation_id, x.relationship, x.narrative, t.to_account_no, a.account_no
            FROM public.explanation x
            JOIN public.incident i ON i.case_id = x.case_id
            JOIN public.transfer t ON t.request_id = i.request_id
            JOIN public.account a ON a.account_id = t.account_id
            WHERE i.case_no = ?
            ORDER BY x.created_at DESC, x.explanation_id DESC
            LIMIT 1
            """;

    private final JdbcTemplate db;
    private final ExplanationAnalysis analysis;   // 서류 분석 결과 읽기 (소명 담당 코드, 불러다 쓰기만)

    // DB에서 꺼낸 소명 (아직 번호를 안 가림 → 서버3에 그대로 보내면 안 됨)
    public record LastExplanation(
            long id,                 // 소명 번호 (서류 분석 결과를 찾을 때 씀)
            String relation,         // 받는 사람과의 관계
            String reason,           // 고객이 쓴 소명 글
            String toAccountNo,      // 받는 계좌번호 (이체가 아니면 null)
            String accountNo         // 고객 계좌번호
    ) {}

    // 사건의 마지막 소명 찾기 (없으면 null)
    public LastExplanation findLast(String caseNo) {
        return db.query(LAST_SQL, (row, number) -> new LastExplanation(   // 결과 한 줄을 상자에 담기
                row.getLong("explanation_id"),                            // 소명 번호
                row.getString("relationship"),                            // 관계
                row.getString("narrative"),                               // 소명 글
                row.getString("to_account_no"),                           // 받는 계좌번호
                row.getString("account_no")                               // 고객 계좌번호
        ), caseNo).stream().findFirst().orElse(null);                     // 첫 줄 꺼내기, 없으면 null
    }
}