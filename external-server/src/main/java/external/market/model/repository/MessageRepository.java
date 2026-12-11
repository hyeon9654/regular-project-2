package external.market.model.repository;

import java.time.LocalDateTime;
import java.util.List;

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

//  이슈 묶기 회차 범위 안에 올라온 글 ( 서버3 시황 에 줄 글 , 올라온 순서대로 )
//  select ... where posted_at >= ? and posted_at < ? order by posted_at
    List<MessageEntity> findByPostedAtGreaterThanEqualAndPostedAtLessThanOrderByPostedAtAsc( LocalDateTime start , LocalDateTime end );

//  이 번호들의 글을 최근 것부터 ( T2 이슈의 원문 목록 , 맨 앞이 대표 글 )
//  select ... where message_id in ( ? , ? , ... ) order by posted_at desc
    List<MessageEntity> findByMessageIdInOrderByPostedAtDesc( List<Long> messageIds );

}
