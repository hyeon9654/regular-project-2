package external.market.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;

import external.ai.AiJobs;
import external.market.MarketRedis;
import external.market.model.dto.AssistantDto;
import external.market.model.dto.ChatDto;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.json.JsonMapper;

/*
    AI 도우미 ( T4 ) : 직원 질문을 서버3 시황의 AI 에이전트에 넘기고 답을 돌려준다 ( 12-14 HTTP 에서 Redis 로 옮김 )

    [1] 에이전트는 서버3 에 있다 ( LangGraph ) , 질문을 보고 도구를 골라 서버1 에 Redis 요청으로 자료를 받은 뒤 Gemini 로 답을 만든다
        도구 : 이슈 찾기 , 시장 값 보기 , 내 예측과 피드백 , 채점 규칙
    [2] 서버3 담당자 작업 큐 ( 종류 market-assistant ) 에 질문마다 새 번호로 부탁하고 , 0.5초마다 결과 칸을 본다
        서버3 이 Gemini 를 여러 번 부를 수 있어서 답을 150초까지 기다린다 ( 직원 웹은 HTTP 때처럼 답이 올 때까지 기다린다 )
    [3] 답을 받았거나 기다리기를 그만두면 Redis 에서 그 질문을 지운다 ( 아직 일꾼이 안 꺼낸 질문도 줄에서 뺀다 )
    [4] 대화는 저장하지 않는다 ( 직원 웹이 지금까지 대화를 매번 함께 보낸다 )
*/

@Service
@RequiredArgsConstructor
public class AssistantService {

//  작업 큐 종류 ( 서버3 job_worker.py 와 같아야 한다 )
    public static final String KIND = "market-assistant";

//  대화 줄 수 , 한 줄 길이 한계 ( 직원 질문은 화면에서 1000자까지 , AI 답은 더 길 수 있다 )
    private static final int LINE_MAX = 20;
    private static final int TEXT_MAX = 4000;

//  답을 기다리는 시간 , 결과 칸을 보는 간격 ( 밀리초 )
    private static final long WAIT_MILLIS = 150000;
    private static final long CHECK_MILLIS = 500;

    private final AiJobs jobs;
    private final MarketRedis marketRedis;
    private final JsonMapper jsonMapper;


//  [1] 시황 Redis 설정이 있는지
    public boolean hasJobQueue(){
        return jobs.enabled();
    }


//  [2] 질문 모양 확인 ( 1 ~ 20줄 , 줄마다 me 또는 ai 와 4000자 이하 글 , 맨 끝은 직원 질문 )
    public boolean check( AssistantDto assistantDto ){
        if( assistantDto == null || assistantDto.getMessages() == null ){ return false; }
        List<ChatDto> messages = assistantDto.getMessages();
        if( messages.isEmpty() || messages.size() > LINE_MAX ){ return false; }
        for( ChatDto chatDto : messages ){
            if( chatDto == null || ( "me".equals( chatDto.getWho() ) == false && "ai".equals( chatDto.getWho() ) == false ) ){ return false; }
            if( chatDto.getText() == null || chatDto.getText().isBlank() || chatDto.getText().length() > TEXT_MAX ){ return false; }
        }
        return "me".equals( messages.get( messages.size() - 1 ).getWho() );
    }


//  [3] 서버3 에 묻기 ( 답 , 서버3 이 실패했거나 150초 안에 답하지 않으면 null , Redis 가 꺼져 있으면 RedisException )
    public AssistantDto ask( Long userId , AssistantDto assistantDto ){

    //  1. 부탁 ( 질문마다 새 번호 , 보내는 값 { userId , messages } )
        String id = UUID.randomUUID().toString();
        AssistantDto request = AssistantDto.builder()
                .userId( userId )
                .messages( assistantDto.getMessages() )
                .build();
        if( jobs.submit( KIND , id , request ) != 1 ){ return null; }

    //  2. 0.5초마다 결과 칸 보기 ( 최대 150초 )
        try{
            long deadline = System.currentTimeMillis() + WAIT_MILLIS;
            while( System.currentTimeMillis() < deadline ){
                Map<String,String> record = jobs.read( KIND , id );
                String status = record.get( "status" );
                if( "SUCCEEDED".equals( status ) ){ return jsonMapper.readValue( record.get( "result" ) , AssistantDto.class ); }
                if( "FAILED".equals( status ) ){ return null; }
                Thread.sleep( CHECK_MILLIS );
            }
            return null;
        }catch( InterruptedException e ){
        //  서버가 꺼지는 중 ==>> 기다리기를 그만둔다
            Thread.currentThread().interrupt();
            return null;
        }finally{
        //  3. 다 쓴 질문 지우기 ( finally : 답을 받았든 , 그만뒀든 , 오류가 났든 꼭 실행 )
        //     보낸 값은 AiJobs 가 넣을 때와 같은 JsonMapper 로 바꾼 글자라 그대로 같다
            marketRedis.finish( KIND , id , jsonMapper.writeValueAsString( request ) );
        }
    }
}
