package external.market.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.service.EcosService;
import external.market.service.GeminiService;
import external.market.service.KeyService;
import external.market.service.KrxService;

//  인증키 등록 여부 API 시험 ( 키가 있는지는 mock 으로 정한다 )
class KeyControllerTest {

    private final EcosService ecosService = mock( EcosService.class );
    private final KrxService krxService = mock( KrxService.class );
    private final GeminiService geminiService = mock( GeminiService.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup( new KeyController( new KeyService( ecosService , krxService , geminiService ) ) ).build();

    @Test
    @DisplayName ("키 값은 빼고 ECOS , KRX , LLM 의 등록 여부만 돌려준다")
    void findAll() throws Exception {
    //  ECOS 키와 Gemini ( LLM ) 키만 넣어 둔 상태
        when( ecosService.hasKey() ).thenReturn( true );
        when( krxService.hasKey() ).thenReturn( false );
        when( geminiService.hasKey() ).thenReturn( true );

        mockMvc.perform( get( "/api/staff/market/keys" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 3 ) )
                .andExpect( jsonPath( "$[0].name" ).value( "ECOS" ) )
                .andExpect( jsonPath( "$[0].registered" ).value( true ) )
                .andExpect( jsonPath( "$[1].name" ).value( "KRX" ) )
                .andExpect( jsonPath( "$[1].registered" ).value( false ) )
                .andExpect( jsonPath( "$[2].name" ).value( "LLM" ) )
                .andExpect( jsonPath( "$[2].registered" ).value( true ) );
    }

}
