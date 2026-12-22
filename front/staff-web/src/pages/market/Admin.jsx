import { useEffect , useState } from "react";
import { EXAMPLE , read , send } from "../../api/marketApi";
import { EXAMPLE_TEXT } from "../../api/client";
import JobState from "../../components/market/JobState";

// 작업 이름 : 화면에 보일 이름 , 도는 서버 , 자료 없음일 때 경고 줄 뒷말
// 서버1 은 DB 의 작업 이름 ( ECOS , 이슈 묶기 ... ) 을 그대로 보낸다
// 바깥에서 값을 받아 오는 작업은 서버1 , 표에 없는 작업은 받은 이름 그대로 서버3 으로 보여 준다
// 자료 없음 : ECOS , KRX 는 받으려던 날 값이 아직 없음 , 텔레그램은 새로 넣은 글이 없음 , 이슈 묶기는 묶을 글이 없거나 AI 가 시장과 무관하다고 다 뺌 ,
//             AI 피드백은 채점은 끝났고 피드백이 없는 예측이 없음
const jobs = {
    "ECOS" : { name : "ECOS 전날 값" , server : "서버1" , empty : "값이 아직 올라오지 않음" } ,
    "KRX" : { name : "KRX 업종 전날 값" , server : "서버1" , empty : "값이 아직 올라오지 않음" } ,
    "텔레그램" : { name : "텔레그램 수집" , server : "서버1" , empty : "새로 모은 글이 없음" } ,
    "이슈 묶기" : { name : "이슈 묶기와 AI 요약" , server : "서버3" , empty : "묶을 글이나 시장 관련 이슈가 없음" } ,
    "AI 피드백" : { name : "AI 피드백" , server : "서버3" , empty : "피드백할 예측이 없음" }
};

// 키 이름 : 화면에 보일 이름 , 등록됐을 때 글
const keyNames = {
    "ECOS" : { name : "ECOS 키" , on : "등록됨 · 서버1" } ,
    "KRX" : { name : "KRX 키 (팀 키)" , on : "등록됨 · 하루 1만 회" } ,
    "LLM" : { name : "LLM API 키" , on : "등록됨 · 서버1" }
};

// 요일 ( Date 의 getDay( ) 가 0 일요일 ~ 6 토요일 )
const days = [ "일" , "월" , "화" , "수" , "목" , "금" , "토" ];

// 서버가 보낸 시각 "2026-12-01T12:00:08" ==>> 예정 "12.01 12:00"
const toPlan = ( time ) => {
    return time.substring( 5 , 7 ) + "." + time.substring( 8 , 10 ) + " " + time.substring( 11 , 16 );
}

// 서버가 보낸 시각 "2026-12-01T12:00:08" ==>> 끝난 시각 "12:00:08"
const toEnd = ( time ) => {
    return time.substring( 11 , 19 );
}

// 채널 추가 칸에 적은 글 ==>> 채널 이름만 ( 앞의 https://t.me/ 은 칸에 고정해 두어서 , 링크를 통째로 붙여 넣어도 이름만 남긴다 )
//   https://t.me/s/abc_news  ,  t.me/abc_news  ,  @abc_news  ==>>  abc_news ( 서버1 ChannelService 와 같은 순서 )
const toHandle = ( text ) => {
    return text.replace( "https://" , "" ).replace( "http://" , "" ).replace( "t.me/s/" , "" ).replace( "t.me/" , "" ).replace( "@" , "" );
}

// 서버가 보낸 거래일 "2026-11-30" ==>> "11.30"
const toDay = ( day ) => {
    return day.substring( 5 , 7 ) + "." + day.substring( 8 , 10 );
}

