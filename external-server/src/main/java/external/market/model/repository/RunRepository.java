package external.market.model.repository;

import java.time.LocalDateTime;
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

//  예정 시각이 하루 안인 회차 모두 ( T1 오늘 작업 , 번호가 큰 것 = 나중에 생긴 것부터 )
//  select ... where scheduled_for >= ? and scheduled_for < ? order by run_id desc
    List<RunEntity> findByScheduledForGreaterThanEqualAndScheduledForLessThanOrderByRunIdDesc( LocalDateTime start , LocalDateTime end );

//  이 작업의 가장 최근 회차 ( 30분마다 다시 확인할 때 본다 , 회차가 하나도 없으면 빈 Optional )
//  select ... where job = ? order by run_id desc limit 1
    Optional<RunEntity> findTopByJobOrderByRunIdDesc( String job );

//  이 작업 , 이 결과의 가장 최근 회차 ( T2 이슈 화면을 처음 열 때 : 가장 최근에 성공한 이슈 묶기 )
//  예정 시각이 늦은 것부터 , 같은 시각이면 나중에 생긴 줄부터 ( 어제 회차를 오늘 다시 실행해도 오늘 회차가 먼저 )
//  select ... where job = ? and status = ? order by scheduled_for desc , run_id desc limit 1
    Optional<RunEntity> findTopByJobAndStatusOrderByScheduledForDescRunIdDesc( String job , String status );

//  이 작업의 하루 회차들 ( 예정 시각 순서 , 같은 시각이면 나중에 생긴 줄부터 )
//  select ... where job = ? and scheduled_for >= ? and scheduled_for < ? order by scheduled_for asc , run_id desc
    List<RunEntity> findByJobAndScheduledForGreaterThanEqualAndScheduledForLessThanOrderByScheduledForAscRunIdDesc( String job , LocalDateTime start , LocalDateTime end );

}
