import { useState } from "react";
import { askRule } from "../../api/staffApi";
import { errorText } from "../../api/client";

// 질문 글자 수 한계 ( 서버1 RuleAskRequest 의 @Size(max = 500) 과 같다 )
const MAX = 500;

// 업무 규정 도우미 ( 사원 · 팀장 ) , 질문을 서버1 → 서버3 에 보내 공개 법령에서 찾은 답과 조항을 받는다
// 대화는 기억하지 않는다 ( 새로 물으면 이전 답을 바꿔 보여 준다 )
export default function RuleAsk( ){

    const [ question , setQuestion ] = useState( "" );    // 입력 중인 질문
    const [ result , setResult ] = useState( null );       // 받은 답 { answer , laws } ( 아직 없으면 null )
    const [ open , setOpen ] = useState( "" );             // 펼친 조항 이름 ( 없으면 빈 글 )
    const [ sending , setSending ] = useState( false );    // 답을 기다리는 중 ( 버튼 연타 막기 )
    const [ error , setError ] = useState( "" );

    const empty = question.trim( ) === "";                 // 빈칸만 있으면 묻지 않는다

    // 묻기 : 서버1 이 서버3 답을 받을 때까지 기다린다 ( 보통 3~10초 , 최대 50초 )
    const onAsk = async ( event ) => {
        event.preventDefault( );
        if( empty || sending ){ return; }
        setSending( true );
        setError( "" );
        try {
            setResult( await askRule( question.trim( ) ) );
            setOpen( "" );
        } catch( err ){
            setError( errorText( err ) );
        } finally {
            setSending( false );
        }
    }

    // 조항 한 줄 펼치기 · 접기
    const onToggle = ( name ) => {
        setOpen( open === name ? "" : name );
    }

    const laws = result?.laws ?? [ ];

    return (
        <>
            <div className="title-line"><h1>업무 규정 도우미</h1><span>공개 법령에서 찾은 조항으로 답합니다</span></div>

            <p className="note rule-note">
                공개 법령(통신사기피해환급법)에서 찾아 답합니다. 질문은 외부 AI(Gemini)로 보내지므로
                고객 이름·계좌번호·전화번호 같은 고객 정보나 사건 내용은 쓰지 마세요.
            </p>

            <form className="box pad" onSubmit={onAsk}>
                <label className="field">
                    <span>질문</span>
                    <textarea className="textarea" rows="4" maxLength={MAX} value={question} disabled={sending}
                              placeholder="예) 지급정지는 언제 해야 하나요?"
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
                    <p className="rule-answer">{result.answer}</p>
                    { laws.length > 0 ? (
                        <div className="rule-laws">
                            <h3>찾은 조항 {laws.length}개</h3>
                            <small>검색으로 찾은 조항입니다. 답과 원문을 꼭 대조하세요.</small>
                            <ul>
                                { laws.map( ( law ) => {
                                    const name = law.lawName + " " + law.articleNo;
                                    const on = open === name;
                                    return (
                                        <li key={name} className={ on ? "law on" : "law" }>
                                            <button type="button" aria-expanded={on} onClick={ ( ) => { onToggle( name ); } }>
                                                <b>{name}({law.title})</b>
                                                <span>시행 {law.lawDate}</span>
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
