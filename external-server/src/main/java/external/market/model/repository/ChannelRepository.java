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

}
