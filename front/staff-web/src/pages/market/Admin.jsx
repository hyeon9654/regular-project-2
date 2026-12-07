import { useEffect , useState } from "react";
import { read , send } from "../../api/marketApi";
import { EXAMPLE , EXAMPLE_TEXT } from "../../api/client";
import JobState from "../../components/market/JobState";

// T6 관리
export default function Admin( ){

    const [ data , setData ] = useState( null );
    const [ handle , setHandle ] = useState( "" );     // 더할 채널 주소
    const [ date , setDate ] = useState( "" );         // 더할 휴장일
    const [ name , setName ] = useState( "" );         // 휴장 사유
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "admin" );
            setData( response );
        };
        조회( );
    } , [ ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 등록하고 목록 다시 받기 ( what : 하는 일 , body : 보낼 값 )
    const onSend = async ( what , body ) => {
        await send( what , body );
        if( EXAMPLE ){ setMessage( EXAMPLE_TEXT ); return; }
        const response = await read( "admin" );
        setData( response );
        setHandle( "" );
        setDate( "" );
        setName( "" );
    }
    // 채널 켜고 끄기
    const onChannel = async ( channel ) => {
        await send( "채널 수집 바꾸기" , { name : channel.name , active : !channel.active } );
        // 누른 채널만 바꿔서 새 배열로 저장
        const channels = data.channels.map( ( row ) => { return row.name === channel.name ? { ...row , active : !row.active } : row; } );
        setData( { ...data , channels } );
    }

    const rest = data.channelCount - data.channels.length;

    return (
        <main className="market-main">
            <h1>관리</h1>
            <div className="warn-line"><b>{data.warn.title}</b><span>{ message || data.warn.text }</span></div>
            <div className="two a same">
                {/* 1. 작업 기록 */}
                <section className="card">
                    <div className="card-head base"><h2>작업 기록</h2><span className="tiny">작업이 돌 때마다 한 줄씩 남음 · 검증을 통과한 값만 저장</span></div>
                    <table className="mtable work">
                        <thead><tr><th>작업</th><th>서버</th><th>예정</th><th>끝난 시각</th><th>결과</th><th></th></tr></thead>
                        <tbody>
                            { data.runs.map( ( row ) => {
                                return (
                                    <tr key={row.id}>
                                        <td>{row.job}</td><td>{row.server}</td><td>{row.plan}</td><td>{row.end}</td>
                                        <td><JobState>{row.state}</JobState></td>
                                        <td className="right">{ row.state === "자료 없음" ? <button type="button" className="small-btn" onClick={ ( ) => { onSend( "다시 실행" , { id : row.id } ); } }>다시 실행</button> : null }</td>
                                    </tr>
                                );
                            } ) }
                        </tbody>
                    </table>
                </section>
                {/* 2. 텔레그램 채널 */}
                <section className="card pad">
                    <h2>텔레그램 공개 채널 · {data.channelCount}곳</h2>
                    <div className="channels">
                        { data.channels.map( ( row ) => {
                            return (
                                <button type="button" key={row.name} role="checkbox" aria-checked={row.active} className={ row.active ? "on" : "" } onClick={ ( ) => { onChannel( row ); } }>
                                    <span className="check">{ row.active ? <i></i> : null }</span><b>{row.name}</b><small>{ row.active ? "수집" : "수집 안 함" }</small>
                                </button>
                            );
                        } ) }
                    </div>
                    { rest > 0 ? <button type="button" className="go" onClick={ ( ) => { setMessage( "예시 채널은 10곳까지입니다." ); } }>나머지 {rest}곳 더 보기</button> : null }
                    <form className="add-line bottom" onSubmit={ ( e ) => { e.preventDefault( ); onSend( "채널 추가" , { handle } ); } }>
                        <input className="fill" placeholder="공개 채널 주소" value={handle} onChange={ ( e ) => { setHandle( e.target.value ); } } />
                        <button type="submit">채널 추가</button>
                    </form>
                </section>
            </div>
            <div className="two a same">
                {/* 3. 키 등록 ( 키 값은 화면에 보여 주지 않는다 ) */}
                <section className="card pad">
                    <h2>키 등록</h2>
                    { data.keys.map( ( row ) => {
                        return <div className="key-row" key={row.name}><span>{row.name}</span><span><small>{row.state}</small><button type="button" className="small-btn" onClick={ ( ) => { onSend( "키 교체" , { name : row.name } ); } }>교체</button></span></div>;
                    } ) }
                    <p className="key-note">키는 서버1에만 두고 화면에 보여 주지 않습니다. KRX 값은 직원 화면에만 쓰고 "한국거래소 통계정보"로 출처를 표시합니다.</p>
                </section>
                {/* 4. 휴장일 */}
                <section className="card pad">
                    <h2>휴장일</h2>
                    <div>{ data.holidays.map( ( row ) => { return <div className="holiday" key={row.date}><span>{row.date}</span><span>{row.name}</span></div>; } ) }</div>
                    <form className="add-line" onSubmit={ ( e ) => { e.preventDefault( ); onSend( "휴장일 추가" , { date , name } ); } }>
                        <input className="w110" placeholder="날짜" value={date} onChange={ ( e ) => { setDate( e.target.value ); } } />
                        <input className="fill" placeholder="사유" value={name} onChange={ ( e ) => { setName( e.target.value ); } } />
                        <button type="submit">추가</button>
                    </form>
                    <span className="tiny">예측 대상일과 09:00 잠금, 전 거래일 계산에 씀 · 해마다 거래소 공지를 보고 넣음</span>
                </section>
            </div>
        </main>
    );
}
