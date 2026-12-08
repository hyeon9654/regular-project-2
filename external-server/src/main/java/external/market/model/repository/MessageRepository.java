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

}
