package external.market.model.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.IssueEntity;

//  이슈 저장소
@Repository
public interface IssueRepository extends JpaRepository<IssueEntity, Long> {

//  이 회차의 이슈를 순위 순서대로 ( T2 이슈 Top 20 )
//  select ... where run_id = ? order by ranking asc
    List<IssueEntity> findByRunIdOrderByRankingAsc( Long runId );

}
