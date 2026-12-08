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

//  키 3개의 등록 여부
    public List<KeyDto> findAll(){

        List<KeyDto> keyDtos = new ArrayList<>();

    //  1. ECOS 키 , KRX 키 : 설정에 값이 있으면 true
        keyDtos.add( KeyDto.builder().name( "ECOS" ).registered( ecosService.hasKey() ).build() );
        keyDtos.add( KeyDto.builder().name( "KRX" ).registered( krxService.hasKey() ).build() );

    //  2. LLM 키 : 아직 서버1 에 자리가 없다 ( AI 작업을 서버1 에서 부르게 될 때 채운다 )
        keyDtos.add( KeyDto.builder().name( "LLM" ).registered( false ).build() );

        return keyDtos;
    }

}
