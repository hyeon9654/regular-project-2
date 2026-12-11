package external.market.model.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.BasisEntity;
import external.market.model.entity.BasisId;

@Repository
public interface BasisRepository extends JpaRepository<BasisEntity, BasisId> {

//  예측 하나의 근거 이슈 ( 순서대로 )
//  select ... where prediction_id = ? order by position asc
    List<BasisEntity> findByPredictionIdOrderByPositionAsc( Long predictionId );

//  예측 하나의 근거 이슈 모두 지우기 ( 다시 제출하면 지우고 새로 넣는다 )
//  delete from market.basis where prediction_id = ?
    void deleteByPredictionId( Long predictionId );
}
