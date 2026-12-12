import { Link } from "react-router-dom";
import { directions } from "../../data/choices";
import { toLeft , toStamp } from "../../utils/time";
import Segment from "../../components/market/Segment";

// 지수 한 줄 ( 방향 , 범위 , 점수 안내 )
function IndexRow( props ){
    const { name , prefix , text , view } = props;   // prefix : 값 이름 앞부분 ( kospi , kosdaq )
    const { form , change , locked } = view;
    return (
        <div className="index-row">
            <b>{name}</b>
            <Segment label={ name + " 방향" } items={directions} value={form[prefix + "Dir"]} disabled={locked} onChange={ ( value ) => { change( prefix + "Dir" , value ); } }></Segment>
            <span className="range">범위 <input className="num-box" aria-label={ name + " 범위 아래" } value={form[prefix + "Lo"]} disabled={locked} onChange={ ( e ) => { change( prefix + "Lo" , e.target.value ); } } /> ~ <input className="num-box" aria-label={ name + " 범위 위" } value={form[prefix + "Hi"]} disabled={locked} onChange={ ( e ) => { change( prefix + "Hi" , e.target.value ); } } /> %</span>
            <span className="tiny">{text}</span>
        </div>
    );
}

// T3 예측 작성 ( 09:00 잠금 )
export default function PredictionDesk( props ){

    const view = props.view;
    const { data , form , left , savedAt , message , change , move , locked , basis } = view;

    // 머리글 앞말 : 임시 저장한 시각 , 없으면 제출한 시각
    let saved = "";
    if( savedAt ){ saved = "임시 저장 " + savedAt + " · "; }
    else if( data.submittedAt ){ saved = "제출 " + toStamp( data.submittedAt ) + " · "; }

    return (
        <main className="market-main">
            <div className="head-line">
                <div><h1>{data.date} 예측</h1><span className="sub">{saved}09:00 전까지 고칠 수 있고, 09:00에 잠깁니다</span></div>
                <span className="lock-time">{ locked ? "잠김" : "잠금까지 " + toLeft( left ) }</span>
            </div>
            <div className="two a">
                <div className="side s14">
                    <section className="card pad20">
                        <h2 className="sm">1. 지수 방향과 등락률 범위</h2>
                        <p className="help">방향은 등락률 0.20% 미만이면 보합입니다. 범위는 실제 등락률이 안에 들면 점수를 받고, 폭 1%p까지는 만점, 넓을수록 깎여 6%p면 0점입니다.</p>
                        <IndexRow name="코스피" prefix="kospi" text={view.kospiText} view={view}></IndexRow>
                        <IndexRow name="코스닥" prefix="kosdaq" text={view.kosdaqText} view={view}></IndexRow>
                    </section>
                    <section className="card pad20">
                        <h2 className="sm">2. 근거 글</h2>
                        <p className="help">왜 이렇게 봤는지 씁니다. 채점 뒤 AI가 이 글과 근거 이슈를 실제 결과와 견줘 피드백합니다.</p>
                        <textarea className="reason" aria-label="근거 글" value={form.reason} disabled={locked} onChange={ ( e ) => { change( "reason" , e.target.value ); } }></textarea>
                    </section>
                </div>
                <aside className="side s14">
                    <section className="card pad20">
                        <h2 className="sm">3. 근거 이슈</h2>
                        <p className="help">이슈 Top 20에서 1~5개를 중요한 순서대로 고릅니다. 1번이 핵심 근거이고, 채점 뒤 AI가 근거마다 실제로 있었던 일인지와 그날 움직임의 이유였는지 평가합니다.</p>
                        <ol className="basis">
                            { basis.map( ( row , index ) => {
                                return (
                                    <li key={row.id}>
                                        <span className="issue-no">{index + 1}</span>
                                        <span className="issue-text"><b>{row.title}</b><small>{ index === 0 ? `이슈 ${row.no}위 · 핵심 근거` : `이슈 ${row.no}위` }</small></span>
                                        <button type="button" className="move" aria-label="위로" disabled={ locked || index === 0 } onClick={ ( ) => { move( index , -1 ); } }>
                                            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="square" aria-hidden="true"><path d="M6 15l6-6 6 6"></path></svg></button>
                                        <button type="button" className="move" aria-label="아래로" disabled={ locked || index === basis.length - 1 } onClick={ ( ) => { move( index , 1 ); } }>
                                            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="square" aria-hidden="true"><path d="M6 9l6 6 6-6"></path></svg></button>
                                    </li>
                                );
                            } ) }
                        </ol>
                        <Link className="go" to="/market/issues">이슈 Top 20에서 더 고르기</Link>
                    </section>
                    <section className="card pad rule">
                        <h2 className="sm">채점 방식</h2>
                        <div>
                            <span>코스피 방향 30, 코스닥 방향 30</span>
                            <span>코스피 범위 20, 코스닥 범위 20 (폭이 넓을수록 감점)</span>
                            <span>다음 거래일 ECOS 값으로 자동 채점하고, 이어서 AI가 근거와 결과를 견줘 피드백</span>
                            <span>09:00 이후에는 고칠 수 없고 기록으로 남음</span>
                        </div>
                    </section>
                    { message ? <p className="error">{message}</p> : null }
                    <div className="save-btns">
                        <button type="button" className="ln-btn" disabled={locked} onClick={view.onSave}>임시 저장</button>
                        <button type="button" className="go-btn" disabled={locked} onClick={view.onSubmit}>제출</button>
                    </div>
                </aside>
            </div>
        </main>
    );
}
