package external.market.model.dto;

import java.time.LocalDateTime;

import external.market.model.entity.MessageEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    텔레그램 글 한 개
    [1] 수집 : 텔레그램에서 읽은 글 ( DB 에 넣기 전 , 원문 번호 없음 )
        시험 프로젝트 market-crawl 의 { channel , source_key , body , posted_at } 과 같은 모양 ( 채널은 번호로 )
    [2] 이슈 묶기 : 서버3 시황 에 줄 글 ( DB 에서 꺼낸 글 , 원문 번호 있음 )
    [3] T2 이슈 Top 20 : 이슈마다 묶은 원문 ( [2] 와 같은 모양 , 채널 주소는 sourceKey 의 / 앞 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class MessageDto {

    private Long messageId;                 // 원문 번호 ( DB 에서 꺼낸 글만 , 서버3 시황 이 이슈와 이을 때 쓴다 )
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

//  엔티티 ==>> DTO ( 서버3 시황 에 묶을 글을 줄 때 )
    public static MessageDto from( MessageEntity messageEntity ){
        return MessageDto.builder()
                .messageId( messageEntity.getMessageId() )
                .channelId( messageEntity.getChannelId() )
                .sourceKey( messageEntity.getSourceKey() )
                .body( messageEntity.getBody() )
                .postedAt( messageEntity.getPostedAt() )
                .build();
    }

}
