package external.staff;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.staff.dto.LedgerViewDto;

// 거래내역 조회 : 조건 검사와 SQL 에 넘기는 값 ( DB 없이 JdbcTemplate 을 흉내 낸다 )
class StaffLedgerServiceTest {

    private JdbcTemplate jdbcTemplate;
    private StaffRole staffRole;
    private StaffLedgerService service;

    @BeforeEach
    void setUp(){
        jdbcTemplate = mock( JdbcTemplate.class );
        staffRole = mock( StaffRole.class );
        when( staffRole.requireAny() ).thenReturn( "사원" );
        when( jdbcTemplate.queryForObject( anyString() , eq( LocalDate.class ) ) ).thenReturn( LocalDate.of( 2026 , 11 , 30 ) );
        when( jdbcTemplate.queryForObject( anyString() , eq( LocalDateTime.class ) ) ).thenReturn( LocalDateTime.of( 2026 , 12 , 24 , 12 , 8 , 27 ) );
        when( jdbcTemplate.query( anyString() , any( RowMapper.class ) , any( Object[].class ) ) ).thenReturn( List.of() );
        service = new StaffLedgerService( jdbcTemplate , staffRole );
    }

    @Test
    void 조건이_없으면_사본의_마지막_거래일_하루를_찾는다(){
        LedgerViewDto view = service.find( null , null , null , null , false );
        assertEquals( "2026.11.30" , view.getFrom() );
        assertEquals( "2026.11.30" , view.getTo() );
        assertEquals( "2026.12.24 12:08:27" , view.getCopiedAt() );
        assertNull( view.getRecon() );
    }

    @Test
    void 계좌번호는_숫자만_남겨_LIKE_로_찾고_유형도_넘긴다(){
        service.find( "2026-11-26" , "2026.11.27" , "110-683" , "이체입금" , false );
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass( String.class );
        ArgumentCaptor<Object[]> params = ArgumentCaptor.forClass( Object[].class );
        verify( jdbcTemplate ).query( sql.capture() , any( RowMapper.class ) , params.capture() );
        assertTrue( sql.getValue().contains( "LIKE ?" ) );
        assertTrue( sql.getValue().contains( "l.entry_type = ?" ) );
        Object[] values = params.getValue();
        assertEquals( Timestamp.valueOf( LocalDateTime.of( 2026 , 11 , 26 , 0 , 0 ) ) , values[ 0 ] );
        assertEquals( Timestamp.valueOf( LocalDateTime.of( 2026 , 11 , 28 , 0 , 0 ) ) , values[ 1 ] );   // 끝일 다음 날 0시 전까지
        assertEquals( "%110683%" , values[ 2 ] );
        assertEquals( "이체입금" , values[ 3 ] );
    }

    @Test
    void 전체는_유형으로_거르지_않는다(){
        service.find( "2026.11.26" , null , null , "전체" , false );
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass( String.class );
        verify( jdbcTemplate ).query( sql.capture() , any( RowMapper.class ) , any( Object[].class ) );
        assertFalse( sql.getValue().contains( "entry_type = ?" ) );
        assertFalse( sql.getValue().contains( "public.incident" ) );
    }

    @Test
    void 이상탐지_필터는_사건과_연결된_원장_거래를_조회한다(){
        service.find( "2026.11.26" , null , "110" , "이체출금" , true );
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass( String.class );
        verify( jdbcTemplate ).query( sql.capture() , any( RowMapper.class ) , any( Object[].class ) );
        String statement = sql.getValue();
        assertTrue( statement.contains( "i.request_id = t.request_id" ) );
        assertTrue( statement.contains( "t.result_tx_no = l.tx_no" ) );
        assertTrue( statement.contains( "l.entry_type = ?" ) );
        assertTrue( statement.indexOf( "AND EXISTS" ) < statement.indexOf( "LIMIT" ) );
    }

    @Test
    void 틀린_조건은_DB_를_읽기_전에_400(){
        assertInvalid( () -> { service.find( "2026/11/26" , null , null , null , false ); } );       // 날짜 모양
        assertInvalid( () -> { service.find( "2026.11.27" , "2026.11.26" , null , null , false ); } ); // 거꾸로 된 기간
        assertInvalid( () -> { service.find( "2026.10.01" , "2026.11.30" , null , null , false ); } ); // 31일 넘음
        assertInvalid( () -> { service.find( null , null , "abc" , null , false ); } );               // 숫자 없는 계좌번호
        assertInvalid( () -> { service.find( null , null , null , "환전" , false ); } );              // 모르는 유형
        verify( jdbcTemplate , never() ).query( anyString() , any( RowMapper.class ) , any( Object[].class ) );
    }

    @Test
    void 직급이_없으면_403(){
        when( staffRole.requireAny() ).thenThrow( new BusinessException( CommonErrorCode.FORBIDDEN ) );
        BusinessException error = assertThrows( BusinessException.class , () -> { service.find( null , null , null , null , false ); } );
        assertEquals( CommonErrorCode.FORBIDDEN , error.getErrorCode() );
    }

    private void assertInvalid( Runnable call ){
        BusinessException error = assertThrows( BusinessException.class , call::run );
        assertEquals( CommonErrorCode.INVALID_INPUT , error.getErrorCode() );
    }
}
