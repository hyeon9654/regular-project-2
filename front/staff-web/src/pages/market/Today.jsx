import { useEffect , useState } from "react";
import { Link } from "react-router-dom";
import { EXAMPLE , read , getClock , getDay } from "../../api/marketApi";
import useMobile from "../../hooks/useMobile";
import JobState from "../../components/market/JobState";
import { toDayName , toCollect , toMove } from "../../utils/time";
import { toEdge } from "../../utils/score";
import TodayMobile from "./TodayMobile";

// 요일 ( Date 의 getDay( ) 가 0 일요일 ~ 6 토요일 )
const days = [ "일" , "월" , "화" , "수" , "목" , "금" , "토" ];

// 방향에 쓰는 색 ( 상승 빨강 , 하락 파랑 )
const getColor = ( direction ) => {
    if( direction === "상승" ){ return "up"; }
    if( direction === "하락" ){ return "down"; }
    return "";
}

// 시장 값 칸 ( 서버1 이 보내는 ECOS 항목 , 화면 이름 , 출처 날짜 뒤에 붙일 말 ) , 화면 칸 순서대로
const items = [
    { code : "KOSPI" , name : "코스피" , after : " 종가" } ,
    { code : "KOSDAQ" , name : "코스닥" , after : " 종가" } ,
    { code : "FRGN_NET" , name : "코스피 외국인" , after : "" } ,
    { code : "USDKRW" , name : "원/달러" , after : "" } ,
    { code : "KTB3Y" , name : "국고채 3년" , after : "" }
];

// 오늘 작업 : 서버1 이 거래일마다 돌리는 작업 ( MarketScheduler 의 시각과 같다 )
//   time : 예정 시각 , job : DB 의 작업 이름 , from ~ to : 예정 시각이 이 사이인 회차를 이 줄의 결과로 본다
//   T6 다시 실행 , 30분마다 다시 확인으로 생긴 줄도 이 사이에 들어오므로 가장 최근 줄의 결과를 보여 준다
//   AI 피드백은 8시 40분 , 늦게 채점된 예측은 9시부터 30분마다 부탁해서 08:40 부터 하루 끝까지 ( 12-11 점심 11:50 · 11:55 회차는 뺌 )
//   12-22 텔레그램 수집 , 이슈 묶기는 6시부터 18시까지 10분마다 ==>> 한 줄로 , 그날 가장 최근 회차의 결과 ( every : 몇 시까지 10분마다 )
const plans = [
    { time : "06:00" , job : "텔레그램" , from : "00:00" , to : "24:00" , every : "18:00" } ,
    { time : "06:05" , job : "이슈 묶기" , from : "00:00" , to : "24:00" , every : "18:05" } ,
    { time : "08:00" , job : "ECOS" , from : "00:00" , to : "24:00" } ,
    { time : "08:00" , job : "KRX" , from : "00:00" , to : "24:00" } ,
    { time : "08:40" , job : "AI 피드백" , from : "08:40" , to : "24:00" }
];

// 작업 이름 ==>> 화면에 보일 이름 , 서버 ( ECOS , KRX 는 이름 뒤에 받으려던 거래일을 붙인다 )
const jobs = {
    "텔레그램" : { name : "텔레그램 수집" , server : "서버1" } ,
    "이슈 묶기" : { name : "이슈 묶기와 AI 요약" , server : "서버3" } ,
    "ECOS" : { name : "ECOS" , server : "서버1" } ,
    "KRX" : { name : "KRX 업종" , server : "서버1" } ,
    "AI 피드백" : { name : "AI 피드백" , server : "서버3" }
};

// 날짜 "2026-11-26" ==>> "11.26"
const toShort = ( day ) => {
    return day.substring( 5 , 7 ) + "." + day.substring( 8 , 10 );
}

// 날짜 "2026-11-27" ==>> 그 날의 Date ( 월은 0 부터 세서 1 을 뺀다 )
const toDay = ( day ) => {
    return new Date( Number( day.substring( 0 , 4 ) ) , Number( day.substring( 5 , 7 ) ) - 1 , Number( day.substring( 8 , 10 ) ) );
}

