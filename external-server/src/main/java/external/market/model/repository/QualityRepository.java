package external.market.model.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import external.market.model.entity.QualityEntity;

@Repository
public interface QualityRepository extends JpaRepository<QualityEntity, Long> {
}
