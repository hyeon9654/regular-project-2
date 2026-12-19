package external.market.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.RunDto;
import external.market.service.AnalystService;
import external.market.service.RunService;

import lombok.RequiredArgsConstructor;

/*
    작업 회차 API ( 관리 화면 T6 작업 기록 , T1 오늘 작업 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
    그중 보기는 시황에 초대된 직원만 , 다시 실행은 시황 관리자만 ( 아니면 403 )
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/runs")
public class RunController {

    private final RunService runService;
    private final AnalystService analystService;

//  GET /api/staff/market/runs : 최근 회차 10개 ( T6 작업 기록 )
//  GET /api/staff/market/runs?date=2026-12-11 : 예정 시각이 그날인 회차 모두 ( T1 오늘 작업 )
//  required = false : 주소에 date 가 없어도 된다 ( 없으면 null )
//  @DateTimeFormat( iso = ISO.DATE ) : "2026-12-11" 을 LocalDate 로 바꾼다 ( 모양이 틀리면 팀 GlobalExceptionHandler 가 400 )
    @GetMapping ("")
    public ResponseEntity<List<RunDto>> findRecent( @RequestParam( required = false ) @DateTimeFormat( iso = DateTimeFormat.ISO.DATE ) LocalDate date ){
        if( analystService.findUserId() == null ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        if( date == null ){
            return ResponseEntity.ok( runService.findRecent() );
        }
        return ResponseEntity.ok( runService.findDay( date ) );
    }

//  POST /api/staff/market/runs : 다시 실행 ( 보내는 값 { runId } , 새 회차가 한 줄 생긴다 , 관리자만 )
    @PostMapping ("")
    public ResponseEntity<Boolean> retry( @RequestBody RunDto runDto ){
        if( analystService.isAdmin() == false ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( runService.retry( runDto.getRunId() ) );
    }

}