// 경고 줄 글 "ECOS 12.01 12:00 · 11.30 값이 아직 올라오지 않아 30분 뒤 다시 확인" , "텔레그램 12.09 07:00 · 새로 모은 글이 없음"
// 받으려던 거래일 ( tradeDate ) 과 30분 뒤 다시 확인 ( recheck ) 은 서버1 이 ECOS , KRX 에만 붙인다
// 나머지는 작업마다 뒷말이 다르다 ( 위 jobs 의 empty , 표에 없는 작업은 값이 아직 올라오지 않음 )
const toWarn = ( row ) => {
    const day = row.tradeDate ? toDay( row.tradeDate ) + " " : "";
    const job = jobs[ row.job ] || { empty : "값이 아직 올라오지 않음" };
    const rest = row.recheck ? "값이 아직 올라오지 않아 30분 뒤 다시 확인" : job.empty;
    return row.job + " " + toPlan( row.scheduledFor ) + " · " + day + rest;
}

// 휴장일 "2026-12-25" ==>> "2026.12.25 (금)" ( 해를 넘긴 휴장일도 있어서 연도까지 보여 준다 )
const toHoliday = ( day ) => {
    // 연 , 월 , 일로 나눠 그 날의 Date 를 만든다 ( 월은 0 부터 세서 1 을 뺀다 )
    const parts = day.split( "-" );
    const date = new Date( Number( parts[0] ) , Number( parts[1] ) - 1 , Number( parts[2] ) );
    return parts[0] + "." + parts[1] + "." + parts[2] + " (" + days[ date.getDay( ) ] + ")";
}

// 자료 4개를 차례로 받아 한 묶음으로 ( 처음 열 때와 등록한 뒤에 쓴다 )
const readAll = async ( ) => {
    const runs = await read( "runs" );
    const channels = await read( "channels" );
    const keys = await read( "keys" );
    const holidays = await read( "holidays" );
    return { runs , channels , keys , holidays };
}

// 서버가 false 를 주거나 오류가 났을 때 띄울 글
const fails = {
    "다시 실행" : "다시 실행하지 못했습니다. 서버1의 ECOS와 KRX는 키가 있을 때, 텔레그램은 수집을 켰고 지금 수집 중이 아닐 때, 서버3의 이슈 묶기와 AI 피드백은 서버1에 서버3 연결 설정이 있고 서버3이 켜져 있으며 지금 하는 중이 아닐 때 다시 실행됩니다." ,
    "채널 수집 바꾸기" : "채널 수집을 바꾸지 못했습니다." ,
    "채널 추가" : "채널을 더하지 못했습니다. 비어 있거나, 영문·숫자·밑줄로 된 채널 이름이 아니거나, 이미 있는 채널입니다." ,
    "채널 삭제" : "채널을 지우지 못했습니다. 이미 글을 모은 채널은 지울 수 없으니 수집을 꺼 주세요." ,
    "휴장일 추가" : "휴장일을 더하지 못했습니다. 날짜를 고르고 사유를 넣었는지, 이미 있는 날짜인지 확인해 주세요." ,
    "휴장일 삭제" : "휴장일을 지우지 못했습니다. 이미 지워졌거나 지난 날짜입니다."
};

// 키 교체를 눌렀을 때 띄울 글 ( 키는 서버1 설정 파일에만 있다 )
const KEY_TEXT = "키는 서버1 설정 파일에서 바꿉니다. 화면에서 바꾸는 기능은 아직 없습니다.";

