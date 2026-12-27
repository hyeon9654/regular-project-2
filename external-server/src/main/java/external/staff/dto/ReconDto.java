package external.staff.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    00시 대사 결과 ( 원장 DB2 와 사본 DB1 맞추기 , LedgerCopySync )
    지금은 맞추기 결과를 로그에만 남겨서 채울 값이 없다 ( 저장하는 표가 생기면 채운다 )
*/
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class ReconDto {
    private String date;                        // 대사한 거래일 ( 11.26 )
    private String total;                       // 계좌 수 ( 10개 )
    private String same;                        // 일치
    private String diff;                        // 불일치
    private String note;                        // 불일치 설명
}
