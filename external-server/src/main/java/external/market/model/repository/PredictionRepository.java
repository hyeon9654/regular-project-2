package external.market.model.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.PredictionEntity;

@Repository
public interface PredictionRepository extends JpaRepository<PredictionEntity, Long> {

//  이 사용자의 이 대상일 예측 ( 하루에 한 줄 )
//  select ... where user_id = ? and target_date = ?
    Optional<PredictionEntity> findByUserIdAndTargetDate( Long userId , LocalDate targetDate );

//  이 사용자의 최근 예측 5개 ( 대상일이 늦은 것부터 , T1 최근 점수 · T5 채점 · AI 피드백 )
//  select ... where user_id = ? order by target_date desc limit 5
    List<PredictionEntity> findTop5ByUserIdOrderByTargetDateDesc( Long userId );

//  아직 채점하지 않은 예측 ( 대상일이 이른 것부터 )
//  select ... where total_score is null order by target_date asc
    List<PredictionEntity> findByTotalScoreIsNullOrderByTargetDateAsc();

//  채점은 끝났고 AI 피드백이 아직 없는 예측 ( 대상일이 이른 것부터 )
//  select ... where total_score is not null and feedback is null order by target_date asc
    List<PredictionEntity> findByTotalScoreIsNotNullAndFeedbackIsNullOrderByTargetDateAsc();
}
