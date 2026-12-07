package external.market.model.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.RunEntity;

//  작업 회차 저장소
@Repository
public interface RunRepository extends JpaRepository<RunEntity, Long> {

//  최근 회차 10개 ( 번호가 큰 것 = 나중에 생긴 것부터 )
//  select ... order by run_id desc limit 10
    List<RunEntity> findTop10ByOrderByRunIdDesc();

}