// 숫자 ==>> 천 단위 쉼표와 정한 소수 자리 ( 5223.94 ==>> "5,223.94" )
const toNumber = ( number , digits ) => {
    return number.toLocaleString( "ko-KR" , { minimumFractionDigits : digits , maximumFractionDigits : digits } );
}

// 바뀐 정도 ==>> 부호를 붙인 글자와 색 ( 올랐으면 + 와 빨강 , 내렸으면 파랑 , 반올림해서 0 이면 회색 )
const toSigned = ( number , digits ) => {
    const text = number.toFixed( digits );
    if( Number( text ) > 0 ){ return { text : "+" + text , color : "up" }; }
    if( Number( text ) < 0 ){ return { text : text , color : "down" }; }
    return { text : ( 0 ).toFixed( digits ) , color : "flat" };
}

// 쉼표로 이은 태그 "전기전자,IT 서비스" ==>> [ "전기전자" , "IT 서비스" ] ( 빈칸이면 빈 목록 , T2 와 같다 )
const toTags = ( text ) => {
    if( !text ){ return [ ]; }
    return text.split( "," ).map( ( row ) => { return row.trim( ); } ).filter( ( row ) => { return row !== ""; } );
}

// 1. 시장 값 6개 ( 서버1 이 보낸 최근 값 ==>> 화면 칸 )
const toQuotes = ( rows ) => {
    const quotes = [ ];

    // 1-1. ECOS 5개 ( 항목마다 최근 2개 , 앞이 늦은 날 )
    for( const item of items ){
        const pair = rows.filter( ( row ) => { return row.code === item.code; } );
        if( pair.length === 0 ){
            quotes.push( { name : item.name , value : "없음" , change : "" , color : "flat" , source : "ECOS" } );
            continue;
        }
        const last = Number( pair[0].value );                                 // 가장 최근 값
        const before = pair.length > 1 ? Number( pair[1].value ) : null;      // 그 앞 거래일 값 ( 없으면 null )
        const quote = { name : item.name , value : "" , change : "" , color : "flat" , source : "ECOS · " + toShort( pair[0].tradeDate ) + item.after };

        if( item.code === "KOSPI" || item.code === "KOSDAQ" ){
            // 지수 : 앞 거래일보다 몇 % 바뀌었는지
            quote.value = toNumber( last , 2 );
            if( before !== null ){
                const rate = toSigned( ( last - before ) / before * 100 , 2 );
                quote.change = rate.text + "%";
                quote.color = rate.color;
            }
        }else if( item.code === "FRGN_NET" ){
            // 외국인 순매수 ( 억 원 ) : 0 보다 크면 순매수 , 작으면 순매도
            quote.value = ( last > 0 ? "+" : "" ) + toNumber( last , 0 ) + "억 원";
            if( last > 0 ){ quote.change = "순매수"; quote.color = "up"; }
            if( last < 0 ){ quote.change = "순매도"; quote.color = "down"; }
        }else if( item.code === "USDKRW" ){
            // 원/달러 : 매매기준율 ( 바뀐 정도는 원본처럼 보이지 않는다 )
            quote.value = toNumber( last , 2 );
            quote.change = "매매기준율";
        }else{
            // 국고채 3년 ( 연 % , ECOS 가 주는 소수 셋째 자리까지 ) : 앞 거래일보다 몇 %p 바뀌었는지
            quote.value = last.toFixed( 3 ) + "%";
            if( before !== null ){
                const gap = toSigned( last - before , 3 );
                quote.change = gap.text + "%p";
                quote.color = gap.color;
            }
        }
        quotes.push( quote );
    }

    // 1-2. 업종 1위 ( 서버1 이 등락률 높은 순서로 보낸 KRX 업종 값의 맨 앞 )
    const sectors = rows.filter( ( row ) => { return row.source === "KRX"; } );
    if( sectors.length === 0 ){
        quotes.push( { name : "업종 1위" , value : "없음" , change : "" , color : "flat" , source : "한국거래소 통계정보" } );
        return quotes;
    }
    const top = sectors[0];
    const quote = { name : "업종 1위 · " + top.code.replace( "업종:" , "" ) , value : toSigned( Number( top.value ) , 2 ).text + "%" , change : "코스피 비교 전" , color : "flat" , source : "한국거래소 통계정보 · " + toShort( top.tradeDate ) };
    // 같은 날 코스피 값이 왔을 때만 코스피 등락률과 비교한다 ( ECOS 가 KRX 보다 늦게 올 수 있다 )
    const kospi = rows.filter( ( row ) => { return row.code === "KOSPI"; } );
    if( kospi.length === 2 && kospi[0].tradeDate === top.tradeDate ){
        const kospiRate = ( Number( kospi[0].value ) - Number( kospi[1].value ) ) / Number( kospi[1].value ) * 100;
        const gap = toSigned( Number( top.value ) - kospiRate , 2 );
        quote.change = "코스피보다 " + gap.text + "%p";
        quote.color = gap.color;
    }
    quotes.push( quote );
    return quotes;
}

