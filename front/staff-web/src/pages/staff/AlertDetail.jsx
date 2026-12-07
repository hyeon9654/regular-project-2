import { useEffect , useState } from "react";
import { Link , useNavigate , useParams } from "react-router-dom";
import { read , send } from "../../api/staffApi";
import { EXAMPLE , EXAMPLE_TEXT } from "../../api/client";
import Tag from "../../components/Tag";
import NoExample from "../../components/staff/NoExample";
import StepList from "../../components/staff/StepList";
import { InfoGrid , InfoList } from "../../components/staff/Info";

// S5 이상거래 상세 보고 ( 1건 )
export default function AlertDetail( props ){

    const { caseNo } = useParams( );     // 주소에 있는 사건번호
    const navigate = useNavigate( );
    const [ data , setData ] = useState( null );
    const [ message , setMessage ] = useState( "" );

    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "alertDetail" , { caseNo } );
            setData( response );
        };
        조회( );
    } , [ caseNo ] );

    // 조회가 끝나기 전에는 그리지 않는다 ( 아래 함수들이 data 를 쓰므로 먼저 확인 )
    if( data === null ){ return null; }

    // 오탐으로 종결
    const onClose = async ( ) => {
        await send( "오탐 종결" , { caseNo } );
        setMessage( EXAMPLE ? EXAMPLE_TEXT : "오탐으로 종결했습니다." );
    }

    // 예시 값은 한 건만 있다
    if( data.caseNo !== caseNo ){ return <NoExample title="이상거래 상세 보고" no={caseNo}></NoExample>; }

    return (
        <>
            <div className="title-box">
                <div className="left"><span className="num">{data.caseNo} · 탐지 {data.detectedAt}</span><h1>이상거래 상세 보고 · {data.member}</h1></div>
                <div className="right-side"><Tag color="rd">{ `위험 ${data.risk} · 높음` }</Tag><Tag>{data.stage}</Tag></div>
            </div>
            <div className="cols">
                <div className="stack w3">
                    <section className="box pad">
                        <h2>탐지 내용</h2>
                        <InfoGrid rows={ [ [ "규칙" , data.rule ] , [ "위험 점수" , data.risk + " · 높음" ] , [ "담당" , data.assignee ] ] }></InfoGrid>
                        <div className="reasons">
                            <b>탐지 근거 · 서버3</b>
                            { data.reasons.map( ( row ) => { return <span key={row}>- {row}</span>; } ) }
                        </div>
                    </section>
                    <section className="box">
                        <div className="box-head"><h2>관련 거래 {data.transactions.length}건</h2><span>DB1 사본</span></div>
                        <table className="table">
                            <thead><tr><th>일시</th><th>유형</th><th>상대</th><th className="right">금액</th><th>번호</th><th>상태</th></tr></thead>
                            <tbody>
                                { data.transactions.map( ( row ) => {
                                    return (
                                        <tr key={row.no}>
                                            <td className="num">{row.time}</td>
                                            <td>{row.type}</td>
                                            <td className="num">{row.other}</td>
                                            <td className="num right">{row.amount}</td>
                                            <td className="num">{row.no}</td>
                                            <td><Tag>{row.state}</Tag></td>
                                        </tr>
                                    );
                                } ) }
                            </tbody>
                        </table>
                    </section>
                    <section className="box pad">
                        <h2>회원 · 계좌</h2>
                        <InfoGrid rows={data.account}></InfoGrid>
                    </section>
                    {/* 종결과 동결 요청은 사원이 한다 */}
                    { props.user.role === "사원" ?
                        <div className="btns g10">
                            { message ? <p className="error">{message}</p> : null }
                            <button type="button" className="btn-line" onClick={onClose}>오탐으로 종결</button>
                            <button type="button" className="btn" disabled={data.frozen} onClick={ ( ) => { navigate( "/freeze?caseNo=" + data.caseNo ); } }>{ data.frozen ? "계좌 동결 요청 · 동결됨" : "계좌 동결 요청" }</button>
                        </div> : null }
                </div>
                <div className="stack w2">
                    <section className="box pad">
                        <div className="row"><h2>소명서류 제출 여부</h2><Tag>제출됨</Tag></div>
                        <InfoList rows={data.explanation.rows}></InfoList>
                        <div className="file-list">{ data.explanation.files.map( ( row ) => { return <span key={row}>{row}</span>; } ) }</div>
                        <Link className="btn" to={ "/evidence/" + data.caseNo }>소명서류 확인</Link>
                    </section>
                    <section className="box pad">
                        <h2>처리 단계</h2>
                        <StepList rows={data.steps}></StepList>
                    </section>
                </div>
            </div>
        </>
    );
}
