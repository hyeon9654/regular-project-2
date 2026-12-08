package external.market.model.dto;

import java.time.LocalDateTime;

import external.market.model.entity.MessageEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    텔레그램에서 읽은 글 한 개 ( DB 에 넣기 전 )
    시험 프로젝트 market-crawl 의 { channel , source_key , body , posted_at } 과 같은 모양 ( 채널은 번호로 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class MessageDto {

    private Long channelId;                 // 채널 번호
    private String sourceKey;               // 원본 글 키 : 채널주소/글번호
    private String body;                    // 본문 ( 글자만 )
    private LocalDateTime postedAt;         // 게시 시각 ( 한국 )

//  DTO ==>> 엔티티 ( 어느 회차에 모았는지 run 번호를 함께 넣는다 )
    public MessageEntity toEntity( Long runId ){
        return MessageEntity.builder()
                .channelId( channelId )
                .runId( runId )
                .sourceKey( sourceKey )
                .body( body )
                .postedAt( postedAt )
                .build();
    }

}
