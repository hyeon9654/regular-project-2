package external.market.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import external.market.model.dto.KeyDto;

import lombok.RequiredArgsConstructor;

/*
    인증키 등록 여부 ( 관리 화면 T6 키 등록 )

    키 값은 보내지 않고 , 서버1 설정 ( application.properties ) 에 키가 들어 있는지만 알려 준다
    DB 를 쓰지 않아서 @Transactional 이 없다
*/

@Service
@RequiredArgsConstructor
public class KeyService {

    private final EcosService ecosService;
    private final KrxService krxService;
    private final GeminiService geminiService;

//  키 3개의 등록 여부
    public List<KeyDto> findAll(){

        List<KeyDto> keyDtos = new ArrayList<>();

    //  1. ECOS 키 , KRX 키 : 설정에 값이 있으면 true
        keyDtos.add( KeyDto.builder().name( "ECOS" ).registered( ecosService.hasKey() ).build() );
        keyDtos.add( KeyDto.builder().name( "KRX" ).registered( krxService.hasKey() ).build() );

    //  2. LLM 키 : 서버1 이 서버4 ( 시황 ) 대신 Gemini 를 부를 때 쓰는 키 ( market.gemini.api-key )
        keyDtos.add( KeyDto.builder().name( "LLM" ).registered( geminiService.hasKey() ).build() );

        return keyDtos;
    }

}
