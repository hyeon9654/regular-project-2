package external.market;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/*
    서버3 시황 ( ai-server/market ) 내부 주소 문지기

    [1] /internal/market/** 로 오는 요청마다 머리글 X-Market-Token 이 서버1 설정 market.internal.token 과 같은지 본다
        같으면 컨트롤러로 보내고 , 없거나 다르면 401 로 돌려보낸다
        ( 팀 SecurityConfig 는 이 주소를 로그인 없이 열어 두고 , 토큰 확인은 여기서 한다 )
    [2] 설정에 토큰이 비어 있으면 늘 막는다 ( 토큰을 안 넣은 팀원 컴퓨터는 이 문이 닫혀 있다 )
    [3] HandlerInterceptor : 요청이 컨트롤러에 가기 직전에 스프링이 preHandle 을 불러 준다
        true 를 돌려주면 컨트롤러로 가고 , false 면 거기서 끝난다 ( 어느 주소에 끼울지는 MarketConfig 가 정한다 )
    [4] MessageDigest.isEqual : 두 글자를 끝까지 다 비교한다
        ( equals 는 다른 글자를 만나면 바로 멈춰서 , 걸린 시간으로 앞 글자부터 하나씩 맞혀 볼 수 있다 )
*/

@Component
public class InternalToken implements HandlerInterceptor {

//  토큰을 담는 머리글 이름 ( 서버1 이 서버3 시황 을 부를 때도 같은 이름을 쓴다 )
    public static final String HEADER = "X-Market-Token";

//  서버3 시황 이 보내야 하는 토큰 ( 서버3 시황 market/.env 의 SERVER1_API_TOKEN 과 같은 값 , 없으면 빈 글자 )
    @Value ("${market.internal.token:}")
    private String token;


//  컨트롤러에 가기 전에 토큰 확인
    @Override
    public boolean preHandle( HttpServletRequest request , HttpServletResponse response , Object handler ){
        if( matches( request.getHeader( HEADER ) ) ){ return true; }
        response.setStatus( HttpServletResponse.SC_UNAUTHORIZED );     // 401
        return false;
    }


//  보낸 토큰이 설정의 토큰과 같은지
    public boolean matches( String sent ){
        if( token == null || token.isBlank() ){ return false; }
        if( sent == null ){ return false; }
        return MessageDigest.isEqual( token.getBytes( StandardCharsets.UTF_8 ) , sent.getBytes( StandardCharsets.UTF_8 ) );
    }

}
