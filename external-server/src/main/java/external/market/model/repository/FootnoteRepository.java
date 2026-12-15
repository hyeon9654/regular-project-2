package external.market.model.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.FootnoteEntity;

@Repository
public interface FootnoteRepository extends JpaRepository<FootnoteEntity, Long> {

//  예측 하나의 피드백 출처 ( 글 속 번호 순서 )
//  select ... where prediction_id = ? order by no asc
    List<FootnoteEntity> findByPredictionIdOrderByNoAsc( Long predictionId );
}
