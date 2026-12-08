package external.market.model.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.MessageEntity;

//  원문 저장소
@Repository
public interface MessageRepository extends JpaRepository<MessageEntity, Long> {

//  이 글이 이미 있는지
//  select ... where source_key = ?  ==>> 있으면 true
    boolean existsBySourceKey( String sourceKey );

//  이 채널에서 모은 글이 있는지 ( 채널 삭제 전에 본다 )
//  select ... where channel_id = ?  ==>> 있으면 true
    boolean existsByChannelId( Long channelId );

}
