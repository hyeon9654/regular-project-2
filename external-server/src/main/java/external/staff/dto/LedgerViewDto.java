package external.staff.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    S11 거래내역 조회 답 ( 직원 웹 data/staffData.js 의 ledger 예시와 같은 모양 )
    recon ( 00시 대사 ) 은 아직 결과를 저장하는 곳이 없어 null 로 보낸다
*/
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class LedgerViewDto {
    private String copiedAt;                    // 사본 마지막 반영 시각 ( 2026.11.27 09:00:05 )
    private String from;                        // 조회한 기간 시작 ( 2026.11.26 )
    private String to;                          // 조회한 기간 끝
    private List<LedgerRowDto> rows;            // 최근 거래부터 , 최대 500줄
    private ReconDto recon;                     // 00시 대사 ( 없으면 null )
}
