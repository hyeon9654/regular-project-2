package external.market.model.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.ChannelEntity;

//  텔레그램 채널 저장소
@Repository
public interface ChannelRepository extends JpaRepository<ChannelEntity, Long> {

//  채널 전체를 번호 순서대로 ( 넣은 순서 )
//  select ... order by channel_id asc
    List<ChannelEntity> findAllByOrderByChannelIdAsc();

//  이 주소의 채널이 이미 있는지
//  select ... where handle = ?  ==>> 있으면 true
    boolean existsByHandle( String handle );

//  이 주소들 가운데 하나라도 있는지 ( 기본 채널을 이미 넣었는지 볼 때 )
//  select ... where handle in ( ? , ? , ... )  ==>> 하나라도 있으면 true
    boolean existsByHandleIn( List<String> handles );

//  수집하는 채널만 번호 순서대로 ( 텔레그램 수집이 읽을 채널 )
//  select ... where active = true order by channel_id asc
    List<ChannelEntity> findByActiveTrueOrderByChannelIdAsc();

}
