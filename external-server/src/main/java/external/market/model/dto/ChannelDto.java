package external.market.model.dto;

import external.market.model.entity.ChannelEntity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    텔레그램 채널 한 개 ( 관리 화면 T6 텔레그램 공개 채널 )
    켜고 끄기 { channelId , active } , 추가 { handle } 를 받을 때도 쓴다

    수집 여부를 boolean 이 아니라 Boolean 으로 둔 까닭
    스프링 부트 4 ( Jackson 3 ) 는 @AllArgsConstructor 생성자로 DTO 를 만들면서 JSON 에 없는 칸은 null 로 넘긴다
    채널 추가 { handle } 에는 active 가 없어서 , 기본형 boolean 이면 null 을 못 받아 400 이 난다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChannelDto {

    private Long channelId;                 // 채널 번호
    private String handle;                  // 공개 채널 주소
    private Boolean active;                 // 수집 여부 ( JSON 에는 "active" )

//  엔티티 ==>> DTO
    public static ChannelDto from( ChannelEntity channelEntity ){
        return ChannelDto.builder()
                .channelId( channelEntity.getChannelId() )
                .handle( channelEntity.getHandle() )
                .active( channelEntity.isActive() )
                .build();
    }

}
