package external.staff;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import external.common.audit.Audit;
import external.common.audit.AuditTarget;
import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.staff.dto.LedgerRowDto;
import external.staff.dto.LedgerViewDto;
import lombok.RequiredArgsConstructor;

/*
    S11 거래내역 조회 ( DB1 사본 )
    [1] 기간 · 계좌번호 · 유형으로 사본 거래 찾기 ( 최근 거래부터 500줄까지 , 기간은 31일까지 )
    사원 · 팀장 모두 볼 수 있고 , 조회할 때마다 감사 로그 "거래내역 조회" 에 남는다 ( 대상 = 찾은 계좌번호 )
    사본 표 ledger 는 엔티티가 없어서 팀 이체 코드처럼 JdbcTemplate 으로 SQL 을 직접 쓴다
    ( JdbcTemplate : SQL 글과 ? 자리 값을 주면 줄마다 람다로 객체를 만들어 List 로 돌려주는 스프링 도구 )
*/
@Service
@RequiredArgsConstructor
public class StaffLedgerService {

    private static final int MAX_ROWS = 500;           // 한 번에 보여 줄 줄 수
    private static final int MAX_DAYS = 31;            // 한 번에 찾을 기간
    private static final List<String> TYPES = List.of( "입금" , "출금" , "이체입금" , "이체출금" );

    private final JdbcTemplate jdbcTemplate;
    private final StaffRole staffRole;

//  [1] 거래내역 찾기
//  from · to : "2026.11.26" ( 둘 다 없으면 사본의 마지막 거래일 하루 , 하나만 있으면 그날 하루 )
//  accountNo : 숫자 일부만 넣어도 찾는다 ( - 는 빼고 비교 ) , type : 입금 · 출금 · 이체입금 · 이체출금 ( 없으면 전체 )
    @Audit( "거래내역 조회" )
    public LedgerViewDto find( String from , String to , @AuditTarget( "계좌" ) String accountNo , String type ,
                               boolean detectedOnly ){
    //  1. 직원인지 ( 지금 직급이 없으면 403 )
        staffRole.requireAny();
    //  2. 기간 정하기
        LocalDate fromDay = StaffDay.parse( from );
        LocalDate toDay = StaffDay.parse( to );
        if( fromDay == null && toDay == null ){ fromDay = lastDay(); toDay = fromDay; }
        else if( fromDay == null ){ fromDay = toDay; }
        else if( toDay == null ){ toDay = fromDay; }
        if( fromDay.isAfter( toDay ) || ChronoUnit.DAYS.between( fromDay , toDay ) >= MAX_DAYS ){
            throw new BusinessException( CommonErrorCode.INVALID_INPUT );       // 거꾸로 된 기간 , 31일 넘는 기간
        }
    //  3. 계좌번호는 숫자만 남긴다 ( 숫자가 하나도 없으면 400 )
        String digits = null;
        if( accountNo != null && accountNo.isBlank() == false ){
            digits = accountNo.replaceAll( "[^0-9]" , "" );
            if( digits.isEmpty() || digits.length() > 20 ){ throw new BusinessException( CommonErrorCode.INVALID_INPUT ); }
        }
    //  4. 유형은 네 가지 중 하나만 ( 전체면 거르지 않음 )
        String entryType = ( type == null || type.isBlank() || "전체".equals( type ) ) ? null : type;
        if( entryType != null && TYPES.contains( entryType ) == false ){ throw new BusinessException( CommonErrorCode.INVALID_INPUT ); }
    //  5. SQL 만들기 : 고른 조건만 WHERE 에 붙인다 ( 값은 모두 ? 자리로 넘겨서 SQL 글에 섞이지 않는다 )
        StringBuilder sql = new StringBuilder( """
                SELECT l.tx_no , l.occurred_at , a.account_no , l.entry_type , l.amount , l.balance_after ,
                       l.counterparty_account_no , l.memo
                FROM ledger l JOIN account a ON a.account_id = l.account_id
                WHERE l.occurred_at >= ? AND l.occurred_at < ?
                """ );
        List<Object> params = new ArrayList<>();
        params.add( Timestamp.valueOf( fromDay.atStartOfDay() ) );                  // 시작일 0시부터
        params.add( Timestamp.valueOf( toDay.plusDays( 1 ).atStartOfDay() ) );       // 끝일 다음 날 0시 전까지
        if( digits != null ){ sql.append( " AND replace( a.account_no , '-' , '' ) LIKE ?" ); params.add( "%" + digits + "%" ); }
        if( entryType != null ){ sql.append( " AND l.entry_type = ?" ); params.add( entryType ); }
        if( detectedOnly ){
            sql.append( """
                     AND EXISTS (
                         SELECT 1 FROM public.transfer t JOIN public.incident i ON i.request_id = t.request_id
                         WHERE t.result_tx_no = l.tx_no
                     )
                    """ );
        }
        sql.append( " ORDER BY l.occurred_at DESC , l.entry_id DESC LIMIT " + MAX_ROWS );
    //  6. 줄마다 화면 모양으로 바꾸기
        List<LedgerRowDto> rows = jdbcTemplate.query( sql.toString() , ( rs , i ) -> {
            String rowType = rs.getString( "entry_type" );
            boolean in = rowType.endsWith( "입금" );                                 // 입금 · 이체입금은 + , 출금 · 이체출금은 -
            String other = rs.getString( "counterparty_account_no" );
            String memo = rs.getString( "memo" );
            return LedgerRowDto.builder()
                    .txNo( rs.getString( "tx_no" ) )
                    .time( StaffDay.time( rs.getTimestamp( "occurred_at" ).toLocalDateTime() ) )
                    .accountNo( rs.getString( "account_no" ) )
                    .type( rowType )
                    .amount( ( in ? "+" : "-" ) + StaffDay.money( rs.getLong( "amount" ) ) )
                    .balance( StaffDay.money( rs.getLong( "balance_after" ) ) )
                    .other( other == null || other.isBlank() ? "-" : other )
                    .memo( memo == null || memo.isBlank() ? "-" : memo )
                    .build();
        } , params.toArray() );
    //  7. 사본 마지막 반영 시각과 같이 돌려주기
        return LedgerViewDto.builder()
                .copiedAt( StaffDay.stamp( lastCopy() ) )
                .from( StaffDay.day( fromDay ) )
                .to( StaffDay.day( toDay ) )
                .rows( rows )
                .recon( null )
                .build();
    }

//  사본에 있는 마지막 거래일 ( 사본이 비었으면 오늘 )
    private LocalDate lastDay(){
        LocalDate day = jdbcTemplate.queryForObject( "SELECT max( occurred_at )::date FROM ledger" , LocalDate.class );
        return day == null ? LocalDate.now() : day;
    }

//  사본에 마지막으로 반영한 시각 ( 비었으면 null )
    private LocalDateTime lastCopy(){
        return jdbcTemplate.queryForObject( "SELECT max( created_at ) FROM ledger" , LocalDateTime.class );
    }
}
