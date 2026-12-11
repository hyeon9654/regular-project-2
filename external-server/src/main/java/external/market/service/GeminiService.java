package external.market.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import lombok.RequiredArgsConstructor;

/*
    Gemini ( 구글 AI ) 대신 부르기 ( 파이썬 market-server/gemini_service.py 를 옮김 )

    서버4 ( 시황 , market-server ) 는 인터넷과 키가 없어서 , 서버1 이 키를 붙여 Gemini 를 부르고 답만 넘겨준다
    [1] 임베딩 : 글 ==>> 숫자 768개 ( 비슷한 글은 비슷한 숫자가 나와서 서버4 가 묶을 수 있다 )
    [2] 질문   : 질문 + 답 모양 ==>> JSON 모양 글자 ( 이슈 제목 , 요약 , 태그 )
    [3] 부르는 주소는 아래 두 개로 고정 , 모델 이름과 키는 서버1 설정 파일에 있다 ( 서버4 가 고르지 못한다 )
        https://generativelanguage.googleapis.com/v1beta/models/모델이름:batchEmbedContents
        https://generativelanguage.googleapis.com/v1beta/models/모델이름:generateContent
    [4] 키는 주소가 아니라 머리글 x-goog-api-key 에 담는다 ( KRX 의 AUTH_KEY 처럼 ) , 보낸 글과 받은 답은 로그에 남기지 않는다
    *** 무료 등급은 보낸 내용을 구글이 서비스 개선에 쓸 수 있다 ==>> 공개된 시장 자료만 보낸다 ***
    무료 한도 ( 임베딩 1분에 글 100개 ) 를 넘으면 Gemini 가 429 를 돌려준다 ==>> InternalController 가 그대로 서버4 에 알린다
*/

@Service
@RequiredArgsConstructor
public class GeminiService {

    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models/";

    private final RestClient geminiClient;              // MarketConfig 의 geminiClient ( 답을 2분까지 기다린다 )

//  설정 파일의 Gemini 키 ( 없으면 빈 글자 ==>> 부르지 않는다 )
    @Value ("${market.gemini.api-key:}")
    private String apiKey;

//  글 만들기 모델 , 임베딩 모델 ( 설정 파일에 없으면 파이썬에서 시험한 모델 )
    @Value ("${market.gemini.model:gemini-3.5-flash-lite}")
    private String model;

    @Value ("${market.gemini.embedding-model:gemini-embedding-2}")
    private String embeddingModel;


//  [1] 키가 있는지 ( 관리 화면 T6 의 LLM 키 등록 여부 , 키가 없으면 서버4 부탁에 503 )
    public boolean hasKey(){
        return apiKey != null && apiKey.isBlank() == false;
    }


//  [2] 임베딩 : 글 목록 ==>> 벡터 목록 ( 글 하나당 숫자 768개 , 보낸 순서 그대로 )
    public List<List<Double>> embed( List<String> texts ){

    //  1. 보낼 본문 : 글마다 { 모델 , 내용 , 용도 , 숫자 개수 }
    //     taskType = "CLUSTERING" : 묶기 ( 군집 ) 용도로 벡터를 만들어 달라는 뜻
        List<Map<String,Object>> requests = new ArrayList<>();
        for( String text : texts ){
            requests.add( Map.of(
                    "model" , "models/" + embeddingModel ,
                    "content" , Map.of( "parts" , List.of( Map.of( "text" , text ) ) ) ,
                    "taskType" , "CLUSTERING" ,
                    "outputDimensionality" , 768 ) );
        }

    //  2. 보내고 받기 ( 한도 초과 429 , 키 오류 400 같은 응답이면 RestClientResponseException )
        Map<String,Object> body = geminiClient.post()
                .uri( BASE_URL + embeddingModel + ":batchEmbedContents" )
                .header( "x-goog-api-key" , apiKey )
                .contentType( MediaType.APPLICATION_JSON )
                .body( Map.of( "requests" , requests ) )
                .retrieve()
                .body( Map.class );

    //  3. 답 { "embeddings" : [ { "values" : [ 0.01 , ... ] } , ... ] } ==>> 숫자 목록만 꺼내기
        List<List<Double>> vectors = new ArrayList<>();
        List<Map<String,Object>> embeddings = (List<Map<String,Object>>) body.get( "embeddings" );
        for( Map<String,Object> embedding : embeddings ){
            vectors.add( (List<Double>) embedding.get( "values" ) );
        }
        return vectors;
    }


//  [3] 질문 : 질문 + 답 모양 ==>> Gemini 답 ( JSON 모양 글자 , 깨졌는지 보고 다시 묻는 것은 서버4 가 한다 )
    public String ask( String prompt , Map<String,Object> schema ){

    //  1. 보낼 본문 ( responseMimeType = JSON 으로만 답하기 , responseSchema = 답 모양 , temperature = 낮을수록 매번 비슷하게 답함 )
        Map<String,Object> request = Map.of(
                "contents" , List.of( Map.of( "parts" , List.of( Map.of( "text" , prompt ) ) ) ) ,
                "generationConfig" , Map.of(
                        "responseMimeType" , "application/json" ,
                        "responseSchema" , schema ,
                        "temperature" , 0.2 ) );

    //  2. 보내고 받기
        Map<String,Object> body = geminiClient.post()
                .uri( BASE_URL + model + ":generateContent" )
                .header( "x-goog-api-key" , apiKey )
                .contentType( MediaType.APPLICATION_JSON )
                .body( request )
                .retrieve()
                .body( Map.class );

    //  3. 답은 candidates[0] > content > parts[0] > text 안에 "글자로 된 JSON" 으로 들어 있다
        List<Map<String,Object>> candidates = (List<Map<String,Object>>) body.get( "candidates" );
        Map<String,Object> content = (Map<String,Object>) candidates.get( 0 ).get( "content" );
        List<Map<String,Object>> parts = (List<Map<String,Object>>) content.get( "parts" );
        return (String) parts.get( 0 ).get( "text" );
    }

}
