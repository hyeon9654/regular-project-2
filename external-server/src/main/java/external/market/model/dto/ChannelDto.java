package external.market.model.dto;

import external.market.model.entity.ChannelEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    텔레그램 채널 한 개 ( 관리 화면 T6 텔레그램 공개 채널 )
    boolean 칸의 getter 는 isActive() 이고 , JSON 에는 "active" 로 나간다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChannelDto {

    private Long channelId;                 // 채널 번호
    private String handle;                  // 공개 채널 주소
    private boolean active;                 // 수집 여부

//  엔티티 ==>> DTO
    public static ChannelDto from( ChannelEntity channelEntity ){
        return ChannelDto.builder()
                .channelId( channelEntity.getChannelId() )
                .handle( channelEntity.getHandle() )
                .active( channelEntity.isActive() )
                .build();
    }

}
