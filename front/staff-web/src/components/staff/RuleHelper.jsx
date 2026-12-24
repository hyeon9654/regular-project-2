import { useEffect , useId , useRef , useState } from "react";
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

// 사용 방법에 보여 줄 설명과 예시 질문 ( 예시를 누르면 질문 칸에 들어간다 , needCase 면 사건 화면에서만 눌린다 )
const GUIDES = [
    { title : "1. 규정 찾기 · 어느 화면에서나" , text : "법령과 가이드북에서 절차와 기준을 찾아 줍니다." , needCase : false ,
      examples : [ "지급정지는 언제 해야 하나요?" , "고객은 소명을 며칠 안에 내야 하나요?" , "고위험과 저위험은 어떻게 나뉘나요?" ] },
    { title : "2. 거래 비교 · 사건 화면에서만" , text : "지금 보는 거래를 이 계좌의 최근 6개월 거래와 비교해 줍니다." , needCase : true ,
      examples : [ "이 거래는 지난 거래와 무엇이 다른가요?" , "이 받는 계좌로 전에 보낸 적이 있나요?" , "이 거래 직전에 받은 돈이 있나요?" ] }
];

// 도우미가 답할 수 없는 것
const LIMITS = [
    "사기인지, 해제해도 되는지 (직원과 팀장이 결정)" ,
    "이 사건이 고위험이나 저위험이 된 이유 (탐지 모델이 알려 주지 않음)" ,
    "지금 보는 사건이 아닌 다른 사건이나 고객"
];