// 2. 이슈 요약 3개 ( 서버1 이 준 가장 최근에 성공한 이슈 묶기 회차 , 휴대폰 화면도 같은 모양을 쓴다 )
//    12-22 태그 뒤에 앞 회차보다 순위 변화 ( 새 이슈 , 2 오름 , 1 내림 , - , 앞 회차가 없으면 붙이지 않는다 )
const toIssues = ( data ) => {
    return data.issues.slice( 0 , 3 ).map( ( row ) => {
        const parts = toTags( row.sectors ).concat( toTags( row.stocks ) );
        const move = toMove( row , Boolean( data.previousScheduledFor ) );
        if( move ){ parts.push( move.text ); }
        return { id : row.issueId , no : row.ranking , title : row.title , sub : parts.join( " · " ) , score : row.score };
    } );
}

// 3. 이슈 회차 이름 ( 오늘 회차면 "08:00" , 앞 날 회차면 "12.09 08:00" , 묶은 이슈가 없으면 null )
const toRound = ( data , day ) => {
    if( data.issues.length === 0 ){ return null; }
    const name = toCollect( data.scheduledFor );
    if( data.scheduledFor.substring( 0 , 10 ) === day ){ return name; }
    return toShort( data.scheduledFor.substring( 0 , 10 ) ) + " " + name;
}

// 4. 오늘이 거래일인지 ( 토요일 , 일요일 , 휴장일이 아니면 거래일 )
const isTradeDay = ( day , holidays ) => {
    const weekday = toDay( day ).getDay( );
    if( weekday === 0 || weekday === 6 ){ return false; }
    return !holidays.some( ( row ) => { return row.tradeDate === day; } );
}

// 5. 오늘 작업 줄 ( 줄마다 그 시각 사이에 생긴 가장 최근 회차의 결과 , 회차가 없으면 휴장 · 대기 · 없음 )
const toJobs = ( runs , now , tradeDay ) => {
    return plans.map( ( plan ) => {
        // runs 는 번호 큰 것부터라 처음 찾은 줄이 가장 최근 회차
        const run = runs.find( ( row ) => {
            const time = row.scheduledFor.substring( 11 , 16 );
            return row.job === plan.job && plan.from <= time && time < plan.to;
        } );
        const job = jobs[ plan.job ];
        // ECOS , KRX 는 받으려던 거래일을 이름에 넣는다 ( 회차가 아직 없으면 전날 값 )
        let name = job.name;
        if( plan.job === "ECOS" || plan.job === "KRX" ){
            name = job.name + " " + ( run && run.tradeDate ? toShort( run.tradeDate ) : "전날" ) + " 값";
        }
        // 10분마다 도는 작업은 몇 시까지인지 , 가장 최근 회차 시각을 이름에 넣는다
        if( plan.every ){
            name = job.name + " · " + plan.every + "까지 10분마다" + ( run ? " · 최근 " + run.scheduledFor.substring( 11 , 16 ) : "" );
        }
        let state = "대기";
        if( run ){ state = run.status; }
        else if( !tradeDay ){ state = "휴장"; }
        else if( now >= plan.time ){ state = "없음"; }
        return { time : plan.time , name : name , server : job.server , state : state };
    } );
}

