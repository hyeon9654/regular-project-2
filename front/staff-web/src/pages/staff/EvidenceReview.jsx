import { useEffect , useState } from "react";
import { useNavigate , useParams , useSearchParams } from "react-router-dom";
import { read , send } from "../../api/staffApi";
import { EXAMPLE , EXAMPLE_TEXT } from "../../api/client";
import { actions } from "../../data/choices";
import Tag from "../../components/Tag";
import ChoiceGroup from "../../components/staff/ChoiceGroup";
import NoExample from "../../components/staff/NoExample";

// S6 소명서류 확인 · 판정 · 상신
export default function EvidenceReview( props ){

    const { caseNo } = useParams( );
    const navigate = useNavigate( );
    // 지금 보는 파일은 주소에 담는다 ( /evidence/사건번호?file=2 , 몇 번째 파일인지 , 없으면 첫 번째 )
    const [ searchParams , setSearchParams ] = useSearchParams( );
    const fileNo = Number( searchParams.get( "file" ) ) || 1;
    const [ data , setData ] = useState( null );
    const [ action , setAction ] = useState( actions[0] );  // 판정
    const [ opinion , setOpinion ] = useState( "" );        // 판정 내용
    const [ message , setMessage ] = useState( "" );
    const [ analysisMessage , setAnalysisMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "evidence" , { caseNo } );
            setData( response );
            setOpinion( response.opinion );
        };
        조회( );
    } , [ caseNo ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 지금 보는 파일 ( 주소의 번호가 없는 번호면 첫 번째 )
    const file = data.files[ fileNo - 1 ] || data.files[0];
    // 파일 탭을 누르면 주소만 바꾼다 ( 화면 안에서 고르는 것이라 뒤로 가기 기록은 늘리지 않는다 )
    const setFile = ( index ) => { setSearchParams( { file : String( index + 1 ) } , { replace : true } ); }

    // 회원에게 추가 서류 요청
    const onRequest = async ( ) => {
        await send( "추가 서류 요청" , { caseNo , explanationNo : data.explanationNo } );
        setMessage( EXAMPLE ? EXAMPLE_TEXT : "회원 앱으로 추가 서류를 요청했습니다." );
    }
    // 상신하기 : 판정을 저장하고 보고서 화면으로
    const onSubmit = async ( ) => {
        if( opinion === "" ){ setMessage( "판정 내용을 적어 주세요." ); return; }
        await send( "판정 저장" , { caseNo , action , opinion } );
        navigate( "/reports/" + data.reportNo );
    }

    if( data.caseNo !== caseNo ){ return <NoExample title="소명서류 확인" no={caseNo}></NoExample>; }

    // 판정과 상신은 사원이 하고 , 팀장은 보기만 한다
    const canWrite = props.user.role === "사원";
    // 판정 개수 세기
    const count = ( verdict ) => { return data.items.filter( ( row ) => { return row.verdict === verdict; } ).length; }

    return (
        <>
            <div className="title-box">
                <div className="left"><span className="num">{data.caseNo} · 소명 접수 {data.explanationNo} · {data.receivedAt}</span><h1>소명서류 확인 · {data.member}</h1></div>
                <div className="right-side"><Tag color="or">{ `동결 중 · ${data.frozenAt}` }</Tag><Tag color="line">{ `거래 기록: DB1 사본 · ${data.copiedAt} 반영` }</Tag></div>
            </div>
            <div className="cols">
                <section className="box pad w2">
                    <h2>회원 제출 내용</h2>
                    <div className="say"><small>거래 상대와의 관계</small><b>{data.relation}</b></div>
                    <div className="say"><small>거래 경위</small><span>{data.story}</span></div>
                    <div className="file-tabs">
                        { data.files.map( ( row , index ) => {
                            return <button type="button" key={row} className={ row === file ? "on" : "" } onClick={ ( ) => { setFile( index ); } }>{row}</button>;
                        } ) }
                    </div>
                    <div className="preview">[소명서류 미리보기]</div>
                    <div className="ocr"><b>문자 인식 결과 · 서버3</b><span>{data.ocr}</span></div>
                </section>
                <div className="stack w3">
                    <section className="box">
                        <div className="box-head">
                            <h2>항목별 판정</h2>
                            <div className="row">
                                <span>일치 {count( "일치" )} · 불일치 {count( "불일치" )} · 확인 불가 {count( "확인 불가" )}</span>
                                {canWrite && <button type="button" className="btn-line sm"
                                    onClick={() => setAnalysisMessage("예시 화면입니다. 실제 분석 요청은 서버 연결 화면에서 할 수 있습니다.")}>
                                    서류 분석 재요청
                                </button>}
                            </div>
                        </div>
                        {analysisMessage && <p className="pad" role="status">{analysisMessage}</p>}
                        <table className="table">
                            <thead><tr><th>항목</th><th>회원 설명</th><th>거래 기록</th><th>판정</th></tr></thead>
                            <tbody>
                                { data.items.map( ( row ) => {
                                    return (
                                        <tr key={row.name}>
                                            <td className="num small"><b>{row.name}</b></td>
                                            <td className="small">{row.said}</td>
                                            <td className="num small">{row.record}</td>
                                            <td className="num"><Tag>{row.verdict}</Tag></td>
                                        </tr>
                                    );
                                } ) }
                            </tbody>
                        </table>
                    </section>
                    <section className="box pad">
                        <h2>판정 내용</h2>
                        <ChoiceGroup label="판정" items={actions} value={action} onChange={ ( value ) => { if( canWrite ){ setAction( value ); } } }></ChoiceGroup>
                        <textarea className="textarea h118" aria-label="판정 내용" value={opinion} readOnly={!canWrite} onChange={ ( e ) => { setOpinion( e.target.value ); } }></textarea>
                        { message ? <p className="error">{message}</p> : null }
                        { canWrite ?
                            <div className="btns">
                                <button type="button" className="btn-line" onClick={onRequest}>회원에게 추가 서류 요청</button>
                                <button type="button" className="btn p34" onClick={onSubmit}>상신하기</button>
                            </div> : null }
                    </section>
                </div>
            </div>
        </>
    );
}
