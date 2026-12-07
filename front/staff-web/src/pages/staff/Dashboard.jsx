import { useEffect , useState } from "react";
import { Link } from "react-router-dom";
import { read } from "../../api/staffApi";
import Tag from "../../components/Tag";

// S3 내 업무 대시보드 ( 사원 )
export default function Dashboard( ){

    // 1. 화면에 보여 줄 값
    const [ data , setData ] = useState( null );

    // 2. 화면이 처음 열릴 때 한 번 조회
    useEffect( ( ) => {
        const 조회 = async ( ) => {
            const response = await read( "dashboard" );
            setData( response );
        };
        조회( );
    } , [ ] );

    // 3. 조회가 끝나기 전에는 그리지 않는다
    if( data === null ){ return null; }

    return (
        <>
            <div className="title-line"><h1>내 업무</h1><span className="num">{data.now}</span></div>
            <div className="kpi">
                { data.counts.map( ( row ) => {
                    return <Link key={row.name} to={row.to}><span>{row.name}</span><b className="num">{row.value}</b><small>{row.note}</small></Link>;
                } ) }
            </div>
            <div className="cols">
                <section className="box w3">
                    <div className="box-head"><h2>처리할 사건</h2><span>기한 순</span></div>
                    <table className="table">
                        <thead><tr><th>사건번호</th><th>회원</th><th>단계</th><th>기한</th><th className="right">다음 할 일</th></tr></thead>
                        <tbody>
                            { data.cases.map( ( row ) => {
                                return (
                                    <tr key={row.caseNo}>
                                        <td className="num">{row.caseNo}</td>
                                        <td>{row.member}</td>
                                        <td><Tag>{row.stage}</Tag></td>
                                        <td className="num">{row.deadline}</td>
                                        <td className="right"><Link className="link" to={row.to}>{row.next}</Link></td>
                                    </tr>
                                );
                            } ) }
                        </tbody>
                    </table>
                </section>
                <section className="box w2">
                    <div className="box-head"><h2>자동화 작업</h2><span>서버3</span></div>
                    <ul className="job-list">
                        { data.jobs.map( ( row ) => {
                            return (
                                <li className="row job" key={row.name}>
                                    <span className="name"><b>{row.name}</b><small className="num">{row.note}</small></span>
                                    <Tag>{row.state}</Tag>
                                </li>
                            );
                        } ) }
                    </ul>
                </section>
            </div>
        </>
    );
}
