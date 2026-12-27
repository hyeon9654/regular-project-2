import { useEffect , useState } from "react";
import { useLocation , useSearchParams } from "react-router-dom";
import { fromServer , read } from "../../api/staffApi";
import { errorText } from "../../api/client";
import { transactionTypes } from "../../data/choices";

// S11 거래내역 조회 ( DB1 사본 , 서버 스위치를 켜면 서버1 GET /api/staff/ledger )
export default function LedgerList( ){

    const server = fromServer( "ledger" );              // 서버1 에서 받는지 ( 아니면 예시 값 )
    const [ error , setError ] = useState( "" );

    // 1. 조회한 조건 : 새로고침하거나 뒤로 가기를 해도 같은 조건으로 다시 조회한다
    //    기간과 유형은 주소에 담는다 ( /ledger?from=2026.11.26&to=2026.11.26&type=입금 )
    //    계좌번호는 주소 대신 브라우저 기록 칸 ( location.state ) 에 둔다 : 주소창 , 방문 기록 , 서버 접속 기록에 남지 않게
    const [ searchParams , setSearchParams ] = useSearchParams( );
    const location = useLocation( );
    const searchedFrom = searchParams.get( "from" ) || "";
    const searchedTo = searchParams.get( "to" ) || "";
    const searchedType = searchParams.get( "type" ) || "전체";
    const searchedDetectedOnly = searchParams.get( "detectedOnly" ) === "true";
    const searchedNo = location.state?.accountNo || "";

    const [ data , setData ] = useState( null );
    // 2. 입력하는 조건 ( 조회를 누르기 전까지는 주소와 표가 바뀌지 않는다 )
    const [ from , setFrom ] = useState( "" );
    const [ to , setTo ] = useState( "" );
    const [ accountNo , setAccountNo ] = useState( "" );
    const [ detectedOnly , setDetectedOnly ] = useState( searchedDetectedOnly );

    useEffect( ( ) => {
        let active = true;
        const 조회 = async ( ) => {
            // 빈 조건은 보내지 않는다 ( 아무 조건이 없으면 서버가 기본 기간으로 조회 )
            const params = { };
            if( searchedFrom !== "" ){ params.from = searchedFrom; }
            if( searchedTo !== "" ){ params.to = searchedTo; }
            if( searchedNo !== "" ){ params.accountNo = searchedNo; }
            if( searchedType !== "전체" ){ params.type = searchedType; }
            if( searchedDetectedOnly ){ params.detectedOnly = true; }
            try {
                const response = await read( "ledger" , params );
                if( !active ){ return; }
                setData( response );
                setError( "" );
                // 입력 칸도 조회한 조건으로 채운다
                setFrom( searchedFrom || response.from );
                setTo( searchedTo || response.to );
                setAccountNo( searchedNo );
                setDetectedOnly( searchedDetectedOnly );
            } catch( err ){
                if( !active ){ return; }
                // 날짜 모양이 틀리거나 31일을 넘으면 서버1 이 400 으로 돌려보낸다 ( 표는 지난 조회 결과 그대로 )
                setError( errorText( err ) );
                setData( ( before ) => { return before || { copiedAt : "-" , from : searchedFrom , to : searchedTo , rows : [ ] , recon : null }; } );
            }
        };
        조회( );
        return () => { active = false; };
    } , [ searchedFrom , searchedTo , searchedType , searchedNo , searchedDetectedOnly ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 3. 조회 : 입력한 조건을 주소와 기록 칸에 담으면 위 useEffect 가 다시 조회한다 ( 조회마다 뒤로 가기 기록이 남는다 )
    const search = ( type ) => {
        const conditions = { from , to };
        if( type !== "전체" ){ conditions.type = type; }
        if( detectedOnly ){ conditions.detectedOnly = "true"; }
        setSearchParams( conditions , { state : { accountNo } } );
    }
    const onSearch = ( e ) => {
        e.preventDefault( );
        search( searchedType );
    }

    // 4. 조회한 조건에 맞는 줄만 ( 서버가 걸러 보내면 그대로 , 예시 값은 여기서 거른다 )
    const rows = data.rows.filter( ( row ) => {
        const sameType = searchedType === "전체" || row.type === searchedType;
        const sameNo = row.accountNo.replaceAll( "-" , "" ).includes( searchedNo.replaceAll( "-" , "" ) );
        return sameType && sameNo && (server || !searchedDetectedOnly || row.detected === true);
    } );

    return (
        <>
            <div className="title-line"><h1>거래내역 조회</h1><span className="num">
                {server ? "DB1 사본" : "예시 거래내역"} · 마지막 반영 {data.copiedAt}
            </span></div>
            <form className="box search" onSubmit={onSearch}>
                <div className="input num period">
                    <input value={from} aria-label="시작일" onChange={ ( e ) => { setFrom( e.target.value ); } } />
                    <span>-</span>
                    <input value={to} aria-label="끝일" onChange={ ( e ) => { setTo( e.target.value ); } } />
                </div>
                <input className="input num account" aria-label="계좌번호" placeholder="계좌번호" value={accountNo} onChange={ ( e ) => { setAccountNo( e.target.value ); } } />
                {/* 거래 유형은 누르면 바로 그 유형으로 조회한다 */}
                <div className="types">
                    { transactionTypes.map( ( row ) => {
                        return <button type="button" key={row} className={ row === searchedType ? "btn sm" : "btn-line sm" } onClick={ ( ) => { search( row ); } }>{row}</button>;
                    } ) }
                </div>
                <label className="row">
                    <input type="checkbox" checked={detectedOnly} onChange={e => setDetectedOnly(e.target.checked)} />
                    이상탐지 거래만
                </label>
                <span className="fill"></span>
                <button type="submit" className="btn go">조회</button>
            </form>
            { error ? <p className="error">{error}</p> : null }
            <section className="box">
                <table className="table">
                    <thead><tr><th>거래번호</th><th>일시</th><th>계좌번호</th><th>유형</th><th className="right">금액</th><th className="right">거래 후 잔액</th><th>상대 계좌</th><th>메모</th></tr></thead>
                    <tbody>
                        { rows.map( ( row ) => {
                            return (
                                <tr key={ row.txNo + row.accountNo + row.type }>
                                    <td className="num">{row.txNo}</td><td className="num">{row.time}</td><td className="num">{row.accountNo}</td><td>{row.type}</td>
                                    <td className="num right">{row.amount}</td><td className="num right">{row.balance}</td><td className="num">{row.other}</td><td>{row.memo}</td>
                                </tr>
                            );
                        } ) }
                        { rows.length === 0 ? <tr><td colSpan="8" className="gray">조건에 맞는 거래가 없습니다.</td></tr> : null }
                    </tbody>
                </table>
            </section>
            {/* 00시 대사 : 서버1 이 맞추기 결과를 아직 저장하지 않아 서버에서 받으면 null */}
            { data.recon ? (
                <section className="box recon">
                    <h2>00시 대사 · {data.recon.date} 거래분</h2>
                    <span>계좌 <b className="num">{data.recon.total}</b></span>
                    <span>일치 <b className="num green">{data.recon.same}</b></span>
                    <span>불일치 <b className="num red">{data.recon.diff}</b></span>
                    <span className="num gray">{data.recon.note}</span>
                </section>
            ) : (
                <section className="box recon">
                    <h2>00시 대사</h2>
                    <span className="gray">아직 저장된 대사 결과가 없습니다.</span>
                </section>
            ) }
        </>
    );
}
