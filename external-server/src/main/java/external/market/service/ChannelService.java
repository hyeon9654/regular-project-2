package external.market.service;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.dto.ChannelDto;
import external.market.model.entity.ChannelEntity;
import external.market.model.repository.ChannelRepository;

import lombok.RequiredArgsConstructor;

/*
    텔레그램 채널 ( 관리 화면 T6 텔레그램 공개 채널 )

    [1] 채널 전체 조회
    [2] 수집 켜고 끄기
    [3] 채널 추가
*/

@Service
@RequiredArgsConstructor
@Transactional
public class ChannelService {

    private final ChannelRepository channelRepository;


//  [1] 채널 전체 ( 번호 순서 )
    public List<ChannelDto> findAll(){

    //  1. DB 에서 전체
        List<ChannelEntity> channelEntities = channelRepository.findAllByOrderByChannelIdAsc();

    //  2. 엔티티 ==>> DTO
        List<ChannelDto> channelDtos = channelEntities.stream().map( ( entity ) -> { return ChannelDto.from( entity ); } ).toList();

        return channelDtos;
    }


//  [2] 수집 켜고 끄기 ( 바꿨으면 true , 없는 채널이면 false )
    public boolean update( ChannelDto channelDto ){

    //  1. 채널 번호와 바꿀 값이 둘 다 와야 한다
        if( channelDto.getChannelId() == null || channelDto.getActive() == null ){ return false; }

    //  2. 바꿀 채널 찾기
        Optional<ChannelEntity> optional = channelRepository.findById( channelDto.getChannelId() );

    //  3. 있으면 수집 여부만 바꾼다 ( @Transactional 이라 메소드가 끝날 때 바뀐 값이 DB 에 저장된다 )
        if( optional.isPresent() ){
            ChannelEntity channelEntity = optional.get();
            channelEntity.setActive( channelDto.getActive() );
            return true;
        }
        return false;
    }


//  [3] 채널 추가 ( 더했으면 true , 비었거나 이미 있는 주소면 false )
    public boolean save( ChannelDto channelDto ){

    //  1. 앞뒤 빈칸을 뺀 주소 ( 안 보냈으면 빈 글자 )
        String handle = channelDto.getHandle() == null ? "" : channelDto.getHandle().trim();

    //  2. 비었거나 100자를 넘으면 안 된다 ( 표의 칸 길이 100 )
        if( handle.isEmpty() || handle.length() > 100 ){ return false; }

    //  3. 이미 있는 주소면 안 된다 ( 표에 unique 제약이 있다 )
        if( channelRepository.existsByHandle( handle ) ){ return false; }

    //  4. 새 채널은 수집하는 상태로 저장
        ChannelEntity channelEntity = ChannelEntity.builder().handle( handle ).active( true ).build();
        ChannelEntity savedChannelEntity = channelRepository.save( channelEntity );

        if( savedChannelEntity.getChannelId() >= 1 ){
            return true;
        }
        return false;
    }

}
