import "package:flutter/foundation.dart";
import "package:google_mlkit_face_detection/google_mlkit_face_detection.dart";
import "camera.dart";

// M15 셀카를 서버1 에 보내기 전에 휴대폰에서 먼저 보는 얼굴 확인 ( 구글 ML Kit , 휴대폰 안에서만 돌고 사진을 밖으로 보내지 않는다 )
//   얼굴이 한 명 , 정면 ( 좌우 · 위아래 20 도 안 ) , 두 눈을 뜬 상태여야 통과
//   같은 사람인지는 서버1 ( AWS Rekognition ) 이 본다. 여기서는 다시 찍게 할 사진만 미리 거른다
class FaceCheck {
  static const double maxTurn = 20;        // 고개를 돌려도 되는 각도 ( 도 )
  static const double minEyeOpen = 0.4;    // 눈을 떴다고 볼 확률 ( 0 ~ 1 )

  // 사진의 문제를 돌려준다 ( 문제가 없으면 빈칸 )
  //   웹 ( 크롬 ) 과 예시 사진은 ML Kit 를 쓸 수 없어 건너뛴다
  //   ML Kit 가 사진을 읽지 못하면 막지 않고 서버1 에 맡긴다
  Future<String> problem( String photo ) async {
    if( kIsWeb || photo == examplePhoto ){ return ""; }
    final FaceDetector detector = FaceDetector(
      options: FaceDetectorOptions(
        enableClassification: true,                    // 눈 뜬 확률을 받는다
        performanceMode: FaceDetectorMode.accurate,     // 한 장만 보므로 정확한 쪽
      ),
    );
    try {
      final List<Face> faces = await detector.processImage( InputImage.fromFilePath( photo ) );
      if( faces.isEmpty ){ return "얼굴이 보이지 않아요. 네모 안에 얼굴을 맞춰 다시 찍어 주세요"; }
      if( faces.length > 1 ){ return "한 사람만 나오게 다시 찍어 주세요"; }
      final Face face = faces.first;
      if( tooTurned( face.headEulerAngleY ) || tooTurned( face.headEulerAngleX ) ){ return "정면을 보고 다시 찍어 주세요"; }
      if( eyeClosed( face.leftEyeOpenProbability ) || eyeClosed( face.rightEyeOpenProbability ) ){ return "눈을 뜨고 다시 찍어 주세요"; }
      return "";
    } catch( e ) {
      return "";
    } finally {
      await detector.close();
    }
  }

  // 고개를 너무 돌렸는지 ( 각도를 모르면 통과 )
  bool tooTurned( double? angle ) {
    return angle != null && angle.abs() > maxTurn;
  }

  // 눈을 감았는지 ( 확률을 모르면 통과 )
  bool eyeClosed( double? open ) {
    return open != null && open < minEyeOpen;
  }
}

final FaceCheck faceCheck = FaceCheck();
