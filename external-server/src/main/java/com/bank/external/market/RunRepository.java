package com.bank.external.market;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

//  작업 회차 저장소
@Repository
public interface RunRepository extends JpaRepository<RunEntity, Long> {

}
