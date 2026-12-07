import { Link } from "react-router-dom";
import { directions , flows } from "../../data/choices";
import { toMinute } from "../../utils/time";
import Confidence from "../../components/market/Confidence";
import SectorChips from "../../components/market/SectorChips";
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

// 시나리오 한 칸
function Scenario( props ){
    const { label , name , view } = props;
    return (
        <label className="scenario"><span>{label}</span>
            <textarea value={view.form[name]} disabled={view.locked} onChange={ ( e ) => { view.change( name , e.target.value ); } }></textarea></label>
    );
}

// T3 예측 작성 ( 09:00 잠금 )
export default function PredictionDesk( props ){

    const view = props.view;
    const { data , form , left , savedAt , message , change , move , locked , basis } = view;

    return (
        <main className="market-main">
            <div className="head-line">
                <div><h1>{data.date} 예측</h1><span className="sub">임시 저장 {savedAt} · 09:00 전까지 고칠 수 있고, 09:00에 잠깁니다</span></div>
                <span className="lock-time">{ locked ? "잠김" : "잠금까지 " + toMinute( left ) }</span>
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
                        <h2 className="sm">2. 업종과 코스피 외국인 수급</h2>
                        <p className="help">KRX 코스피 업종 24개 중에서 강세와 약세를 하나 이상씩 고릅니다. 강세로 고른 업종이 코스피보다 많이 오르면 적중, 약세는 그 반대입니다.</p>
                        <div className="sector-row"><b className="up">강세</b><SectorChips label="강세 업종" text="업종 추가" list={form.strong} other={form.weak} disabled={locked} onChange={ ( value ) => { change( "strong" , value ); } }></SectorChips></div>
                        <div className="sector-row"><b className="down">약세</b><SectorChips label="약세 업종" text="업종 추가" list={form.weak} other={form.strong} disabled={locked} onChange={ ( value ) => { change( "weak" , value ); } }></SectorChips></div>
                        <div className="foreign-row"><b>코스피 외국인</b><Segment label="코스피 외국인" items={flows} value={form.foreign} disabled={locked} onChange={ ( value ) => { change( "foreign" , value ); } }></Segment></div>
                    </section>
                    <section className="card pad20">
                        <h2 className="sm">3. 시나리오 3개</h2>
                        <Scenario label="기본 (가장 가능성 높음)" name="base" view={view}></Scenario>
                        <Scenario label="상방" name="upside" view={view}></Scenario>
                        <Scenario label="하방" name="downside" view={view}></Scenario>
                    </section>
                </div>
                <aside className="side s14">
                    <section className="card pad20">
                        <h2 className="sm">4. 근거 이슈와 확신도</h2>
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
                        <Confidence value={form.confidence} disabled={locked} onChange={ ( value ) => { change( "confidence" , value ); } }></Confidence>
                    </section>
                    <section className="card pad rule">
                        <h2 className="sm">채점 방식</h2>
                        <div>
                            <span>코스피 방향 30, 코스닥 방향 10</span>
                            <span>코스피 범위 15, 코스닥 범위 10 (폭이 넓을수록 감점)</span>
                            <span>코스피 외국인 수급 15</span>
                            <span>업종 20 (맞힌 업종 수에 비례)</span>
                            <span>다음 거래일 ECOS·KRX 값으로 자동 채점, 업종 값 출처는 한국거래소 통계정보</span>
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
