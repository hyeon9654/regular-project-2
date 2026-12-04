import { useEffect , useState } from "react";
import { Link , useParams } from "react-router-dom";
import { read , send } from "../../api/staffApi";
import { EXAMPLE , EXAMPLE_TEXT } from "../../api/client";
import Tag from "../../components/Tag";
import ApproverLine from "../../components/staff/ApproverLine";
import NoExample from "../../components/staff/NoExample";
import SignBox from "../../components/staff/SignBox";

// S9 최종 결재 ( 팀장 )
export default function Approval( props ){

    const { reportNo } = useParams( );
    const [ data , setData ] = useState( null );
    const [ opinion , setOpinion ] = useState( "" );   // 결재 의견
    const [ sign , setSign ] = useState( "" );         // 결재자 서명 그림
    const [ result , setResult ] = useState( "" );     // 승인 또는 거절
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "approval" , { reportNo } );
            setData( response );
        };
        조회( );
    } , [ reportNo ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 승인 , 거절 ( decision : 승인 / 거절 )
    const onDecide = async ( decision ) => {
        // 1. 거절할 때는 보완할 내용이 있어야 한다
        if( decision === "거절" && opinion === "" ){ setMessage( "거절할 때는 보완할 내용을 적어 주세요." ); return; }
        // 2. 서명 확인
        if( sign === "" ){ setMessage( "결재자 서명을 해 주세요." ); return; }
        // 3. 서버1 에 등록 ( 결재 기록은 고치거나 지울 수 없다 )
        await send( "결재" , { reportNo , version : data.version , decision , opinion , sign } );
        setResult( decision );
        setMessage( EXAMPLE ? EXAMPLE_TEXT : decision + "했습니다." );
    }

    if( data.reportNo !== reportNo ){ return <NoExample title="최종 결재" no={reportNo}></NoExample>; }

    // 결재가 끝났는지 , 표시 색과 글
    const done = result !== "";
    const color = done ? ( result === "승인" ? "gr" : "rd" ) : "or";
    const text = done ? result : "대기";

    return (
        <>
            <div className="title-box">
                <div className="left"><span className="num">{data.reportNo} {data.version} · {data.caseNo} · 상신 {data.submittedAt}</span><h1>최종 결재 · {data.member}</h1></div>
                <div className="right-side"><Tag color="gr">{ `기안 ${data.writer} 완료` }</Tag><Tag color={color}>{ `승인 ${props.user.name} ${text}` }</Tag></div>
            </div>
            <div className="cols">
                <article className="box w3 paper g20">
                    <h2 className="big">이상거래 처리 보고서</h2>
                    <div className="cells">
                        <div className="cell"><small>조치 의견</small><b>{data.action}</b></div>
                        <div className="cell wide"><small>판정</small><b>{data.verdict}</b></div>
                        <div className="cell"><small>위험 점수</small><b>{data.risk}</b></div>
                    </div>
                    <section className="report"><h3>사건 개요</h3><p>{data.summary}</p></section>
                    <section className="report"><h3>담당자 의견</h3><p>{data.opinion}</p></section>
                    <section className="report g8">
                        <h3>첨부</h3>
                        <div className="attach">
                            <Link className="btn-line sm" to={ "/evidence/" + data.caseNo }>{data.attached[0]}</Link>
                            <Link className="btn-line sm" to={ "/evidence/" + data.caseNo }>{data.attached[1]}</Link>
                            <Link className="btn-line sm" to={ "/alerts/" + data.caseNo }>{data.attached[2]}</Link>
                            <Link className="btn-line sm num" to={ "/alerts/" + data.caseNo }>{data.attached[3]}</Link>
                        </div>
                    </section>
                    <section className="report g8"><h3>기안자 서명</h3><div className="sign fixed">[{data.writer} 서명]</div></section>
                </article>
                <aside className="stack w2">
                    <section className="box pad">
                        <h2>결재선</h2>
                        <ol className="g8">
                            <ApproverLine step="기안" name={ data.writer + " 사원" } note={data.submittedAt} color="gr"></ApproverLine>
                            <ApproverLine step="승인" name={ props.user.name + " 팀장" } note={text} color={color}></ApproverLine>
                        </ol>
                    </section>
                    <section className="box pad">
                        <h2>결재 의견</h2>
                        <textarea className="textarea h120" aria-label="결재 의견" placeholder="거절할 때는 보완할 내용을 적어 주세요" value={opinion} readOnly={done} onChange={ ( e ) => { setOpinion( e.target.value ); } }></textarea>
                    </section>
                    <section className="box pad"><h2>결재자 서명</h2><SignBox onChange={setSign}></SignBox></section>
                    <div className="note">승인 또는 거절 기록은 고치거나 지울 수 없습니다. 결과는 담당자에게 전달되고 회원 앱으로 안내됩니다.</div>
                    { message ? <p className="error">{message}</p> : null }
                    <div className="two-btn same">
                        <button type="button" className="btn-red" disabled={done} onClick={ ( ) => { onDecide( "거절" ); } }>거절 (반려)</button>
                        <button type="button" className="btn" disabled={done} onClick={ ( ) => { onDecide( "승인" ); } }>승인</button>
                    </div>
                </aside>
            </div>
        </>
    );
}
