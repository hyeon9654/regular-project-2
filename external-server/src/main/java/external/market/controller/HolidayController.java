package external.market.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.HolidayDto;
import external.market.service.AnalystService;
import external.market.service.HolidayService;

import lombok.RequiredArgsConstructor;

/*
    휴장일 API ( 관리 화면 T6 휴장일 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
    그중 보기는 시황에 초대된 직원만 , 추가 · 삭제는 시황 관리자만 ( 아니면 403 )
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/holidays")
public class HolidayController {

    private final HolidayService holidayService;
    private final AnalystService analystService;

//  GET /api/staff/market/holidays : 오늘부터 앞으로 올 휴장일
    @GetMapping ("")
    public ResponseEntity<List<HolidayDto>> findUpcoming(){
        if( analystService.findUserId() == null ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( holidayService.findUpcoming() );
    }

//  POST /api/staff/market/holidays : 휴장일 추가 ( 보내는 값 { tradeDate : "2026-12-31" , name } , 관리자만 )
//  날짜 모양이 틀리면 ( 12.31 ) 스프링이 DTO 를 못 채워서 팀 GlobalExceptionHandler 가 INVALID_INPUT 으로 돌려보낸다
    @PostMapping ("")
    public ResponseEntity<Boolean> save( @RequestBody HolidayDto holidayDto ){
        if( analystService.isAdmin() == false ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( holidayService.save( holidayDto ) );
    }

//  DELETE /api/staff/market/holidays?tradeDate=2027-01-01 : 휴장일 삭제 ( 지난 날짜나 없는 휴장일이면 false , 관리자만 )
//  @DateTimeFormat( iso = ISO.DATE ) : 주소 ? 뒤의 글자 "2027-01-01" 을 LocalDate 로 바꿀 모양을 정한다
//  모양이 틀리거나 ( 12.31 ) 날짜가 없으면 팀 GlobalExceptionHandler 가 INVALID_INPUT ( 400 ) 으로 돌려보낸다
    @DeleteMapping ("")
    public ResponseEntity<Boolean> delete( @RequestParam @DateTimeFormat( iso = DateTimeFormat.ISO.DATE ) LocalDate tradeDate ){
        if( analystService.isAdmin() == false ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( holidayService.delete( tradeDate ) );
    }

}
