import { useId , useState } from "react";
import { useMatch } from "react-router-dom";
import { askRule } from "../../api/staffApi";
import { errorText } from "../../api/client";

// 질문 글자 수 한계 ( 서버1 RuleAskRequest 의 @Size(max = 500) 과 같다 )
const MAX = 500;

// 어디서 찾을지 고르는 버튼 ( value 는 서버1 RuleKind 와 같다 )
const KINDS = [
    { value : "AUTO" , name : "자동" , hint : "AI가 법령, 가이드북, 지금 보는 거래 중 무엇을 볼지 고릅니다." },
    { value : "LAW" , name : "법률" , hint : "통신사기피해환급법에서만 찾습니다. 지급정지, 피해 환급, 본인 확인 의무 등을 물을 때 고르세요." },
    { value : "GUIDE" , name : "은행 업무" , hint : "신입 직원 가이드북에서만 찾습니다. 예금, 카드, 분실, 휴가 등을 물을 때 고르세요." }
];

// 사용 방법에 보여 줄 예시 질문 ( 누르면 질문 칸에 들어간다 )
const GUIDES = [
    { title : "규정이 궁금할 때 (어느 화면에서나)" , examples : [ "지급정지는 언제 해야 하나요?" , "통장을 잃어버린 고객은 어떻게 안내하나요?" ] },
    { title : "거래를 조사할 때 (사건 화면에서)" , examples : [ "이 거래 평소랑 달라?" , "직전에 돈 받은 거 있어?" ] }
];

