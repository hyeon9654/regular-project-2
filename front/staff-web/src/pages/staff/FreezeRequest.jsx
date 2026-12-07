import { useEffect , useState } from "react";
import { useNavigate } from "react-router-dom";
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
    const [ data , setData ] = useState( null );
    const [ type , setType ] = useState( "동결" );          // 동결 , 해제
    const [ caseNo , setCaseNo ] = useState( "" );          // 고른 사건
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

    // 고를 수 있는 사건 ( 동결 요청이면 정상 계좌 , 해제 요청이면 동결된 계좌 )
    const cases = data.cases.filter( ( row ) => { return row.type === type; } );
    // 고른 사건 ( 아직 고르지 않았으면 첫 번째 )
    const current = cases.find( ( row ) => { return row.caseNo === caseNo; } ) || cases[0];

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
