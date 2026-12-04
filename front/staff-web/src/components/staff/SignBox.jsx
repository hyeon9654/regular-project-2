import { useRef , useState } from "react";

// 마우스로 그리는 서명 칸 ( onChange : 서명 그림을 글자( data:image/png... )로 돌려준다 , 지우면 빈 글자 )
export default function SignBox( props ){

    const canvasRef = useRef( null );     // 그림판( canvas ) 마크업
    const drawing = useRef( false );      // 마우스를 누르고 있는지 ( 화면을 다시 그릴 일이 아니라서 useRef )
    const [ empty , setEmpty ] = useState( true );

    // 마우스 위치를 그림판 안 위치로 바꾸기
    const getPoint = ( e ) => {
        const area = canvasRef.current.getBoundingClientRect( );
        return { x : e.clientX - area.left , y : e.clientY - area.top };
    }

    // 1. 누르면 그리기 시작
    const start = ( e ) => {
        const canvas = canvasRef.current;
        // 처음 그릴 때 그림판 크기를 화면에 보이는 크기와 같게 맞춘다
        if( empty ){
            canvas.width = canvas.clientWidth;
            canvas.height = canvas.clientHeight;
        }
        const pen = canvas.getContext( "2d" );
        const point = getPoint( e );
        pen.lineWidth = 2;
        pen.strokeStyle = "#111827";
        pen.beginPath( );
        pen.moveTo( point.x , point.y );
        drawing.current = true;
        setEmpty( false );
    }

    // 2. 누른 채 움직이면 선 긋기
    const move = ( e ) => {
        if( drawing.current === false ){ return; }
        const pen = canvasRef.current.getContext( "2d" );
        const point = getPoint( e );
        pen.lineTo( point.x , point.y );
        pen.stroke( );
    }

    // 3. 떼면 끝 , 그린 그림을 부모에게 알린다
    const end = ( ) => {
        if( drawing.current === false ){ return; }
        drawing.current = false;
        if( props.onChange ){ props.onChange( canvasRef.current.toDataURL( "image/png" ) ); }
    }

    // 4. 지우고 다시 그리기
    const clear = ( ) => {
        const canvas = canvasRef.current;
        canvas.getContext( "2d" ).clearRect( 0 , 0 , canvas.width , canvas.height );
        setEmpty( true );
        if( props.onChange ){ props.onChange( "" ); }
    }

    return (
        <div className="sign">
            { empty ? <span>[서명]</span> : null }
            <canvas ref={canvasRef} onMouseDown={start} onMouseMove={move} onMouseUp={end} onMouseLeave={end}></canvas>
            { empty ? null : <button type="button" onClick={clear}>지우기</button> }
        </div>
    );
}
