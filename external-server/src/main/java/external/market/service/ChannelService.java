package external.market.service;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.dto.ChannelDto;
import external.market.model.entity.ChannelEntity;
import external.market.model.repository.ChannelRepository;
import external.market.model.repository.MessageRepository;

import lombok.RequiredArgsConstructor;

/*
    텔레그램 채널 ( 관리 화면 T6 텔레그램 공개 채널 )

    [1] 채널 전체 조회
    [2] 수집 켜고 끄기
    [3] 채널 추가
    [4] 채널 삭제
    [5] 기본 채널 넣기 ( 서버1 을 켤 때 ChannelDefaults 가 부른다 )
*/

@Service
@RequiredArgsConstructor
@Transactional
public class ChannelService {

    private final ChannelRepository channelRepository;
    private final MessageRepository messageRepository;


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


//  [3] 채널 추가 ( 더했으면 true , 비었거나 , 주소 모양이 틀렸거나 , 이미 있는 주소면 false )
    public boolean save( ChannelDto channelDto ){

    //  1. 앞뒤 빈칸을 뺀 주소 ( 안 보냈으면 빈 글자 )
        String handle = channelDto.getHandle() == null ? "" : channelDto.getHandle().trim();

    //  2. 링크나 @ 를 붙여 넣어도 채널주소만 남긴다 ( 텔레그램 수집이 https://t.me/s/ 뒤에 붙여 읽는다 )
    //     https://t.me/s/abc_news  ,  t.me/abc_news  ,  @abc_news  ==>>  abc_news
        handle = handle.replace( "https://" , "" ).replace( "http://" , "" );
        handle = handle.replace( "t.me/s/" , "" ).replace( "t.me/" , "" ).replace( "@" , "" );
        if( handle.endsWith( "/" ) ){ handle = handle.substring( 0 , handle.length() - 1 ); }

    //  3. 비었거나 100자를 넘으면 안 된다 ( 표의 칸 길이 100 )
        if( handle.isEmpty() || handle.length() > 100 ){ return false; }

    //  4. 영문 , 숫자 , 밑줄 ( _ ) 만 된다 ( 텔레그램 공개 채널 주소 규칙 )
    //     matches( "[A-Za-z0-9_]+" ) : 처음부터 끝까지 이 글자들로만 되어 있으면 true
        if( handle.matches( "[A-Za-z0-9_]+" ) == false ){ return false; }

    //  5. 이미 있는 주소면 안 된다 ( 표에 unique 제약이 있다 )
        if( channelRepository.existsByHandle( handle ) ){ return false; }

    //  6. 새 채널은 수집하는 상태로 저장
        ChannelEntity channelEntity = ChannelEntity.builder().handle( handle ).active( true ).build();
        ChannelEntity savedChannelEntity = channelRepository.save( channelEntity );

        if( savedChannelEntity.getChannelId() >= 1 ){
            return true;
        }
        return false;
    }


//  [4] 채널 삭제 ( 지웠으면 true , 없는 채널이거나 이 채널에서 모은 글이 있으면 false )
    public boolean delete( Long channelId ){

    //  1. 채널 번호가 와야 한다
        if( channelId == null ){ return false; }

    //  2. 없는 채널이면 지울 것이 없다
        if( channelRepository.existsById( channelId ) == false ){ return false; }

    //  3. 이 채널에서 모은 글이 있으면 지우지 않는다
    //     message 표가 채널 번호를 가리켜서 ( fk_message_channel_id ) DB 도 지우기를 막는다 ==>> 이런 채널은 수집만 끈다
        if( messageRepository.existsByChannelId( channelId ) ){ return false; }

    //  4. 지우기 ( delete from market.channel where channel_id = ? )
        channelRepository.deleteById( channelId );
        return true;
    }


//  [5] 기본 채널 넣기 ( 기본 채널이 표에 한 곳도 없을 때만 , 넣은 곳 수를 돌려준다 )
//      한 곳이라도 있으면 이미 넣은 것으로 보고 넣지 않는다 ==>> 관리 화면에서 지운 기본 채널이 서버를 다시 켤 때 되살아나지 않는다
//      직원이 따로 더한 채널은 상관없다 ( 기본 채널을 넣기 전에 시험으로 더한 채널이 있어도 기본 채널은 들어간다 )
    public int saveDefaults( List<String> handles ){

    //  1. 기본 채널이 하나라도 있으면 넣지 않는다 ( select ... where handle in ( 기본 채널들 ) )
        if( channelRepository.existsByHandleIn( handles ) ){ return 0; }

    //  2. 한 곳씩 [3] 채널 추가와 같은 검사를 거쳐 저장 ( 모양이 틀렸거나 겹친 주소는 건너뛴다 )
        int count = 0;
        for( String handle : handles ){
            boolean saved = save( ChannelDto.builder().handle( handle ).build() );
            if( saved ){ count = count + 1; }
        }
        return count;
    }

}
