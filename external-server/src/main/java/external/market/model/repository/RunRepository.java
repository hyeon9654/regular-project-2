package external.market.model.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.RunEntity;

//  작업 회차 저장소
@Repository
public interface RunRepository extends JpaRepository<RunEntity, Long> {

//  최근 회차 10개 ( 번호가 큰 것 = 나중에 생긴 것부터 )
//  select ... order by run_id desc limit 10
    List<RunEntity> findTop10ByOrderByRunIdDesc();

//  이 작업의 가장 최근 회차 ( 30분마다 다시 확인할 때 본다 , 회차가 하나도 없으면 빈 Optional )
//  select ... where job = ? order by run_id desc limit 1
    Optional<RunEntity> findTopByJobOrderByRunIdDesc( String job );

}
