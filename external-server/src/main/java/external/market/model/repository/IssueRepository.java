package external.market.model.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.IssueEntity;

//  이슈 저장소
@Repository
public interface IssueRepository extends JpaRepository<IssueEntity, Long> {

}
