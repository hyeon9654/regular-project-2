import "package:fink_app/api/explain_api.dart";
import "package:flutter_test/flutter_test.dart";

ExplanationCase incident(String stage, {required bool canSubmit, String? analysisStatus}) {
  return ExplanationCase.fromJson({
    "caseNo": "MK-20261214-0558C",
    "stage": stage,
    "riskLevel": "저위험",
    "canSubmit": canSubmit,
    "fileCount": 0,
    "analysisStatus": analysisStatus,
  });
}

void main() {
  test("소명요청인 저위험 사건도 제출 화면과 제출 동작을 사용한다", () {
    final item = incident("소명요청", canSubmit: true);
    expect(item.stage, "소명요청");
    expect(item.canSubmit, isTrue);
  });

  test("기한이 지난 요청은 소명 화면에서 제출이 비활성화된다", () {
    final item = incident("소명요청", canSubmit: false);
    expect(item.stage, "소명요청");
    expect(item.canSubmit, isFalse);
  });

  test("재소명요청도 기한 내에 다시 제출할 수 있다", () {
    expect(incident("재소명요청", canSubmit: true).canSubmit, isTrue);
    expect(incident("재소명요청", canSubmit: false).canSubmit, isFalse);
  });

  test("서버가 제출 불가로 판정한 사건의 단계와 제출 불가를 보존한다", () {
    for (final stage in ["탐지", "동결해제", "소명도착"]) {
      final item = incident(stage, canSubmit: false);
      expect(item.stage, stage);
      expect(item.canSubmit, isFalse);
    }
  });

  test("제출 가능 여부는 과거 단계 필터 대신 서버 판정을 사용한다", () {
    expect(incident("탐지", canSubmit: true).canSubmit, isTrue);
    expect(incident("탐지", canSubmit: false).canSubmit, isFalse);
  });

  test("분석 상태, 기한초과, 원장 해제 대기를 구분한다", () {
    expect(incident("소명도착", canSubmit: false, analysisStatus: "RUNNING").displayStage,
        "소명 접수 · 서류 분석 중");
    expect(incident("기한초과", canSubmit: false).displayStage, "기한초과");
    expect(incident("해제승인·처리대기", canSubmit: false).displayStage, "해제 승인 · 원장 처리 대기");
  });
}
