package external.staff.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    거래내역 한 줄 ( DB1 사본 ledger + account )
*/
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class LedgerRowDto {
    private String txNo;                        // 거래번호
    private String time;                        // 일시 ( 11.26 12:31 )
    private String accountNo;                   // 계좌번호
    private String type;                        // 입금 , 출금 , 이체입금 , 이체출금
    private String amount;                      // 금액 ( 들어오면 + , 나가면 - , +100,000 )
    private String balance;                     // 거래 후 잔액 ( 4,334,500 )
    private String other;                       // 상대 계좌 ( 없으면 - )
    private String memo;                        // 메모 ( 없으면 - )
}
