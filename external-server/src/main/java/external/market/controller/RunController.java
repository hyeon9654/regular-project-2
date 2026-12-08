package external.market.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.RunDto;
import external.market.service.RunService;

import lombok.RequiredArgsConstructor;

/*
    작업 회차 API ( 관리 화면 T6 작업 기록 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/runs")
public class RunController {

    private final RunService runService;

//  GET /api/staff/market/runs : 최근 회차 10개
    @GetMapping ("")
    public List<RunDto> findRecent(){
        return runService.findRecent();
    }

//  POST /api/staff/market/runs : 다시 실행 ( 보내는 값 { runId } , 새 회차가 한 줄 생긴다 )
    @PostMapping ("")
    public boolean retry( @RequestBody RunDto runDto ){
        return runService.retry( runDto.getRunId() );
    }

}
