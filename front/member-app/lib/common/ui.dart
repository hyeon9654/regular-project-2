// 화면 부품 묶음을 한곳에서 고르는 파일 ( 모든 화면은 이 파일을 가져다 쓴다 )
//   Flutter 3.50 에서 flutter/material.dart 는 앞으로 없앨 것으로 바뀌어 material_ui 패키지를 쓴다
//   Flutter 가 3.47 보다 옛 버전이면 두 번째 줄을 export "package:flutter/material.dart"; 로 바꾸고
//   pubspec.yaml 의 material_ui 줄을 지운다
export "package:flutter/widgets.dart";
export "package:material_ui/material_ui.dart";
