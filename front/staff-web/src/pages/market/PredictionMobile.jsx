import { Link } from "react-router-dom";
import { directions , flows } from "../../data/choices";
import { toMinute } from "../../utils/time";
import Confidence from "../../components/market/Confidence";
import SectorChips from "../../components/market/SectorChips";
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

// 시나리오 한 줄
function Line( props ){
    const { label , name , view } = props;
    return (
        <label><small>{label}</small><input value={view.form[name]} disabled={view.locked} onChange={ ( e ) => { view.change( name , e.target.value ); } } /></label>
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
                    <div className="between"><span className="name">코스피 외국인</span><Segment className="s34 foreign" label="코스피 외국인" items={flows} value={form.foreign} disabled={locked} onChange={ ( value ) => { change( "foreign" , value ); } }></Segment></div>
                    <div className="sector-row"><b className="up">강세</b><SectorChips label="강세 업종" text="업종 선택" list={form.strong} other={form.weak} disabled={locked} onChange={ ( value ) => { change( "strong" , value ); } }></SectorChips></div>
                    <div className="sector-row"><b className="down">약세</b><SectorChips label="약세 업종" text="업종 선택" list={form.weak} other={form.strong} disabled={locked} onChange={ ( value ) => { change( "weak" , value ); } }></SectorChips></div>
                </section>
                <section className="card lines">
                    <Line label="기본" name="base" view={view}></Line>
                    <Line label="상방" name="upside" view={view}></Line>
                    <Line label="하방" name="downside" view={view}></Line>
                    <label><small>근거 이슈 {basis.length}개 · 1번이 핵심</small><Link to="/market/issues">1 {basis[0].title}</Link></label>
                    <Confidence value={form.confidence} disabled={locked} onChange={ ( value ) => { change( "confidence" , value ); } }></Confidence>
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
