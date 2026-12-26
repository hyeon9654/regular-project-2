import { useEffect , useState } from "react";
import { findPc , findPcs , fromServer , read , stopPc } from "../../api/staffApi";
import { errorText , EXAMPLE_TEXT , SERVER_LOGIN } from "../../api/client";
import Tag from "../../components/Tag";
import PcMake from "../../components/staff/PcMake";
import { toFullStamp } from "../../utils/time";

// S12 등록 PC · 접속 기록 ( 팀장 ) , PC 목록 · 해지는 서버1 , 접속 기록 · 감사 로그도 서버 스위치를 켜면 서버1 GET /api/staff/security
// 새 PC 등록은 PcMake ( 서버1 이 만든 인증서 파일을 받아 새 PC 에 설치한다 )
export default function PcAndAccess( ){

    const example = !fromServer( "security" );         // 접속 기록 · 감사 로그가 예시 값인지
    const [ data , setData ] = useState( null );
    const [ pcs , setPcs ] = useState( [ ] );              // PC 목록
    const [ myPc , setMyPc ] = useState( null );           // 지금 쓰는 PC 이름
    const [ asking , setAsking ] = useState( "" );         // 해지할지 묻고 있는 PC 이름 ( 없으면 빈 글 )
    const [ sending , setSending ] = useState( false );    // 해지하는 중 ( 버튼 연타 막기 )
    const [ message , setMessage ] = useState( "" );
    const [ error , setError ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            try {
                setData( await read( "security" ) );
            } catch( err ){
                // 접속 기록을 못 받아도 PC 목록은 보여 준다
                setData( { accessDate : "-" , access : [ ] , audits : [ ] } );
                setError( errorText( err ) );
            }
            try {
                setPcs( await findPcs( ) );
                setMyPc( ( await findPc( ) ).name );
            } catch( err ){ setError( errorText( err ) ); }
        };
        조회( );
    } , [ ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // PC 해지 ( 한 번 더 물어본 뒤 )
    const onStop = async ( name ) => {
        if( !SERVER_LOGIN ){ setAsking( "" ); setMessage( EXAMPLE_TEXT ); return; }
        setSending( true );
        setMessage( "" );
        setError( "" );
        try {
            // 1. 서버1 에서 해지
            await stopPc( name );
            setMessage( name + " 를 해지했습니다" );
            // 2. 바뀐 목록 다시 받기
            setPcs( await findPcs( ) );
        } catch( err ){
            setError( errorText( err ) );
        } finally {
            setAsking( "" );
            setSending( false );
        }
    }

    // 새 PC 를 등록한 뒤 목록만 다시 받기
    const onMade = async ( ) => {
        try { setPcs( await findPcs( ) ); setError( "" ); }
        catch( err ){ setError( errorText( err ) ); }
    }

    const onCount = pcs.filter( ( row ) => { return row.state === "등록"; } ).length;   // 지금 쓸 수 있는 PC 수

    return (
        <>
            <div className="title-line"><h1>등록 PC · 접속 기록</h1><span>{ message || "직원 웹은 등록된 회사 PC에서만 열립니다" }</span></div>
            <div className="cols">
                <section className="box w2">
                    <div className="box-head"><h2>등록 PC {onCount}대</h2><span>전체 {pcs.length}대</span></div>
                    <PcMake onMade={onMade}></PcMake>

                    { error ? <p className="error pc-error">{error}</p> : null }
                    <table className="table">
                        <thead><tr><th>PC 이름</th><th>상태</th><th>상태 변경</th><th></th></tr></thead>
                        <tbody>
                            {pcs.length === 0 && !error && <tr><td colSpan={4}>등록된 PC가 없습니다.</td></tr>}
                            { pcs.map( ( row ) => {
                                return (
                                    <tr key={row.name}>
                                        <td className="num">{row.name}{ row.name === myPc ? <small>지금 쓰는 PC</small> : null }</td>
                                        <td><Tag>{row.state}</Tag></td>
                                        {/* 해지를 누르면 시각 칸까지 합쳐서 한 번 더 묻는다 */}
                                        { asking === row.name ? (
                                            <td className="right" colSpan="2">
                                                <span className="stop-ask">
                                                    <button type="button" className="revoke" disabled={sending} onClick={ ( ) => { onStop( row.name ); } }>{ row.name === myPc ? "이 PC 정말 해지" : "정말 해지" }</button>
                                                    <button type="button" disabled={sending} onClick={ ( ) => { setAsking( "" ); } }>취소</button>
                                                </span>
                                            </td>
                                        ) : (
                                            <>
                                                <td className="num">{toFullStamp( row.changedAt )}</td>
                                                <td className="right">{ row.state === "등록" ? <button type="button" className="revoke" aria-label={ row.name + " 해지" } onClick={ ( ) => { setAsking( row.name ); } }>해지</button> : null }</td>
                                            </>
                                        ) }
                                    </tr>
                                );
                            } ) }
                        </tbody>
                    </table>
                </section>
                <div className="stack w3">
                    <section className="box">
                        <div className="box-head"><h2>접속 기록</h2><span className="num">{data.accessDate}{ example ? " · 예시 값" : "" }</span></div>
                        <table className="table">
                            <thead><tr><th>일시</th><th>직원</th><th>PC</th><th>구분</th></tr></thead>
                            <tbody>
                                { data.access.map( ( row , i ) => {
                                    return <tr key={ i + row.time }><td className="num">{row.time}</td><td>{row.who}</td><td className="num">{row.pc}</td><td><Tag>{row.type}</Tag></td></tr>;
                                } ) }
                                { data.access.length === 0 ? <tr><td colSpan="4" className="gray">이 날 직원 접속 기록이 없습니다.</td></tr> : null }
                            </tbody>
                        </table>
                    </section>
                    <section className="box">
                        <div className="box-head"><h2>감사 로그</h2><span>누가 · 언제 · 무엇을{ example ? " · 예시 값" : "" }</span></div>
                        <table className="table">
                            <thead><tr><th>일시</th><th>누가</th><th>한 일</th><th>대상</th><th>결과</th></tr></thead>
                            <tbody>
                                { data.audits.map( ( row , i ) => {
                                    return (
                                        <tr key={ i + row.time + row.action }>
                                            <td className="num">{row.time}</td><td>{row.who}</td><td>{row.action}</td><td className="num">{row.target}</td>
                                            <td className="num">{ row.error ? <span className="red">실패 · {row.error}</span> : "성공" }</td>
                                        </tr>
                                    );
                                } ) }
                            </tbody>
                        </table>
                    </section>
                </div>
            </div>
        </>
    );
}