// 업무 도우미 본문 ( 옆 창 RulePanel 안에 들어간다 ) , 질문을 서버1 → 서버3 에 보내 법령과 업무 가이드북에서 찾은 답과 근거 조항을 받는다
// 대화는 기억하지 않는다 ( 새로 물으면 이전 답을 바꿔 보여 준다 )
export default function RuleHelper( ){

    const hintId = useId( );                               // 버튼 설명의 id ( 한 화면에 도우미가 둘 있어도 겹치지 않게 )
    const [ question , setQuestion ] = useState( "" );    // 입력 중인 질문
    const [ kind , setKind ] = useState( "AUTO" );         // 고른 버튼 ( 처음에는 자동 )
    const [ result , setResult ] = useState( null );       // 받은 답 { answer , laws , caseNo } ( 아직 없으면 null )
    const [ open , setOpen ] = useState( "" );             // 펼친 조항 이름 ( 없으면 빈 글 )
    const [ sending , setSending ] = useState( false );    // 답을 기다리는 중 ( 버튼 연타 막기 )
    const [ error , setError ] = useState( "" );

    // 지금 보는 사건 번호 ( 사건 화면이 아니면 null )
    const alertPage = useMatch( "/alerts/:caseNo" );        // 이상거래 화면
    const evidencePage = useMatch( "/evidence/:caseNo" );   // 소명 화면
    const approvalPage = useMatch( "/approvals/:caseNo" );  // 팀장 결재 화면
    const caseNo = ( alertPage || evidencePage || approvalPage )?.params.caseNo ?? null;

    const empty = question.trim( ) === "";                 // 빈칸만 있으면 묻지 않는다

    // 묻기 : 서버1 이 서버3 답을 받을 때까지 기다린다 ( 보통 3~10초 , 최대 50초 )
    const onAsk = async ( event ) => {
        event.preventDefault( );
        if( empty || sending ){ return; }
        setSending( true );
        setError( "" );
        const askCase = kind === "AUTO" ? caseNo : null;    // 사건 번호는 자동일 때만 보낸다
        try {
            const answer = await askRule( question.trim( ) , kind , askCase );
            setResult( { ...answer , caseNo : askCase } );  // 어느 사건에서 물었는지 답과 같이 둔다
            setOpen( "" );
        } catch( err ){
            // 사건 화면에서 404 면 내가 맡은 사건이 아니다
            setError( askCase && err.response?.status === 404
                ? "내가 맡은 사건이 아니라서 답할 수 없습니다. 규정은 [법률]이나 [은행 업무] 버튼으로 물어 주세요."
                : errorText( err ) );
        } finally {
            setSending( false );
        }
    }

    // 조항 한 줄 펼치기 · 접기
    const onToggle = ( name ) => {
        setOpen( open === name ? "" : name );
    }

    // 예시 누르기 : 질문 칸에 넣고 자동으로 바꾼다 ( 바로 보내지는 않는다 )
    const onExample = ( text ) => {
        setQuestion( text );
        setKind( "AUTO" );
    }

    const laws = result?.laws ?? [ ];

    return (
        <>
            <p className="note rule-note">
                법령과 신입 직원 가이드북(예시 문서)에서 규정을 찾고, 사건 화면에서는 이 거래를 지난 거래와 비교해 줍니다.
                질문은 외부 AI(Gemini)로 보내지므로 고객 이름·계좌번호·전화번호는 쓰지 마세요.
                거래를 물으면 금액과 횟수 같은 숫자만 함께 보내고, 사건 번호는 보내지 않습니다.
            </p>

            {/* 접어 두었다가 누르면 펼쳐진다 */}
            <details className="box rule-guide">
                <summary>사용 방법</summary>
                { GUIDES.map( ( guide ) => (
                    <div key={guide.title}>
                        <b>{guide.title}</b>
                        { guide.examples.map( ( text ) => (
                            <button key={text} type="button" disabled={sending} onClick={ ( ) => { onExample( text ); } }>{text}</button>
                        ) ) }
                    </div>
                ) ) }
                <p>도우미는 판단을 대신하지 않습니다. 결정은 소명과 서류를 함께 보고 하세요.</p>
            </details>

            <form className="box pad" onSubmit={onAsk}>
                <div className="rule-kind" role="group" aria-label="찾을 곳" aria-describedby={hintId}>
                    { KINDS.map( ( item ) => (
                        <button key={item.value} type="button" className={ kind === item.value ? "on" : "" }
                                aria-pressed={ kind === item.value } disabled={sending}
                                onClick={ ( ) => { setKind( item.value ); } }>{item.name}</button>
                    ) ) }
                </div>
                <p id={hintId} className="rule-hint">{ KINDS.find( ( item ) => item.value === kind ).hint }</p>
                {/* 자동으로 물으면 어느 사건을 보고 답하는지 알려 준다 */}
                { kind === "AUTO" ? <p className="rule-hint">{ caseNo ? "지금 보는 사건: " + caseNo : "열린 사건 없음 (규정 질문만 할 수 있어요)" }</p> : null }
                <label className="field">
                    <span>질문</span>
                    <textarea className="textarea" rows="4" maxLength={MAX} value={question} disabled={sending}
                              placeholder="예) 지급정지는 언제 해야 하나요? / 통장을 잃어버린 고객은 어떻게 안내하나요?"
                              onChange={ ( event ) => { setQuestion( event.target.value ); } }></textarea>
                </label>
                <div className="btns g10">
                    <span className="rule-count">{question.length}/{MAX}</span>
                    { sending ? <span className="rule-wait" role="status">답을 찾는 중입니다… (최대 50초)</span> : null }
                    <button type="submit" className="btn sm" disabled={ empty || sending }>묻기</button>
                </div>
                { error ? <p className="error" role="alert">{error}</p> : null }
            </form>

            { result ? (
                <section className="box">
                    <div className="box-head"><h2>답</h2></div>
                    {/* 근거 조항이 없으면 거래를 비교한 답이다 */}
                    { result.caseNo && laws.length === 0 ? (
                        <p className="rule-hint rule-case">
                            물어본 사건: {result.caseNo}<br />
                            위험 등급은 탐지 모델이 정하며 이유는 알려 주지 않습니다. 아래는 지난 거래와 비교한 참고 자료입니다.
                        </p>
                    ) : null }
                    <p className="rule-answer">{result.answer}</p>
                    { laws.length > 0 ? (
                        <div className="rule-laws">
                            <h3>근거 조항 {laws.length}개</h3>
                            <small>AI가 답의 출처로 적은 조항입니다. 답과 원문을 꼭 대조하세요.</small>
                            <ul>
                                { laws.map( ( law ) => {
                                    const name = law.lawName + " " + law.articleNo;
                                    const on = open === name;
                                    return (
                                        <li key={name} className={ on ? "law on" : "law" }>
                                            <button type="button" aria-expanded={on} onClick={ ( ) => { onToggle( name ); } }>
                                                <b>{name}({law.title})</b>
                                                <span>기준일 {law.lawDate}</span>
                                                <span>가까운 정도 {Number( law.score ).toFixed( 2 )}</span>
                                                <i>{ on ? "접기" : "원문 보기" }</i>
                                            </button>
                                            { on ? <div className="law-text">{law.text}</div> : null }
                                        </li>
                                    );
                                } ) }
                            </ul>
                        </div>
                    ) : null }
                </section>
            ) : null }
        </>
    );
}
