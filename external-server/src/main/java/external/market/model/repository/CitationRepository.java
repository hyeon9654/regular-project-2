package external.market.model.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.CitationEntity;
import external.market.model.entity.CitationId;

//  이슈-원문 연결 저장소 ( 키가 두 칸이라 키 타입은 CitationId )
@Repository
public interface CitationRepository extends JpaRepository<CitationEntity, CitationId> {

//  이 이슈들의 원문 연결 ( T2 : 한 회차 이슈 20개의 연결을 한 번에 꺼낸다 )
//  select ... where issue_id in ( ? , ? , ... )
    List<CitationEntity> findByIssueIdIn( List<Long> issueIds );

}
