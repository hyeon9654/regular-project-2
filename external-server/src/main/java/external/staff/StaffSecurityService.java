package external.staff;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import external.common.audit.Audit;
import external.staff.dto.AccessRowDto;
import external.staff.dto.AuditRowDto;
import external.staff.dto.SecurityViewDto;
import lombok.RequiredArgsConstructor;

/*
    S12 접속 기록 · 감사 로그 ( 팀장 )
    [1] 하루치 감사 로그를 읽어 접속 기록 ( 로그인 · 로그아웃 ) 과 감사 로그로 나눠 준다
    팀장만 볼 수 있고 , 본 것도 감사 로그 "접속 기록 보기" 에 남는다
    직원 이름을 같이 보여 주려고 audit 와 employee 를 SQL 로 이어 읽는다 ( JdbcTemplate )
*/
@Service
@RequiredArgsConstructor
public class StaffSecurityService {

    private static final int MAX_ROWS = 100;            // 감사 로그 줄 수
    public static final String LOGIN = "로그인";         // 직원 로그인 줄의 행위 이름 ( StaffAccessLog 가 남긴다 )
    public static final String LOGOUT = "로그아웃";

    private final JdbcTemplate jdbcTemplate;
    private final StaffRole staffRole;

//  한 줄을 읽어 둔 모양 ( 화면 줄 두 가지로 나누기 전 )
    private record Row( Timestamp at , String action , boolean success , String targetType , String targetKey ,
                        String errorCode , Long memberId , String name ){ }

//  [1] 하루치 접속 기록 · 감사 로그 ( date : "2026.11.26" , 없으면 감사 로그가 있는 마지막 날 )
    @Audit( "접속 기록 보기" )
    public SecurityViewDto find( String date ){
    //  1. 팀장인지 ( 아니면 403 )
        staffRole.requireLeader();
    //  2. 보여 줄 날
        LocalDate day = StaffDay.parse( date );
        if( day == null ){ day = lastDay(); }
    //  3. 그날 감사 로그 ( 최근 것부터 , 접속 기록을 넉넉히 보려고 500줄까지 읽는다 )
        List<Row> rows = jdbcTemplate.query( """
                SELECT a.created_at , a.action , a.success , a.target_type , a.target_key , a.error_code , a.member_id , e.name
                FROM audit a LEFT JOIN employee e ON e.employee_id = a.employee_id
                WHERE a.created_at >= ? AND a.created_at < ?
                ORDER BY a.created_at DESC , a.log_id DESC
                LIMIT 500
                """ , ( rs , i ) -> {
            return new Row( rs.getTimestamp( "created_at" ) , rs.getString( "action" ) , rs.getBoolean( "success" ) ,
                    rs.getString( "target_type" ) , rs.getString( "target_key" ) , rs.getString( "error_code" ) ,
                    rs.getObject( "member_id" , Long.class ) , rs.getString( "name" ) );
        } , Timestamp.valueOf( day.atStartOfDay() ) , Timestamp.valueOf( day.plusDays( 1 ).atStartOfDay() ) );
    //  4. 접속 기록 : 로그인 성공 = 접속 , 로그인 실패 = 실패 , 로그아웃 = 종료
        List<AccessRowDto> access = rows.stream()
                .filter( ( row ) -> { return LOGIN.equals( row.action() ) || LOGOUT.equals( row.action() ); } )
                .map( ( row ) -> {
                    String type = LOGOUT.equals( row.action() ) ? "종료" : ( row.success() ? "접속" : "실패" );
                    String pc = "PC".equals( row.targetType() ) && row.targetKey() != null ? row.targetKey() : "미등록 PC";
                    return AccessRowDto.builder().time( StaffDay.time( row.at().toLocalDateTime() ) ).who( who( row ) ).pc( pc ).type( type ).build();
                } ).toList();
    //  5. 감사 로그 : 그날 줄 전부 ( 최근 것부터 100줄 )
        List<AuditRowDto> audits = rows.stream().limit( MAX_ROWS )
                .map( ( row ) -> {
                    return AuditRowDto.builder()
                            .time( StaffDay.time( row.at().toLocalDateTime() ) )
                            .who( who( row ) )
                            .action( row.action() )
                            .target( row.targetKey() == null || row.targetKey().isBlank() ? "-" : row.targetKey() )
                            .error( row.success() ? "" : ( row.errorCode() == null ? "" : row.errorCode() ) )
                            .build();
                } ).toList();
        return SecurityViewDto.builder().accessDate( StaffDay.shortDay( day ) ).access( access ).audits( audits ).build();
    }

//  누가 : 직원 이름 , 고객이 한 일이면 회원 , 둘 다 없으면 -
    private String who( Row row ){
        if( row.name() != null ){ return row.name(); }
        if( row.memberId() != null ){ return "회원"; }
        return "-";
    }

//  감사 로그가 있는 마지막 날 ( 없으면 오늘 )
    private LocalDate lastDay(){
        LocalDate day = jdbcTemplate.queryForObject( "SELECT max( created_at )::date FROM audit" , LocalDate.class );
        return day == null ? LocalDate.now() : day;
    }
}
