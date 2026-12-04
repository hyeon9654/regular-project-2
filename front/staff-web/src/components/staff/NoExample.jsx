// 예시 값이 한 건뿐인 화면에서 다른 번호를 열었을 때
export default function NoExample( props ){
    return (
        <>
            <div className="title-line"><h1>{props.title}</h1><span className="num">{props.no}</span></div>
            <section className="box pad"><p className="gray">이 번호의 예시 값은 없습니다. 서버1 API를 연결하면 조회됩니다.</p></section>
        </>
    );
}
