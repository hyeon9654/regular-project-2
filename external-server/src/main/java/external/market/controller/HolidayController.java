package external.market.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.HolidayDto;
import external.market.service.HolidayService;

import lombok.RequiredArgsConstructor;

/*
    휴장일 API ( 관리 화면 T6 휴장일 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/holidays")
public class HolidayController {

    private final HolidayService holidayService;

//  GET /api/staff/market/holidays : 오늘부터 앞으로 올 휴장일
    @GetMapping ("")
    public List<HolidayDto> findUpcoming(){
        return holidayService.findUpcoming();
    }

}
