package external.market.model.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.ScoreEntity;

@Repository
public interface ScoreRepository extends JpaRepository<ScoreEntity, Long> {

//  예측 하나의 채점 4줄 ( 넣은 순서 : 코스피 방향 , 코스피 범위 , 코스닥 방향 , 코스닥 범위 )
//  select ... where prediction_id = ? order by score_id asc
    List<ScoreEntity> findByPredictionIdOrderByScoreIdAsc( Long predictionId );
}
