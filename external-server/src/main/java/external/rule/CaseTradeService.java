package external.rule;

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

    private final JdbcTemplate db;

    // 이번 거래 전 24시간 안의 입출금 찾기 (없으면 빈 목록)
    private List<Trade> findDayTrades(String caseNo) {
        return db.query(DAY_SQL, (row, number) -> new Trade(           // 결과를 한 줄씩 Trade로 바꾸기
                row.getObject("occurred_at", LocalDateTime.class),     // 거래한 시각
                row.getString("entry_type"),                           // 거래 종류
                row.getLong("amount")                                  // 금액
        ), caseNo);                                                    // SQL의 ? 자리에 사건 번호 넣기
    }
}