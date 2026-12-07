package external.market.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.dto.RunDto;
import external.market.model.entity.RunEntity;
import external.market.model.repository.RunRepository;

import lombok.RequiredArgsConstructor;

//  작업 회차 조회 ( 관리 화면 T6 작업 기록 )
@Service
@RequiredArgsConstructor
@Transactional
public class RunService {

    private final RunRepository runRepository;

//  최근 회차 10개
    public List<RunDto> findRecent(){

    //  1. DB 에서 최근 10줄
        List<RunEntity> runEntities = runRepository.findTop10ByOrderByRunIdDesc();

    //  2. 엔티티 ==>> DTO
        List<RunDto> runDtos = runEntities.stream().map( ( entity ) -> { return RunDto.from( entity ); } ).toList();

        return runDtos;
    }

}
