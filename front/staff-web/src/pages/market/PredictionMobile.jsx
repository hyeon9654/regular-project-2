import { Link } from "react-router-dom";
import { directions } from "../../data/choices";
import { toMinute } from "../../utils/time";
import Segment from "../../components/market/Segment";

// 지수 한 상자
function IndexBox( props ){
    const { name , prefix , text , view } = props;
    const { form , change , locked } = view;
    return (
        <section className="card box12">
            <div className="between base"><span className="name">{name}</span><span className="tiny">{text}</span></div>
            <Segment className="s34" label={ name + " 방향" } items={directions} value={form[prefix + "Dir"]} disabled={locked} onChange={ ( value ) => { change( prefix + "Dir" , value ); } }></Segment>
            <span className="range">범위 <input className="num-box" aria-label={ name + " 범위 아래" } value={form[prefix + "Lo"]} disabled={locked} onChange={ ( e ) => { change( prefix + "Lo" , e.target.value ); } } /> ~ <input className="num-box" aria-label={ name + " 범위 위" } value={form[prefix + "Hi"]} disabled={locked} onChange={ ( e ) => { change( prefix + "Hi" , e.target.value ); } } /> %</span>
        </section>
    );
}

// T8 예측 작성 ( 휴대폰 )
export default function PredictionMobile( props ){

    const view = props.view;
    const { data , form , left , message , change , locked , basis } = view;

    return (
        <div className="phone">
            <header className="phone-head sub">
                <div className="back">
                    <Link to="/market" aria-label="오늘로"><svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="square" aria-hidden="true"><path d="M15 5l-7 7 7 7"></path></svg></Link>
                    {/* 11.27 (금) 에서 요일은 뺀다 */}
                    <h1>{data.date.split( " " )[0]} 예측</h1>
                </div>
                <span className="lock">{ locked ? "잠김" : "잠금까지 " + toMinute( left ) }</span>
            </header>
            <main className="phone-main s10">
                <IndexBox name="코스피" prefix="kospi" text={view.kospiText} view={view}></IndexBox>
                <IndexBox name="코스닥" prefix="kosdaq" text={view.kosdaqText} view={view}></IndexBox>
                <section className="card box12">
                    <span className="name">근거 글</span>
                    <textarea className="reason" aria-label="근거 글" value={form.reason} disabled={locked} onChange={ ( e ) => { change( "reason" , e.target.value ); } }></textarea>
                </section>
                <section className="card lines">
                    <div><small>근거 이슈 {basis.length}개 · 1번이 핵심</small><span>{ basis.length === 0 ? "아직 고르지 않음" : "1 " + basis[0].title }</span></div>
                    <Link className="pick" to="/market/issues">이슈 Top 20에서 고르기</Link>
                </section>
                { message ? <p className="error">{message}</p> : null }
            </main>
            <div className="phone-save">
                <button type="button" className="ln-btn" disabled={locked} onClick={view.onSave}>임시 저장</button>
                <button type="button" className="go-btn" disabled={locked} onClick={view.onSubmit}>제출</button>
            </div>
        </div>
    );
}
