package external.market.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.PredictionDto;
import external.market.service.AnalystService;
import external.market.service.PredictionService;
import lombok.RequiredArgsConstructor;

/*
    예측 API ( T3 · T8 예측 작성 , T1 · T7 내 예측과 최근 점수 , T5 채점 · AI 피드백 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
    그중 시황에 초대되지 않은 직원 ( market.analyst 에 사번이 없음 ) 은 403 으로 돌려보낸다
    ResponseEntity : 답 본문과 함께 HTTP 상태 ( 200 , 403 ... ) 를 정해서 돌려줄 때 쓴다
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/predictions")
public class PredictionController {

    private final PredictionService predictionService;
    private final AnalystService analystService;

//  GET /api/staff/market/predictions/now : 지금 쓰는 예측 ( 대상일 , 잠기는 시각 , 제출했으면 그 값 )
    @GetMapping ("/now")
    public ResponseEntity<PredictionDto> findNow(){
        Long userId = analystService.findUserId();
        if( userId == null ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( predictionService.findNow( userId ) );
    }

//  POST /api/staff/market/predictions : 제출 ( 보내는 값 { targetDate , kospiDir , kospiLo , kospiHi , kosdaqDir , kosdaqLo , kosdaqHi , reason , issueIds } )
//  대상일 9시 전까지는 다시 제출하면 고친다 , 저장했으면 true , 잠겼거나 값이 틀리면 false
    @PostMapping ("")
    public ResponseEntity<Boolean> submit( @RequestBody PredictionDto predictionDto ){
        Long userId = analystService.findUserId();
        if( userId == null ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( predictionService.submit( userId , predictionDto ) );
    }

//  GET /api/staff/market/predictions : 내 최근 예측 5개 ( 대상일이 늦은 것부터 , 채점 · AI 피드백 포함 )
    @GetMapping ("")
    public ResponseEntity<List<PredictionDto>> findRecent(){
        Long userId = analystService.findUserId();
        if( userId == null ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( predictionService.findRecent( userId ) );
    }
}
