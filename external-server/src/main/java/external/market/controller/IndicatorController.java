package external.market.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.IndicatorDto;
import external.market.service.IndicatorService;

import lombok.RequiredArgsConstructor;

/*
    시장 값 API ( T1 · T7 오늘의 시장 값 칸 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/indicators")
public class IndicatorController {

    private final IndicatorService indicatorService;

//  GET /api/staff/market/indicators : 최근 시장 값 ( ECOS 항목마다 최근 2개 , KRX 업종 값이 가장 최근에 온 하루치 )
    @GetMapping ("")
    public List<IndicatorDto> findRecent(){
        return indicatorService.findRecent();
    }

}
