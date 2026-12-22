package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import external.market.model.entity.AnalystEntity;
import external.market.model.repository.AnalystRepository;

/*
    시황 사용자 확인 시험 ( 초대제 , DB 대신 mock )
    로그인 : 토큰을 흉내 내서 SecurityContextHolder 에 넣는다
        Jwt.withTokenValue( ... ) : 시험용 토큰 값 , subject 가 직원 ( 고객 ) 번호 , role 이 STAFF ( CUSTOMER )
*/

class AnalystServiceTest {

    private final AnalystRepository analystRepository = mock( AnalystRepository.class );
    private final AnalystService analystService = new AnalystService( analystRepository );

//  로그인 넣기 ( 번호 , 역할 )
    private void login( String subject , String role ){
        Jwt jwt = Jwt.withTokenValue( "test" ).header( "alg" , "none" ).subject( subject ).claim( "role" , role ).build();
        SecurityContextHolder.getContext().setAuthentication( new JwtAuthenticationToken( jwt ) );
    }

//  시황 사용자 한 줄
    private Optional<AnalystEntity> analyst( Long userId , String employeeNo , String role ){
        return Optional.of( AnalystEntity.builder().userId( userId ).employeeNo( employeeNo ).role( role ).build() );
    }

//  시험이 끝나면 로그인을 지운다 ( 다른 시험에 남지 않게 )
    @AfterEach
    void tearDown(){
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName ("관리자로 초대된 직원 : 사용자 번호와 관리자 true")
    void admin(){
        login( "1" , "STAFF" );
        when( analystRepository.findByEmployeeId( 1L ) ).thenReturn( analyst( 1L , "TEST-001" , "관리자" ) );
        assertEquals( 1L , analystService.findUserId() );
        assertTrue( analystService.isAdmin() );
    }

    @Test
    @DisplayName ("사용자로 초대된 직원 : 사용자 번호는 있고 관리자는 false")
    void user(){
        login( "3" , "STAFF" );
        when( analystRepository.findByEmployeeId( 3L ) ).thenReturn( analyst( 2L , "TEST-003" , "사용자" ) );
        assertEquals( 2L , analystService.findUserId() );
        assertFalse( analystService.isAdmin() );
    //  12-22 나의 시황 정보 ( 직원 웹 시황 터미널 버튼 )
        assertEquals( 2L , analystService.findMe().getUserId() );
        assertEquals( "사용자" , analystService.findMe().getRole() );
    }

    @Test
    @DisplayName ("초대되지 않은 직원 : 사용자 번호 null , 관리자 false")
    void notInvited(){
        login( "2" , "STAFF" );
        when( analystRepository.findByEmployeeId( 2L ) ).thenReturn( Optional.empty() );
        assertNull( analystService.findUserId() );
        assertFalse( analystService.isAdmin() );
        assertNull( analystService.findMe() );
    }

    @Test
    @DisplayName ("로그인이 없거나 고객 토큰이면 DB 를 보지 않고 null , false ( 고객 번호를 직원 번호로 잘못 찾지 않는다 )")
    void notStaff(){
        assertNull( analystService.findUserId() );
        assertFalse( analystService.isAdmin() );

        login( "1" , "CUSTOMER" );
        assertNull( analystService.findUserId() );
        assertFalse( analystService.isAdmin() );

        verifyNoInteractions( analystRepository );
    }

}
