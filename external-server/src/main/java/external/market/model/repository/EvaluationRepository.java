package external.market.model.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.BasisId;
import external.market.model.entity.EvaluationEntity;

@Repository
public interface EvaluationRepository extends JpaRepository<EvaluationEntity, BasisId> {

//  예측 하나의 근거 이슈 평가 모두
//  select ... where prediction_id = ?
    List<EvaluationEntity> findByPredictionId( Long predictionId );
}
