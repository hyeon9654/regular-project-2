package external.staff;

import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;

/*
    직원 화면 글자 모양 ( 직원 웹 예시 값과 같은 모양으로 답해서 화면 코드는 그대로 쓴다 )
    날짜 2026.11.26 , 시각 11.26 12:31 , 반영 시각 2026.11.27 09:00:05 , 금액 4,334,500
*/
public final class StaffDay {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern( "yyyy.MM.dd" );
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern( "MM.dd HH:mm" );
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern( "yyyy.MM.dd HH:mm:ss" );
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern( "MM.dd" );

    private StaffDay(){ }                                  // 도우미라 객체를 만들 일이 없다

//  "2026.11.26" 또는 "2026-11-26" ==>> 날짜 ( 비었으면 null , 모양이 틀리면 400 )
    public static LocalDate parse( String text ){
        if( text == null || text.isBlank() ){ return null; }
        try { return LocalDate.parse( text.trim().replace( '-' , '.' ) , DAY ); }
        catch( DateTimeParseException e ){ throw new BusinessException( CommonErrorCode.INVALID_INPUT ); }
    }

    public static String day( LocalDate date ){ return date.format( DAY ); }
    public static String shortDay( LocalDate date ){ return date.format( SHORT_DAY ); }
    public static String time( LocalDateTime at ){ return at.format( TIME ); }
    public static String stamp( LocalDateTime at ){ return at == null ? "-" : at.format( STAMP ); }

//  4334500 ==>> "4,334,500" ( DecimalFormat 은 여러 스레드가 같이 쓰면 안 돼서 부를 때마다 새로 만든다 )
    public static String money( long amount ){ return new DecimalFormat( "#,##0" ).format( amount ); }
}
