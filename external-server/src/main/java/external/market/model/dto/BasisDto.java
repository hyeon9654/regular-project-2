package external.market.model.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    근거 이슈 한 개와 그 이슈의 AI 평가
    [1] 줄 때 : T5 근거 이슈 평가 , 서버3 시황에 피드백 부탁할 때 ( 순서 , 이슈 제목 · 요약 , 평가 )
        서버3 에 줄 때는 업종 태그 sectors 와 이 이슈로 묶은 글 messages 를 더 채운다 ( 12-15 , 후속 글 찾기 · 업종 반응에 쓴다 )
    [2] 받을 때 : 서버3 시황이 보낸 평가 ( issueId , fact , impact , reason 만 )
    @Builder ( toBuilder = true ) : 이미 만든 DTO 에 업종 태그 , 글만 더 채울 때 쓴다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder ( toBuilder = true )
public class BasisDto {

    private Integer position;               // 순서 ( 1 이 핵심 )
    private Long issueId;                   // 이슈 번호
    private Integer ranking;                // 이슈 순위 ( 그 이슈가 묶인 회차에서 , T3 "이슈 1위" )
    private String title;                   // 이슈 제목
    private String summary;                 // 이슈 요약
    private String fact;                    // AI 평가 후속 글 : 후속 글 있음 , 후속 글 없음 ( 평가 전에는 비어 있음 )
    private String impact;                  // AI 평가 원인 언급 : 원인 언급 , 언급 없음 , 확인 못 함
    private String reason;                  // AI 평가 이유

//  서버3 에 피드백 부탁할 때만
    private String sectors;                 // 업종 태그 , 쉼표로 이음 ( 빈칸 가능 )
    private List<MessageDto> messages;      // 이 이슈로 묶은 글 ( 최근 글부터 5개까지 )
}
