package external.market.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.IssueRunDto;
import external.market.service.AnalystService;
import external.market.service.IssueService;

import lombok.RequiredArgsConstructor;

/*
    이슈 API ( 이슈 Top 20 화면 T2 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
    그중 시황에 초대되지 않은 직원 ( market.analyst 에 사번이 없음 ) 은 403 으로 돌려보낸다
    이슈는 서버3 시황 ( ai-server/market ) 이 묶어서 서버1 에 저장한 것 ( 저장은 MarketJobResults , 여기는 읽기만 )
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/issues")
public class IssueController {

    private final IssueService issueService;
    private final AnalystService analystService;

//  GET /api/staff/market/issues          : 가장 최근에 성공한 이슈 묶기 회차
//  GET /api/staff/market/issues?runId=6  : 고른 회차 ( 화면 위 회차 버튼 )
//  required = false : runId 없이 불러도 된다 ( 그러면 runId 는 null )
    @GetMapping ("")
    public ResponseEntity<IssueRunDto> findRound( @RequestParam( required = false ) Long runId ){
        if( analystService.findUserId() == null ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( issueService.findRound( runId ) );
    }

}
