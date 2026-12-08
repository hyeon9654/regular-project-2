package external.market.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    인증키 등록 여부 ( 관리 화면 T6 키 등록 )
    키 값은 절대 담지 않는다 ( 키는 서버1 설정 파일에만 두고 , 화면에는 있다 / 없다만 보낸다 )
    DB 표가 아니라서 엔티티와 from() 이 없다
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class KeyDto {

    private String name;                    // 키 : ECOS , KRX , LLM
    private boolean registered;             // 등록 여부 : true 등록됨 , false 없음

}
