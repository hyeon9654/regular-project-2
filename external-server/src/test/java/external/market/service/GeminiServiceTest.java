package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/*
    Gemini 대신 부르기 시험 ( 실제 Gemini 에 보내지 않는다 , 가짜 서버 MockRestServiceServer )
*/

class GeminiServiceTest {

    private static final String KEY = "test-gemini-key";
    private static final String BASE = "https://generativelanguage.googleapis.com/v1beta/models/";

    private MockRestServiceServer server;
    private GeminiService geminiService;

    @BeforeEach
    void setUp(){
    //  1. 가짜 서버를 끼운 RestClient
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo( builder ).build();

    //  2. 서비스 만들고 키와 모델 넣기 ( 시험에는 설정 파일이 없어서 @Value 대신 직접 )
        geminiService = new GeminiService( builder.build() );
        ReflectionTestUtils.setField( geminiService , "apiKey" , KEY );
        ReflectionTestUtils.setField( geminiService , "model" , "gemini-3.5-flash-lite" );
        ReflectionTestUtils.setField( geminiService , "embeddingModel" , "gemini-embedding-2" );
    }

    @Test
    @DisplayName ("키가 비어 있으면 키가 없는 것으로 본다")
    void hasKey(){
        assertTrue( geminiService.hasKey() );
        ReflectionTestUtils.setField( geminiService , "apiKey" , " " );
        assertFalse( geminiService.hasKey() );
    }

    @Test
    @DisplayName ("임베딩은 키를 머리글에 담고 묶기 용도 ( CLUSTERING ) , 숫자 768개로 보내서 받은 순서대로 숫자 목록을 돌려준다")
    void embed(){
        server.expect( requestTo( BASE + "gemini-embedding-2:batchEmbedContents" ) )
              .andExpect( method( HttpMethod.POST ) )
              .andExpect( header( "x-goog-api-key" , KEY ) )
              .andExpect( jsonPath( "$.requests.length()" ).value( 2 ) )
              .andExpect( jsonPath( "$.requests[0].model" ).value( "models/gemini-embedding-2" ) )
              .andExpect( jsonPath( "$.requests[0].content.parts[0].text" ).value( "금리 반등" ) )
              .andExpect( jsonPath( "$.requests[0].taskType" ).value( "CLUSTERING" ) )
              .andExpect( jsonPath( "$.requests[0].outputDimensionality" ).value( 768 ) )
              .andRespond( withSuccess( "{\"embeddings\":[{\"values\":[0.1,0.2]},{\"values\":[0.3,0.4]}]}" , MediaType.APPLICATION_JSON ) );

        List<List<Double>> vectors = geminiService.embed( List.of( "금리 반등" , "반도체 수출" ) );

        assertEquals( 2 , vectors.size() );
        assertEquals( List.of( 0.3 , 0.4 ) , vectors.get( 1 ) );
        server.verify();
    }

    @Test
    @DisplayName ("질문은 답 모양과 함께 JSON 으로만 답하라고 보내고 , candidates[0] 의 글자를 그대로 돌려준다")
    void ask(){
        server.expect( requestTo( BASE + "gemini-3.5-flash-lite:generateContent" ) )
              .andExpect( method( HttpMethod.POST ) )
              .andExpect( header( "x-goog-api-key" , KEY ) )
              .andExpect( jsonPath( "$.contents[0].parts[0].text" ).value( "이슈 제목을 지어 줘" ) )
              .andExpect( jsonPath( "$.generationConfig.responseMimeType" ).value( "application/json" ) )
              .andExpect( jsonPath( "$.generationConfig.responseSchema.type" ).value( "OBJECT" ) )
              .andRespond( withSuccess( "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"{\\\"issues\\\":[]}\"}]}}]}" , MediaType.APPLICATION_JSON ) );

        assertEquals( "{\"issues\":[]}" , geminiService.ask( "이슈 제목을 지어 줘" , Map.of( "type" , "OBJECT" ) ) );
        server.verify();
    }

    @Test
    @DisplayName ("무료 한도 초과 ( 429 ) 는 오류로 알린다 ( MarketRequestService 가 서버3 시황 에 429 로 넘긴다 )")
    void tooManyRequests(){
        server.expect( requestTo( BASE + "gemini-embedding-2:batchEmbedContents" ) ).andRespond( withStatus( HttpStatus.TOO_MANY_REQUESTS ) );

        RestClientResponseException e = assertThrows( RestClientResponseException.class , () -> geminiService.embed( List.of( "금리 반등" ) ) );
        assertEquals( 429 , e.getStatusCode().value() );
    }

}
