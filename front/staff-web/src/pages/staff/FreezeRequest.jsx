import { useEffect , useState } from "react";
import { useNavigate , useSearchParams } from "react-router-dom";
import { read , send } from "../../api/staffApi";
import { EXAMPLE , EXAMPLE_TEXT } from "../../api/client";
import { leaders } from "../../data/staffData";
import Tag from "../../components/Tag";
import ChoiceGroup from "../../components/staff/ChoiceGroup";
import StepList from "../../components/staff/StepList";
import { InfoGrid } from "../../components/staff/Info";

// S10 계좌 동결 · 해제 요청 ( 사원 )
export default function FreezeRequest( ){

    const navigate = useNavigate( );
    // 고른 사건과 요청 종류는 주소에 담는다 ( /freeze?caseNo=CA-20261126-0005&type=동결 )
    // 이상거래 상세의 계좌 동결 요청 단추가 ?caseNo= 를 붙여 열고 , 새로고침해도 고른 것이 그대로 남는다
    const [ searchParams , setSearchParams ] = useSearchParams( );
    const [ data , setData ] = useState( null );
    const [ approver , setApprover ] = useState( leaders[0] );
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "freeze" );
            setData( response );
        };
        조회( );
    } , [ ] );

    if( data === null ){ return null; }

    // 1. 주소의 사건
    const caseNo = searchParams.get( "caseNo" ) || "";
    // 2. 요청 종류 : 주소에 있으면 그것 , 없으면 그 사건에 맞는 것 ( 동결된 계좌면 해제 ) , 그것도 없으면 동결
    const picked = data.cases.find( ( row ) => { return row.caseNo === caseNo; } );
    const type = searchParams.get( "type" ) || ( picked ? picked.type : "동결" );
    // 3. 고를 수 있는 사건 ( 동결 요청이면 정상 계좌 , 해제 요청이면 동결된 계좌 )
    const cases = data.cases.filter( ( row ) => { return row.type === type; } );
    // 4. 고른 사건 ( 목록에 없으면 첫 번째 )
    const current = cases.find( ( row ) => { return row.caseNo === caseNo; } ) || cases[0];

    // 5. 종류나 사건을 바꾸면 주소만 바꾼다 ( 화면 안에서 고르는 것이라 뒤로 가기 기록은 늘리지 않는다 )
    const setType = ( value ) => { setSearchParams( { type : value } , { replace : true } ); }
    const setCaseNo = ( value ) => { setSearchParams( { caseNo : value , type } , { replace : true } ); }

    // 팀장에게 승인 요청
    const onSubmit = async ( ) => {
        await send( type + " 요청" , { caseNo : current.caseNo , type , approver } );
        setMessage( EXAMPLE ? EXAMPLE_TEXT : "팀장에게 승인을 요청했습니다." );
    }

    return (
        <>
            <div className="title-line"><h1>계좌 동결 · 해제 요청</h1><span>사원이 요청하고 팀장이 승인하면 원장(DB2)에 동결 기록이 새로 더해집니다</span></div>
            <div className="cols">
                <section className="box w3 paper g18">
                    <div className="switch">
                        <button type="button" className={ type === "동결" ? "on" : "" } onClick={ ( ) => { setType( "동결" ); } }>동결 요청</button>
                        <button type="button" className={ type === "해제" ? "on" : "" } onClick={ ( ) => { setType( "해제" ); } }>해제 요청</button>
                    </div>
                    <label className="field"><span>사건</span>
                        <select className="input num select" value={current.caseNo} onChange={ ( e ) => { setCaseNo( e.target.value ); } }>
                            { cases.map( ( row ) => { return <option key={row.caseNo} value={row.caseNo}>{row.label}</option>; } ) }
                        </select></label>
                    <InfoGrid rows={current.account}></InfoGrid>
                    <div className="field"><span>승인할 팀장</span><ChoiceGroup label="승인할 팀장" items={leaders} value={approver} onChange={setApprover}></ChoiceGroup></div>
                    <div className="note">요청한 직원과 승인하는 팀장은 달라야 합니다.</div>
                    { message ? <p className="error">{message}</p> : null }
                    <div className="btns">
                        <button type="button" className="btn-line" onClick={ ( ) => { navigate( -1 ); } }>취소</button>
                        <button type="button" className="btn" onClick={onSubmit}>팀장에게 승인 요청</button>
                    </div>
                </section>
                <div className="stack w2">
                    <section className="box pad">
                        <div className="row"><h2>처리 단계</h2><span className="num no">{current.restrictionNo}</span></div>
                        <StepList rows={current.steps}></StepList>
                    </section>
                    <section className="box">
                        <div className="box-head"><h2>이 계좌의 기록</h2><span>DB1 사본</span></div>
                        <table className="table">
                            <thead><tr><th>기록번호</th><th>구분</th><th>등록</th><th>승인</th></tr></thead>
                            <tbody>
                                { current.history.map( ( row ) => {
                                    return <tr key={row.no}><td className="num">{row.no}</td><td><Tag>{row.action}</Tag></td><td className="num">{row.at}</td><td>{row.approver}</td></tr>;
                                } ) }
                            </tbody>
                        </table>
                    </section>
                </div>
            </div>
        </>
    );
}
