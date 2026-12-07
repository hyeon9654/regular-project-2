package external.market.model.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.RunEntity;

//  작업 회차 저장소
@Repository
public interface RunRepository extends JpaRepository<RunEntity, Long> {

}