// 업무 도우미 본문 ( 옆 창 RulePanel 안에 들어간다 ) , 질문을 서버1 → 서버3 에 보내 법령과 업무 가이드북에서 찾은 답과 근거 조항을 받는다
// 질문과 답을 말풍선으로 쌓는다 , 대화방은 사건마다 따로 둔다 ( 사건 화면이 아니면 규정 질문용 방 하나 )
// 아직 화면에만 쌓인다 ( 새로고침하면 사라지고 , AI 는 앞 질문을 모른다 )
export default function RuleHelper( ){

    const hintId = useId( );                               // 버튼 설명의 id ( 한 화면에 도우미가 둘 있어도 겹치지 않게 )
    const [ question , setQuestion ] = useState( "" );    // 입력 중인 질문
    const [ kind , setKind ] = useState( "AUTO" );         // 고른 버튼 ( 처음에는 자동 )
    const [ talks , setTalks ] = useState( [ ] );          // 쌓인 대화 { id , room , question , answer , laws , error } ( 답을 기다리면 answer 가 null )
    const [ open , setOpen ] = useState( "" );             // 펼친 조항 ( 대화 번호 + 조항 이름 , 없으면 빈 글 )
    const [ sending , setSending ] = useState( false );    // 답을 기다리는 중 ( 버튼 연타 막기 )
    const nextId = useRef( 1 );                            // 다음 대화 번호
    const chat = useRef( null );                           // 대화가 쌓이는 칸 ( 맨 아래로 내릴 때 쓴다 )

    // 지금 보는 사건 번호 ( 사건 화면이 아니면 null )
    const alertPage = useMatch( "/alerts/:caseNo" );        // 이상거래 화면
    const evidencePage = useMatch( "/evidence/:caseNo" );   // 소명 화면
    const approvalPage = useMatch( "/approvals/:caseNo" );  // 팀장 결재 화면
    const caseNo = ( alertPage || evidencePage || approvalPage )?.params.caseNo ?? null;

    const room = caseNo ?? "";                             // 지금 대화방 ( 사건 번호 , 없으면 빈 글 )
    const roomTalks = talks.filter( ( talk ) => talk.room === room );    // 지금 방의 대화만
    const empty = question.trim( ) === "";                 // 빈칸만 있으면 묻지 않는다

    // 대화가 늘거나 답이 오거나 방이 바뀌면 맨 아래로 내린다 ( 대화가 없으면 안내가 보이게 맨 위로 )
    useEffect( ( ) => {
        const box = chat.current;
        if( box ){ box.scrollTop = roomTalks.length > 0 ? box.scrollHeight : 0; }
    } , [ talks , room , roomTalks.length ] );

    // 묻기 : 서버1 이 서버3 답을 받을 때까지 기다린다 ( 보통 3~10초 , 최대 50초 )
    const onAsk = async ( ) => {
        if( empty || sending ){ return; }
        const text = question.trim( );
        const id = nextId.current++;
        const askCase = kind === "AUTO" ? caseNo : null;    // 사건 번호는 자동일 때만 보낸다
        // 이 질문의 말풍선만 바꾼다 ( 기다리는 동안 다른 사건으로 옮겨도 답은 물어본 방에 붙는다 )
        const changeTalk = ( values ) => {
            setTalks( ( before ) => before.map( ( talk ) => talk.id === id ? { ...talk , ...values } : talk ) );
        }
        setSending( true );
        setQuestion( "" );
        setTalks( ( before ) => [ ...before , { id , room , question : text , answer : null , laws : [ ] , error : "" } ] );
        try {
            const result = await askRule( text , kind , askCase );
            changeTalk( { answer : result.answer , laws : result.laws ?? [ ] } );
        } catch( err ){
            // 사건 화면에서 404 면 내가 맡은 사건이 아니다
            changeTalk( { error : askCase && err.response?.status === 404
                ? "내가 맡은 사건이 아니라서 답할 수 없습니다. 규정은 [법률]이나 [은행 업무] 버튼으로 물어 주세요."
                : errorText( err ) } );
            setQuestion( text );                            // 다시 물을 수 있게 질문을 되돌려 놓는다
        } finally {
            setSending( false );
        }
    }

    // Enter 는 보내기 , Shift+Enter 는 줄 바꾸기 ( 한글을 조합하는 중의 Enter 는 보내지 않는다 )
    const onKey = ( event ) => {
        if( event.key !== "Enter" || event.shiftKey || event.nativeEvent.isComposing ){ return; }
        event.preventDefault( );
        onAsk( );
    }

    // 새 대화 : 지금 방의 말풍선만 비운다
    const onNew = ( ) => {
        setTalks( ( before ) => before.filter( ( talk ) => talk.room !== room ) );
        setOpen( "" );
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

    return (
        <>
            <div ref={chat} className="rule-chat">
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
                            <span>{guide.text}</span>
                            { guide.examples.map( ( text ) => (
                                <button key={text} type="button" disabled={ sending || ( guide.needCase && !caseNo ) }
                                        onClick={ ( ) => { onExample( text ); } }>{text}</button>
                            ) ) }
                        </div>
                    ) ) }
                    <div>
                        <b>답할 수 없는 것</b>
                        <ul>{ LIMITS.map( ( text ) => <li key={text}>{text}</li> ) }</ul>
                    </div>
                    <p>대화는 화면에 쌓이지만 AI는 앞에서 한 질문을 기억하지 않습니다. 한 번에 한 가지씩, 필요한 내용을 모두 적어 물어 주세요.</p>
                </details>

                {/* 말풍선 : 오른쪽이 직원 질문 , 왼쪽이 도우미 답 */}
                <div className="rule-talks" role="log" aria-label="대화">
                    { roomTalks.map( ( talk ) => (
                        <div key={talk.id} className="rule-talk">
                            <p className="rule-ask">{talk.question}</p>
                            <div className="rule-reply">
                                { talk.error ? <p className="error">{talk.error}</p>
                                    : talk.answer === null ? <p className="rule-wait">답을 찾는 중입니다… (최대 50초)</p>
                                    : <p className="rule-answer">{talk.answer}</p> }
                                { talk.laws.length > 0 ? (
                                    <div className="rule-laws">
                                        <h3>근거 조항 {talk.laws.length}개</h3>
                                        <small>AI가 답의 출처로 적은 조항입니다. 답과 원문을 꼭 대조하세요.</small>
                                        <ul>
                                            { talk.laws.map( ( law ) => {
                                                const name = law.lawName + " " + law.articleNo;
                                                const key = talk.id + " " + name;    // 같은 조항이 다른 답에도 나올 수 있다
                                                const on = open === key;
                                                return (
                                                    <li key={name} className={ on ? "law on" : "law" }>
                                                        <button type="button" aria-expanded={on} onClick={ ( ) => { onToggle( key ); } }>
                                                            <b>{name}({law.title})</b>
                                                            <span>기준일 {law.lawDate}</span>
                                                            <i>{ on ? "접기" : "원문 보기" }</i>
                                                        </button>
                                                        { on ? <div className="law-text">{law.text}</div> : null }
                                                    </li>
                                                );
                                            } ) }
                                        </ul>
                                    </div>
                                ) : null }
                            </div>
                        </div>
                    ) ) }
                </div>
            </div>

            {/* 입력 칸은 늘 맨 아래에 있다 */}
            <form className="rule-form" onSubmit={ ( event ) => { event.preventDefault( ); onAsk( ); } }>
                <div className="rule-kind" role="group" aria-label="찾을 곳" aria-describedby={hintId}>
                    { KINDS.map( ( item ) => (
                        <button key={item.value} type="button" className={ kind === item.value ? "on" : "" }
                                aria-pressed={ kind === item.value } disabled={sending} title={item.hint}
                                onClick={ ( ) => { setKind( item.value ); } }>{item.name}</button>
                    ) ) }
                </div>
                {/* 자동으로 물으면 어느 사건을 보고 답하는지 , 아니면 어디서 찾는지 알려 준다 */}
                <p id={hintId} className="rule-hint">
                    { kind !== "AUTO" ? KINDS.find( ( item ) => item.value === kind ).hint
                        : caseNo ? "지금 보는 사건: " + caseNo : "열린 사건 없음 (규정 질문만 할 수 있어요)" }
                </p>
                <textarea className="textarea" rows="2" maxLength={MAX} value={question} readOnly={sending} aria-label="질문"
                          placeholder={ caseNo ? "예) 이 거래는 지난 거래와 무엇이 다른가요?" : "예) 지급정지는 언제 해야 하나요?" }
                          onKeyDown={onKey}
                          onChange={ ( event ) => { setQuestion( event.target.value ); } }></textarea>
                <div className="btns g10">
                    <button type="button" className="rule-new" disabled={ sending || roomTalks.length === 0 } onClick={onNew}>새 대화</button>
                    <span className="rule-count">{question.length}/{MAX}</span>
                    <button type="submit" className="btn sm" disabled={ empty || sending }>보내기</button>
                </div>
            </form>
        </>
    );
}
