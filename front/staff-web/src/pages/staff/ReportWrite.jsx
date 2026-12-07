import { useEffect , useState } from "react";
import { useParams } from "react-router-dom";
import { read , send } from "../../api/staffApi";
import { EXAMPLE , EXAMPLE_TEXT } from "../../api/client";
import { actions } from "../../data/choices";
import { leaders } from "../../data/staffData";
import { getNow } from "../../utils/time";
import Tag from "../../components/Tag";
import ApproverLine from "../../components/staff/ApproverLine";
import ChoiceGroup from "../../components/staff/ChoiceGroup";
import NoExample from "../../components/staff/NoExample";
import SignBox from "../../components/staff/SignBox";
import { InfoGrid } from "../../components/staff/Info";

// S7 보고서 작성 · 결재 상신
export default function ReportWrite( props ){

    const { reportNo } = useParams( );
    const [ data , setData ] = useState( null );
    const [ summary , setSummary ] = useState( "" );        // 사건 개요
    const [ action , setAction ] = useState( actions[0] );  // 조치 의견
    const [ opinion , setOpinion ] = useState( "" );        // 판단
    const [ approver , setApprover ] = useState( 0 );       // 결재자 ( leaders 배열의 몇 번째 )
    const [ sign , setSign ] = useState( "" );              // 기안자 서명 그림
    const [ savedAt , setSavedAt ] = useState( "" );
    const [ submitted , setSubmitted ] = useState( false );
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "report" , { reportNo } );
            setData( response );
            setSummary( response.summary );
            setOpinion( response.opinion );
            setSavedAt( response.savedAt );
        };
        조회( );
    } , [ reportNo ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 임시 저장
    const onSave = async ( ) => {
        await send( "보고서 임시 저장" , { reportNo , summary , action , opinion , approver : leaders[approver] } );
        setSavedAt( getNow( ) );
        setMessage( EXAMPLE ? EXAMPLE_TEXT : "" );
    }
    // 결재 상신 ( 상신한 보고서는 고칠 수 없다 )
    const onSubmit = async ( ) => {
        if( summary === "" || opinion === "" ){ setMessage( "사건 개요와 의견을 적어 주세요." ); return; }
        if( sign === "" ){ setMessage( "기안자 서명을 해 주세요." ); return; }
        await send( "결재 상신" , { reportNo , summary , action , opinion , approver : leaders[approver] , sign } );
        setSubmitted( true );
        setMessage( EXAMPLE ? EXAMPLE_TEXT : "상신했습니다." );
    }

    if( data.reportNo !== reportNo ){ return <NoExample title="이상거래 처리 보고서" no={reportNo}></NoExample>; }

    return (
        <>
            <div className="title-box">
                <div className="left"><span className="num">{data.reportNo} · {data.caseNo}</span><h1>이상거래 처리 보고서</h1></div>
                <div className="right-side"><span className="num">{ submitted ? "상신함" : `작성 중 · ${savedAt} 저장` }</span></div>
            </div>
            <div className="cols">
                <div className="box w3 paper g22">
                    <section className="g12"><h2>1. 기본 정보</h2><InfoGrid rows={data.base}></InfoGrid></section>
                    <section className="g8">
                        <div className="with-tag"><h2>2. 사건 개요</h2><Tag color="bl">서버3 초안</Tag></div>
                        <textarea className="textarea h120" aria-label="사건 개요" value={summary} readOnly={submitted} onChange={ ( e ) => { setSummary( e.target.value ); } }></textarea>
                    </section>
                    <section className="g10">
                        <h2>3. 판단 및 조치 의견</h2>
                        <ChoiceGroup label="조치 의견" items={actions} value={action} onChange={ ( value ) => { if( !submitted ){ setAction( value ); } } }></ChoiceGroup>
                        <textarea className="textarea h142" aria-label="판단 및 조치 의견" value={opinion} readOnly={submitted} onChange={ ( e ) => { setOpinion( e.target.value ); } }></textarea>
                    </section>
                </div>
                <aside className="stack w2">
                    <section className="box pad">
                        <div className="row">
                            <h2>결재선</h2>
                            {/* 누를 때마다 다음 팀장으로 ( 마지막이면 처음으로 ) */}
                            <button type="button" className="change" disabled={submitted} onClick={ ( ) => { setApprover( ( approver + 1 ) % leaders.length ); } }>결재자 변경</button>
                        </div>
                        <ol className="g8">
                            <ApproverLine step="기안" name={ props.user.name + " 사원" } note={ submitted ? "완료" : "작성 중" } color="gr"></ApproverLine>
                            <ApproverLine step="승인" name={leaders[approver]} note="대기" color="gy"></ApproverLine>
                        </ol>
                    </section>
                    <section className="box pad">
                        <h2>자동 첨부</h2>
                        <ul className="dash num">{ data.attached.map( ( row ) => { return <li key={row}>- {row}</li>; } ) }</ul>
                    </section>
                    <section className="box pad"><h2>기안자 서명</h2><SignBox onChange={setSign}></SignBox></section>
                    <div className="note">상신한 보고서는 수정할 수 없습니다. 거절되면 보완본을 새 버전으로 작성해 다시 상신합니다.</div>
                    { message ? <p className="error">{message}</p> : null }
                    <div className="two-btn">
                        <button type="button" className="btn-line" disabled={submitted} onClick={onSave}>임시 저장</button>
                        <button type="button" className="btn" disabled={submitted} onClick={onSubmit}>결재 상신</button>
                    </div>
                </aside>
            </div>
        </>
    );
}
