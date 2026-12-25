import { useEffect , useRef , useState } from "react";
import RuleHelper from "./RuleHelper";

// 업무 도우미 옆 창 ( 직원 화면 틀 StaffLayout 에 한 번만 둔다 )
// 닫아도 지우지 않고 숨기기만 해서 , 다른 메뉴로 옮기거나 다시 열어도 질문과 답이 남는다
export default function RulePanel( ){

    const [ open , setOpen ] = useState( false );    // 옆 창이 열려 있나
    const openButton = useRef( null );               // 여는 버튼 ( 닫으면 커서를 돌려준다 )
    const panel = useRef( null );                    // 옆 창 ( 열면 질문 칸에 커서를 둔다 )

    // 열리면 질문 칸에 커서를 둔다
    useEffect( ( ) => {
        if( open ){ panel.current?.querySelector( "textarea" )?.focus( ); }
    } , [ open ] );

    const onClose = ( ) => {
        setOpen( false );
        // 버튼이 다시 보인 뒤에 커서를 옮긴다
        setTimeout( ( ) => { openButton.current?.focus( ); } , 0 );
    }

    return (
        <>
            <button type="button" ref={openButton} className="rule-open" hidden={open} aria-expanded={open}
                    aria-controls="rule-panel" onClick={ ( ) => { setOpen( true ); } }>업무 도우미</button>
            <aside id="rule-panel" ref={panel} className="rule-panel" hidden={!open} aria-label="업무 도우미"
                   onKeyDown={ ( event ) => { if( event.key === "Escape" ){ onClose( ); } } }>
                <div className="rule-panel-head">
                    <h2>업무 도우미</h2>
                    <button type="button" onClick={onClose}>닫기</button>
                </div>
                <div className="rule-panel-body"><RuleHelper shown={open}></RuleHelper></div>
            </aside>
        </>
    );
}
