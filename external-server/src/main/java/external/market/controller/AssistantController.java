package external.market.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.AssistantDto;
import external.market.service.AssistantService;
import external.market.service.PredictionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    AI 도우미 API ( T4 )
    시황에 초대되지 않은 직원 403 , 질문 모양이 틀리면 400 , 시황 Redis 설정이 없으면 503 , 서버3 이 답하지 못하거나 Redis 가 꺼져 있으면 502
*/

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/assistant")
public class AssistantController {

    private final AssistantService assistantService;
    private final PredictionService predictionService;

//  POST /api/staff/market/assistant : 질문 ( 보내는 값 { messages : [ { who , text } ... ] } ) ==>> 답 { text , tools }
    @PostMapping ("")
    public ResponseEntity<AssistantDto> ask( @RequestBody AssistantDto assistantDto ){

    //  1. 누구 , 질문 모양 , 시황 Redis 설정
        Long userId = predictionService.findUserId();
        if( userId == null ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        if( assistantService.check( assistantDto ) == false ){ return ResponseEntity.badRequest().build(); }
        if( assistantService.hasJobQueue() == false ){ return ResponseEntity.status( HttpStatus.SERVICE_UNAVAILABLE ).build(); }

    //  2. 서버3 에 묻기 ( 질문 글이 로그에 섞이지 않게 오류 종류만 남긴다 , RuntimeException : Redis 연결 오류 , 답 모양이 깨짐 )
        try{
            AssistantDto answer = assistantService.ask( userId , assistantDto );
            if( answer == null || answer.getText() == null ){ return ResponseEntity.status( HttpStatus.BAD_GATEWAY ).build(); }
            return ResponseEntity.ok( answer );
        }catch( RuntimeException e ){
            log.warn( "AI 도우미 실패 {}" , e.getClass().getSimpleName() );
            return ResponseEntity.status( HttpStatus.BAD_GATEWAY ).build();
        }
    }
}