// T6 관리
export default function Admin( ){

    const [ data , setData ] = useState( null );      // { runs , channels , keys , holidays }
    const [ handle , setHandle ] = useState( "" );     // 더할 채널 주소
    const [ date , setDate ] = useState( "" );         // 더할 휴장일
    const [ name , setName ] = useState( "" );         // 휴장 사유
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await readAll( );
            setData( response );
        };
        조회( );
    } , [ ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 서버에 보내기 ( 서버가 true 를 주면 true , false 를 주거나 오류가 나면 글을 띄우고 false )
    const trySend = async ( what , body ) => {
        try {
            const result = await send( what , body );
            if( result === true ){ return true; }
        } catch( e ){
            console.log( what , "실패" , e.message );
        }
        setMessage( fails[ what ] );
        return false;
    }
    // 등록하고 목록 다시 받기 ( what : 하는 일 , body : 보낼 값 )
    const onSend = async ( what , body ) => {
        setMessage( "보내는 중입니다." );
        const ok = await trySend( what , body );
        if( !ok ){ return; }
        if( EXAMPLE ){ setMessage( EXAMPLE_TEXT ); return; }
        const response = await readAll( );
        setData( response );
        setHandle( "" );
        setDate( "" );
        setName( "" );
        setMessage( "" );
    }
    // 채널 켜고 끄기 ( 서버가 바꿨을 때만 화면도 바꾼다 )
    const onChannel = async ( channel ) => {
        const ok = await trySend( "채널 수집 바꾸기" , { channelId : channel.channelId , active : !channel.active } );
        if( !ok ){ return; }
        // 누른 채널만 바꿔서 새 배열로 저장
        const channels = data.channels.map( ( row ) => { return row.channelId === channel.channelId ? { ...row , active : !row.active } : row; } );
        setData( { ...data , channels } );
    }

    // 아직 남은 자료 없음 : 자료 없음이고 , 같은 작업을 그 뒤에 다시 돌린 적이 없는 회차
    // 목록은 최근 것부터라 , 이 줄보다 앞 ( index 앞쪽 ) 에 있는 줄이 더 나중 회차다
    const isMissing = ( row , index ) => {
        if( row.status !== "자료 없음" ){ return false; }
        // 12-22 텔레그램은 10분마다 다시 읽어서 , 10분 사이 새 글이 없는 자료 없음은 흔하다 ==>> 경고 줄에 세지 않는다 ( 표에는 그대로 보인다 )
        if( row.job === "텔레그램" ){ return false; }
        const newer = data.runs.slice( 0 , index ).filter( ( other ) => { return other.job === row.job; } );
        return newer.length === 0;
    }

    // 경고 줄 : 아직 남은 자료 없음 건수와 가장 최근 한 건
    const empty = data.runs.filter( ( row , index ) => { return isMissing( row , index ); } );
    const warn = empty.length > 0 ? toWarn( empty[0] ) : "";

    return (
        <main className="market-main">
            <h1>관리</h1>
            { empty.length > 0 || message ? <div className="warn-line">{ empty.length > 0 ? <b>자료 없음 {empty.length}건</b> : null }<span>{ message || warn }</span></div> : null }
            <div className="two a same">
                {/* 1. 작업 기록 */}
                <section className="card">
                    <div className="card-head base"><h2>작업 기록</h2><span className="tiny">작업이 돌 때마다 한 줄씩 남음 · 검증을 통과한 값만 저장</span></div>
                    <table className="mtable work">
                        <thead><tr><th>작업</th><th>서버</th><th>예정</th><th>끝난 시각</th><th>결과</th><th></th></tr></thead>
                        <tbody>
                            { data.runs.map( ( row , index ) => {
                                const job = jobs[ row.job ] || { name : row.job , server : "서버3" };
                                return (
                                    <tr key={row.runId}>
                                        <td>{job.name}</td><td>{job.server}</td><td>{ toPlan( row.scheduledFor ) }</td><td>{ toEnd( row.createdAt ) }</td>
                                        <td><JobState>{row.status}</JobState></td>
                                        <td className="right">{ isMissing( row , index ) ? <button type="button" className="small-btn" onClick={ ( ) => { onSend( "다시 실행" , { runId : row.runId } ); } }>다시 실행</button> : null }</td>
                                    </tr>
                                );
                            } ) }
                        </tbody>
                    </table>
                </section>
                {/* 2. 텔레그램 채널 */}
                <section className="card pad">
                    <h2>텔레그램 공개 채널 · {data.channels.length}곳</h2>
                    {/* 서버가 채널 번호 순서 ( 추가한 순서 ) 로 보내 준 그대로 1 부터 번호를 붙이고 , 많으면 이 칸 안에서 스크롤한다 */}
                    <div className="channels">
                        { data.channels.map( ( row , index ) => {
                            return (
                                <div className="channel" key={row.channelId}>
                                    <span className="no">{ index + 1 }</span>
                                    <button type="button" role="checkbox" aria-checked={row.active} className={ row.active ? "on" : "" } onClick={ ( ) => { onChannel( row ); } }>
                                        <span className="check">{ row.active ? <i></i> : null }</span><b>{row.handle}</b><small>{ row.active ? "수집" : "수집 안 함" }</small>
                                    </button>
                                    {/* 지우면 서버에서 목록을 다시 받는다 ( 이미 글을 모은 채널은 서버가 false ) */}
                                    <button type="button" className="del" aria-label={ row.handle + " 삭제" } onClick={ ( ) => { onSend( "채널 삭제" , { channelId : row.channelId } ); } }>삭제</button>
                                </div>
                            );
                        } ) }
                    </div>
                    <form className="add-line bottom" onSubmit={ ( e ) => { e.preventDefault( ); onSend( "채널 추가" , { handle } ); } }>
                        {/* 공개 채널 주소는 모두 https://t.me/ 로 시작해서 앞부분은 글자로 고정하고 , 뒤의 채널 이름만 적는다 */}
                        <label className="prefix fill">
                            <span>https://t.me/</span>
                            <input placeholder="채널 이름" aria-label="공개 채널 이름" value={handle} onChange={ ( e ) => { setHandle( toHandle( e.target.value ) ); } } />
                        </label>
                        <button type="submit">채널 추가</button>
                    </form>
                </section>
            </div>
            <div className="two a same">
                {/* 3. 키 등록 ( 서버는 등록 여부만 보내고 , 키 값은 화면에 오지 않는다 ) */}
                <section className="card pad">
                    <h2>키 등록</h2>
                    { data.keys.map( ( row ) => {
                        const key = keyNames[ row.name ] || { name : row.name , on : "등록됨" };
                        return <div className="key-row" key={row.name}><span>{key.name}</span><span><small>{ row.registered ? key.on : "등록 안 됨" }</small><button type="button" className="small-btn" onClick={ ( ) => { setMessage( KEY_TEXT ); } }>교체</button></span></div>;
                    } ) }
                    <p className="key-note">키는 서버1에만 두고 화면에 보여 주지 않습니다. KRX 값은 직원 화면에만 쓰고 "한국거래소 통계정보"로 출처를 표시합니다.</p>
                </section>
                {/* 4. 휴장일 */}
                <section className="card pad">
                    <h2>휴장일</h2>
                    <div>
                        { data.holidays.map( ( row ) => {
                            return (
                                <div className="holiday" key={row.tradeDate}>
                                    <span>{ toHoliday( row.tradeDate ) }</span><span>{row.name}</span>
                                    {/* 잘못 넣은 휴장일을 지우고 서버에서 목록을 다시 받는다 ( 지난 날짜는 서버가 false ) */}
                                    <button type="button" className="del" aria-label={ toHoliday( row.tradeDate ) + " 휴장일 삭제" } onClick={ ( ) => { onSend( "휴장일 삭제" , { tradeDate : row.tradeDate } ); } }>삭제</button>
                                </div>
                            );
                        } ) }
                    </div>
                    <form className="add-line" onSubmit={ ( e ) => { e.preventDefault( ); onSend( "휴장일 추가" , { tradeDate : date , name } ); } }>
                        {/* type="date" : 달력에서 날짜를 고른다 ( 고른 값은 "2026-12-31" 모양 글자라 서버에 그대로 보낸다 ) */}
                        {/* showPicker( ) : 칸 어디를 눌러도 달력을 연다 ( 이 기능이 없는 브라우저는 칸 오른쪽 달력 그림을 누른다 ) */}
                        <input type="date" className={ date === "" ? "day empty" : "day" } aria-label="휴장일 날짜" value={date} onChange={ ( e ) => { setDate( e.target.value ); } } onClick={ ( e ) => { if( e.target.showPicker ){ e.target.showPicker( ); } } } />
                        <input className="fill" placeholder="사유" value={name} onChange={ ( e ) => { setName( e.target.value ); } } />
                        <button type="submit">추가</button>
                    </form>
                    <span className="tiny">예측 대상일과 09:00 잠금, 전 거래일 계산에 씀 · 해마다 거래소 공지를 보고 넣음</span>
                </section>
            </div>
        </main>
    );
}
