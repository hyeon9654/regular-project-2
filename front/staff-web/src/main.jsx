// 1. 리액트 라이브러리 최초 렌더링(그리기)하는 함수
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router-dom";
import App from "./App.jsx";
import "./css/common.css";
import "./css/staff.css";
import "./css/market.css";

// 2. index.html 에서 root 마크업 가져오기
const root = document.querySelector( "#root" );
// 3. 가져온 root 마크업을 createRoot 함수에 전달함
const create = createRoot( root );
// 4. 최초로 화면을 그리기 할 컴포넌트 렌더링 ( 주소로 화면을 바꾸므로 BrowserRouter 로 감싼다 )
create.render( <BrowserRouter><App></App></BrowserRouter> );
