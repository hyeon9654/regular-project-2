import { useEffect , useState } from "react";
import { read , send } from "../../api/staffApi";
import { EXAMPLE , EXAMPLE_TEXT } from "../../api/client";
import Tag from "../../components/Tag";

// S12 등록 PC · 접속 기록 ( 팀장 )
export default function PcAndAccess( ){

    const [ data , setData ] = useState( null );
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "security" );
            setData( response );
        };
        조회( );
    } , [ ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 이 PC 등록 , 해지 ( what : PC 등록 / PC 해지 )
    const onSend = async ( what , name ) => {
        // 1. 서버1 에 등록
        await send( what , { name } );
        if( EXAMPLE ){ setMessage( EXAMPLE_TEXT ); return; }
        // 2. 바뀐 목록 다시 받기
        const response = await read( "security" );
        setData( response );
    }

    return (
        <>
            <div className="title-line"><h1>등록 PC · 접속 기록</h1><span>{ message || "직원 웹은 등록된 회사 PC에서만 열립니다" }</span></div>
            <div className="cols">
                <section className="box w2">
                    <div className="box-head"><h2>등록 PC {data.pcs.length}대</h2><button type="button" className="btn sm" onClick={ ( ) => { onSend( "PC 등록" ); } }>이 PC 등록</button></div>
                    <table className="table">
                        <thead><tr><th>PC 이름</th><th>상태</th><th>상태 변경</th><th></th></tr></thead>
                        <tbody>
                            { data.pcs.map( ( row ) => {
                                return (
                                    <tr key={row.name}>
                                        <td className="num">{row.name}</td>
                                        <td><Tag>{row.state}</Tag></td>
                                        <td className="num">{row.at}</td>
                                        <td className="right">{ row.state === "등록" ? <button type="button" className="revoke" onClick={ ( ) => { onSend( "PC 해지" , row.name ); } }>해지</button> : null }</td>
                                    </tr>
                                );
                            } ) }
                        </tbody>
                    </table>
                </section>
                <div className="stack w3">
                    <section className="box">
                        <div className="box-head"><h2>접속 기록</h2><span className="num">{data.accessDate}</span></div>
                        <table className="table">
                            <thead><tr><th>일시</th><th>직원</th><th>PC</th><th>구분</th></tr></thead>
                            <tbody>
                                { data.access.map( ( row ) => {
                                    return <tr key={row.time}><td className="num">{row.time}</td><td>{row.who}</td><td className="num">{row.pc}</td><td><Tag>{row.type}</Tag></td></tr>;
                                } ) }
                            </tbody>
                        </table>
                    </section>
                    <section className="box">
                        <div className="box-head"><h2>감사 로그</h2><span>누가 · 언제 · 무엇을</span></div>
                        <table className="table">
                            <thead><tr><th>일시</th><th>누가</th><th>한 일</th><th>대상</th><th>결과</th></tr></thead>
                            <tbody>
                                { data.audits.map( ( row ) => {
                                    return (
                                        <tr key={row.time + row.action}>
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