// 6. 내 예측 ( 서버1 이 준 지금 쓰는 예측 ==>> 화면 값 , 아직 제출하지 않았으면 null )
const toMine = ( now ) => {
    if( !now || !now.predictionId ){ return null; }
    return {
        kospi : { direction : now.kospiDir , range : toEdge( now.kospiLo ) + " ~ " + toEdge( now.kospiHi ) + "%" } ,
        kosdaq : { direction : now.kosdaqDir , range : toEdge( now.kosdaqLo ) + " ~ " + toEdge( now.kosdaqHi ) + "%" } ,
        reason : now.reason ,
        basisCount : now.basis.length ,
        core : now.basis.length > 0 ? now.basis[0].title : ""
    };
}

// 7. 잠금 글 ( 오늘 9시에 잠기면 남은 분 , 다른 날이면 그 날짜 , 지났으면 잠김 )
const toLock = ( now , day , clock ) => {
    if( !now ){ return ""; }
    const lockDay = now.lockAt.substring( 0 , 10 );
    if( lockDay !== day ){ return toDayName( lockDay ) + " 09:00 잠금"; }
    const minutes = 9 * 60 - ( Number( clock.substring( 0 , 2 ) ) * 60 + Number( clock.substring( 3 , 5 ) ) );
    if( minutes <= 0 ){ return "잠김"; }
    return "09:00 잠금 · " + minutes + "분 남음";
}

// 8. 최근 점수 2개 ( 서버1 은 대상일이 늦은 것부터 준다 ==>> 앞의 2개를 이른 날부터 )
const toScores = ( predictions ) => {
    return predictions.slice( 0 , 2 ).reverse( ).map( ( row ) => {
        return { date : toDayName( row.targetDate ) , value : row.totalScore === null ? "채점 전" : Number( row.totalScore ).toFixed( 1 ) };
    } );
}

