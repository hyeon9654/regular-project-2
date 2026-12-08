package external.market.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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

//  POST /api/staff/market/holidays : 휴장일 추가 ( 보내는 값 { tradeDate : "2026-12-31" , name } )
//  날짜 모양이 틀리면 ( 12.31 ) 스프링이 DTO 를 못 채워서 팀 GlobalExceptionHandler 가 INVALID_INPUT 으로 돌려보낸다
    @PostMapping ("")
    public boolean save( @RequestBody HolidayDto holidayDto ){
        return holidayService.save( holidayDto );
    }

}
