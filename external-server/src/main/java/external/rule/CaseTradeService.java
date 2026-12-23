package external.rule;

import external.rule.dto.CaseTrades;
import external.rule.dto.Trade;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

// 사건의 거래와 이어진 거래들을 한 건씩 찾기
@Service
@RequiredArgsConstructor
public class CaseTradeService {

    // 이번 거래 전 24시간 안의 입출금을 최근 것부터 10건 찾는 SQL
    private static final String DAY_SQL = """
            SELECT g.occurred_at, g.entry_type, g.amount
            FROM public.incident i
            JOIN public.transfer t ON t.request_id = i.request_id
            JOIN public.ledger g ON g.account_id = t.account_id
            WHERE i.case_no = ?
              AND g.occurred_at >= t.created_at - INTERVAL '24 hours'
              AND g.occurred_at < t.created_at
            ORDER BY g.occurred_at DESC, g.entry_id DESC
            LIMIT 10
            """;

    // 같은 받는 계좌로 6개월 안에 보낸 이체를 최근 것부터 5건 찾는 SQL
    private static final String SENT_SQL = """
            SELECT p.created_at AS occurred_at, p.request_type AS entry_type, p.amount
            FROM public.incident i
            JOIN public.transfer t ON t.request_id = i.request_id
            JOIN public.transfer p ON p.account_id = t.account_id
                                  AND p.to_account_no = t.to_account_no
            WHERE i.case_no = ?
              AND p.status = '완료'
              AND p.processed_at < t.created_at
              AND p.created_at >= t.created_at - INTERVAL '6 months'
            ORDER BY p.created_at DESC, p.request_id DESC
            LIMIT 5
            """;

    private final JdbcTemplate db;

    // 거래 목록 두 개 찾기 (내 사건인지 확인한 뒤에만 부르기)
    public CaseTrades findTrades(String caseNo, String type) {
        List<Trade> dayTrades = findList(DAY_SQL, caseNo);             // 24시간 입출금
        List<Trade> sentTrades = null;                                 // 이체가 아니면 null 그대로
        if ("이체".equals(type)) {                                     // 이번 거래가 이체면
            sentTrades = findList(SENT_SQL, caseNo);                   // 같은 계좌로 보낸 기록
        }
        return new CaseTrades(dayTrades, sentTrades);                  // 상자에 담아 돌려주기
    }

    // SQL로 거래를 찾아 목록으로 돌려주기 (없으면 빈 목록)
    private List<Trade> findList(String sql, String caseNo) {
        return db.query(sql, (row, number) -> new Trade(               // 결과를 한 줄씩 Trade로 바꾸기
                row.getObject("occurred_at", LocalDateTime.class),     // 거래한 시각
                row.getString("entry_type"),                           // 거래 종류
                row.getLong("amount")                                  // 금액
        ), caseNo);                                                    // SQL의 ? 자리에 사건 번호 넣기
    }

}