// T1 오늘 ( 휴대폰이면 T7 , 휴대폰 화면은 머리글이 없어서 로그아웃을 넘겨 준다 )
export default function Today( props ){

    const mobile = useMobile( );
    const [ data , setData ] = useState( null );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const day = getDay( );                                  // 오늘 ( 예시 상태에서는 예시 날짜 )
            const indicators = await read( "indicators" );          // 시장 값
            const issues = await read( "issues" );                  // 가장 최근에 성공한 이슈 묶기 회차
            const runs = await read( "jobs" , { date : day } );     // 오늘 회차 모두
            const holidays = await read( "holidays" );              // 오늘부터 앞으로 올 휴장일
            // 내 예측 , 최근 점수 ( 시황에 초대되지 않은 직원은 403 ==>> 비워 둔다 )
            let now = null;
            let predictions = [ ];
            try{
                now = await read( "predictionNow" );
                predictions = await read( "predictions" );
            }catch( e ){
                console.log( "내 예측 조회 실패" , e.message );
            }
            setData( { day , indicators , issues , runs , holidays , now , predictions } );
        };
        조회( );
    } , [ ] );

    if( data === null ){ return null; }

    // 화면에 보일 값 ( 휴대폰 화면도 같은 값을 받는다 )
    const now = getClock( "/market" );
    const tradeDay = isTradeDay( data.day , data.holidays );
    const view = {
        date : toShort( data.day ) + " (" + days[ toDay( data.day ).getDay( ) ] + ")" ,
        now : now ,
        quotes : toQuotes( data.indicators ) ,
        round : toRound( data.issues , data.day ) ,
        issues : toIssues( data.issues ) ,
        jobs : toJobs( data.runs , now , tradeDay ) ,
        tradeDay : tradeDay ,
        mine : toMine( data.now ) ,
        lock : toLock( data.now , data.day , now ) ,
        scores : toScores( data.predictions )
    };
    if( mobile ){ return <TodayMobile data={view} onLogout={props.onLogout}></TodayMobile>; }

    const mine = view.mine;
    // 예시 표시 : 예시 상태에서만 서버 값 옆에 붙인다 ( 내 예측 · 최근 점수는 원본처럼 붙이지 않는다 )
    const ex = EXAMPLE ? <span className="ex">예시</span> : null;

    return (
        <main className="market-main wide">
            <div className="date-line"><h1>오늘 · {view.date}</h1><span className="sub">{view.now} 기준 · 모든 값에 출처와 기준 시각 표시</span></div>

            {/* 1. 시장 값 6개 */}
            <div className="quotes">
                { view.quotes.map( ( row ) => {
                    return (
                        <div className="quote" key={row.name}>
                            <span className="name">{row.name} {ex}</span>
                            <span className="value">{row.value}</span>
                            <span className={ "change " + row.color }>{row.change}</span>
                            <span className="mini">{row.source}</span>
                        </div>
                    );
                } ) }
            </div>

            <div className="two a">
                <div className="side">
                    {/* 2. 이슈 요약 */}
                    <section className="card">
                        <div className="card-head">
                            <h2>이슈 요약{ view.round ? " · " + view.round + " 수집" : "" } {ex}</h2>
                            <Link className="go" to="/market/issues">Top 20 전체 보기</Link>
                        </div>
                        <ol className="issue-list">
                            { view.issues.length === 0 ? <li><span className="gray">묶은 이슈가 없습니다.</span></li> : null }
                            { view.issues.map( ( row ) => {
                                return (
                                    <li key={row.id}>
                                        <span className="issue-no">{row.no}</span>
                                        <span className="issue-text"><b>{row.title}</b><small>{row.sub}</small></span>
                                        <span className="issue-point">{row.score}점</span>
                                    </li>
                                );
                            } ) }
                        </ol>
                    </section>
                    {/* 3. 오늘 작업 */}
                    <section className="card pad jobs">
                        <div className="between"><h2>오늘 작업</h2><Link className="go" to="/market/admin">작업 기록</Link></div>
                        { view.jobs.map( ( row ) => {
                            return (
                                <div className="job-row" key={row.time + row.name}>
                                    <b>{row.time}</b><span>{row.name} <span className="gray">{row.server}</span></span><JobState>{row.state}</JobState>
                                </div>
                            );
                        } ) }
                        <span className="mini">수집과 채점은 서버1, 묶기와 AI 글은 서버3 · 돌 때마다 작업 기록에 한 줄씩 남음{ EXAMPLE ? " · 예시" : "" }</span>
                    </section>
                </div>
                <aside className="side">
                    {/* 4. 내 예측 */}
                    <section className="card pad mine">
                        <div className="between"><h2>내 예측</h2>{ view.lock ? <span className="lock">{view.lock}</span> : null }</div>
                        { mine === null ? <p className="gray">아직 제출한 예측이 없습니다.</p> : (
                            <dl>
                                <div><dt>코스피</dt><dd><span className={getColor( mine.kospi.direction )}>{mine.kospi.direction}</span> {mine.kospi.range}</dd></div>
                                <div><dt>코스닥</dt><dd><span className={getColor( mine.kosdaq.direction )}>{mine.kosdaq.direction}</span> {mine.kosdaq.range}</dd></div>
                                <div className="wide"><dt>근거</dt><dd>{mine.reason}</dd></div>
                                <div className="wide"><dt>근거 이슈</dt><dd>{mine.basisCount}개 · 핵심 {mine.core}</dd></div>
                            </dl>
                        ) }
                        <Link className="go-btn" to="/market/predict">{ mine === null ? "예측 쓰기" : "예측 이어서 쓰기" }</Link>
                    </section>
                    {/* 5. 최근 점수 */}
                    <section className="card pad">
                        <div className="between"><h2>최근 점수</h2><Link className="go" to="/market/review">리뷰</Link></div>
                        <div className="scores">
                            { view.scores.length === 0 ? <span className="gray">아직 예측이 없습니다.</span> : null }
                            { view.scores.map( ( row ) => {
                                return <div key={row.date}><span>{row.date}</span><b className={ row.value === "채점 전" ? "flat" : "" }>{row.value}</b></div>;
                            } ) }
                        </div>
                        <span className="mini">다음 거래일 ECOS 값으로 자동 채점, 이어서 AI 피드백{ EXAMPLE ? " · 예시" : "" }</span>
                    </section>
                </aside>
            </div>
        </main>
    );
}
