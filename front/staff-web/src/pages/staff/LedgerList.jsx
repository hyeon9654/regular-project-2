import { useEffect , useState } from "react";
import { read } from "../../api/staffApi";
import { transactionTypes } from "../../data/choices";

// S11 거래내역 조회 ( DB1 사본 )
export default function LedgerList( ){

    const [ data , setData ] = useState( null );
    // 1. 입력하는 조건
    const [ from , setFrom ] = useState( "" );
    const [ to , setTo ] = useState( "" );
    const [ accountNo , setAccountNo ] = useState( "" );
    const [ type , setType ] = useState( "전체" );
    // 2. 조회를 눌렀을 때의 계좌번호 ( 입력하는 동안에는 표가 바뀌지 않게 )
    const [ searchNo , setSearchNo ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "ledger" );
            setData( response );
            setFrom( response.from );
            setTo( response.to );
        };
        조회( );
    } , [ ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 조회
    const onSearch = async ( e ) => {
        e.preventDefault( );
        const response = await read( "ledger" , { from , to , accountNo , type } );
        setData( response );
        setSearchNo( accountNo.replaceAll( "-" , "" ) );
    }

    // 조건에 맞는 줄만
    const rows = data.rows.filter( ( row ) => {
        const sameType = type === "전체" || row.type === type;
        const sameNo = row.accountNo.replaceAll( "-" , "" ).includes( searchNo );
        return sameType && sameNo;
    } );

    return (
        <>
            <div className="title-line"><h1>거래내역 조회</h1><span className="num">DB1 사본 · 마지막 반영 {data.copiedAt}</span></div>
            <form className="box search" onSubmit={onSearch}>
                <div className="input num period">
                    <input value={from} aria-label="시작일" onChange={ ( e ) => { setFrom( e.target.value ); } } />
                    <span>-</span>
                    <input value={to} aria-label="끝일" onChange={ ( e ) => { setTo( e.target.value ); } } />
                </div>
                <input className="input num account" placeholder="계좌번호" value={accountNo} onChange={ ( e ) => { setAccountNo( e.target.value ); } } />
                <div className="types">
                    { transactionTypes.map( ( row ) => {
                        return <button type="button" key={row} className={ row === type ? "btn sm" : "btn-line sm" } onClick={ ( ) => { setType( row ); } }>{row}</button>;
                    } ) }
                </div>
                <span className="fill"></span>
                <button type="submit" className="btn go">조회</button>
            </form>
            <section className="box">
                <table className="table">
                    <thead><tr><th>거래번호</th><th>일시</th><th>계좌번호</th><th>유형</th><th className="right">금액</th><th className="right">거래 후 잔액</th><th>상대 계좌</th><th>메모</th></tr></thead>
                    <tbody>
                        { rows.map( ( row ) => {
                            return (
                                <tr key={row.txNo}>
                                    <td className="num">{row.txNo}</td><td className="num">{row.time}</td><td className="num">{row.accountNo}</td><td>{row.type}</td>
                                    <td className="num right">{row.amount}</td><td className="num right">{row.balance}</td><td className="num">{row.other}</td><td>{row.memo}</td>
                                </tr>
                            );
                        } ) }
                        { rows.length === 0 ? <tr><td colSpan="8" className="gray">조건에 맞는 거래가 없습니다.</td></tr> : null }
                    </tbody>
                </table>
            </section>
            <section className="box recon">
                <h2>00시 대사 · {data.recon.date} 거래분</h2>
                <span>계좌 <b className="num">{data.recon.total}</b></span>
                <span>일치 <b className="num green">{data.recon.same}</b></span>
                <span>불일치 <b className="num red">{data.recon.diff}</b></span>
                <span className="num gray">{data.recon.note}</span>
            </section>
        </>
    );
}
