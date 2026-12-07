// 상태마다 쓰는 색 ( gr 초록 , or 주황 , bl 파랑 , rd 빨강 , gy 회색 )
const colors = {
    "완료" : "gr" , "승인" : "gr" , "해제" : "gr" , "등록" : "gr" , "접속" : "gr" , "일치" : "gr" , "제출됨" : "gr" ,
    "소명요청" : "or" , "결재 대기" : "or" , "시간초과" : "or" ,
    "소명도착" : "bl" , "상신" : "bl" ,
    "동결" : "rd" , "거절" : "rd" , "불일치" : "rd" , "실패" : "rd" ,
    "확인 전" : "gy" , "오탐종결" : "gy" , "미제출" : "gy" , "확인 불가" : "gy" , "종료" : "gy" , "해지" : "gy" , "대기" : "gy"
};

// 상태 표시 : <Tag>완료</Tag> , 색을 직접 정할 때 : <Tag color="or">대기</Tag>
export default function Tag( props ){
    const color = props.color || colors[ props.children ] || "gy";
    return <span className={ "tag " + color }>{props.children}</span>;
}
