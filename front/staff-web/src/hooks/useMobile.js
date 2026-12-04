import { useEffect , useState } from "react";

// 화면 폭이 640px 이하인지 알려 주는 함수
// 이름이 use 로 시작하는 함수는 안에서 useState , useEffect 를 쓸 수 있다 ( 사용자 정의 훅 )
export default function useMobile( ){

    const query = "(max-width: 640px)";
    const [ mobile , setMobile ] = useState( window.matchMedia( query ).matches );

    useEffect( ( ) => {
        // 1. 화면 폭이 바뀔 때마다 다시 확인
        const media = window.matchMedia( query );
        const onChange = ( e ) => { setMobile( e.matches ); }
        media.addEventListener( "change" , onChange );
        // 2. 화면이 사라질 때 확인을 멈춘다
        return ( ) => { media.removeEventListener( "change" , onChange ); }
    } , [ ] );

    return mobile;
}
