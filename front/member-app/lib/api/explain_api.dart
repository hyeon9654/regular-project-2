import "package:http/http.dart" as http;

import "../data/models.dart";
import "../data/sample.dart";
import "../data/session.dart";
import "client.dart";
import "read_mapping.dart";

const bool useServerExplanations = bool.fromEnvironment("SERVER_EXPLANATIONS", defaultValue: !isExample || serverReads);

class ExplanationCase {
  final String caseNo;
  final String stage;
  final DateTime? deadline;
  final bool _submissionOpen;
  final String? explanationNo;
  final int fileCount;
  final String? analysisStatus;

  ExplanationCase.fromJson(Map<String, dynamic> json)
      : caseNo = json["caseNo"] as String,
        stage = json["stage"] as String,
        deadline = DateTime.tryParse(json["deadline"] as String? ?? ""),
        _submissionOpen = json["canSubmit"] as bool,
        explanationNo = json["explanationNo"] as String?,
        fileCount = json["fileCount"] as int,
        analysisStatus = json["analysisStatus"] as String?;

  bool get awaitingExplanation => stage == "소명요청" || stage == "재소명요청";
  bool get canSubmit => awaitingExplanation && _submissionOpen;
  String get displayStage {
    if (stage == "해제승인·처리대기") return "해제 승인 · 원장 처리 대기";
    if (stage == "동결유지") return "동결 유지 승인";
    if (stage == "소명도착" && (analysisStatus == "QUEUED" || analysisStatus == "RUNNING")) {
      return "소명 접수 · 서류 분석 중";
    }
    return stage;
  }
}

class ExplanationCaseDetail {
  final ExplanationCase incident;
  final DetectedTrade trade;
  final List<({String stage, DateTime occurredAt})> history;

  ExplanationCaseDetail(this.incident, this.trade, this.history);
}

class DetectedTrade {
  final String requestNo;
  final String requestType;
  final String amount;
  final String status;
  final String accountNo;
  final DateTime requestedAt;

  DetectedTrade.fromJson(Map<String, dynamic> json)
      : requestNo = apiText(json["requestNo"]),
        requestType = apiText(json["requestType"]),
        amount = apiText(json["amount"]),
        status = apiText(json["status"]),
        accountNo = apiText(json["accountNo"]),
        requestedAt = apiDate(json["requestedAt"]);
}

class ExplainApi {

  Future<List<ExplanationCase>> cases() async {
    final response = await client.get("/api/customer/explanations") as List;
    return response.map((item) => ExplanationCase.fromJson(item as Map<String, dynamic>)).toList();
  }

  Future<ExplanationCaseDetail> caseDetail(String caseNo) async {
    final response = apiMap(await client.get("/api/customer/explanations/${Uri.encodeComponent(caseNo)}"));
    return ExplanationCaseDetail(
      ExplanationCase.fromJson(apiMap(response["incident"])),
      DetectedTrade.fromJson(apiMap(response["trade"])),
      apiList(response["history"]).map((item) {
        final row = apiMap(item);
        return (stage: apiText(row["stage"]), occurredAt: apiDate(row["occurredAt"]));
      }).toList(),
    );
  }

  // 1. 소명서류 내기 ( M43 )
  Future<void> submit( ExplainForm form, {String? caseNo} ) async {
    if( !useServerExplanations ){
      Sample.explain = Sample.checking( "EX-20261126-0031", form.files.length );
      Sample.readCount = 0;
      Session.submitted = true;
      return;
    }
    if (caseNo == null || form.files.any((file) => file.bytes == null)) {
      throw ApiError("INVALID_INPUT", "사건과 첨부할 파일을 선택해 주세요.");
    }
    await client.postMultipart("/api/customer/incidents/${Uri.encodeComponent(caseNo)}/explanations", {
      "relationship": form.relation,
      "narrative": form.text,
      "agreed": form.agreed.toString(),
    }, [
      for (final file in form.files)
        http.MultipartFile.fromBytes("files", file.bytes!, filename: file.name),
    ]);
  }

  // 2. 다시 소명하기 ( M47 )
  Future<void> submitAgain( String oldNo, ExplainForm form ) async {
    if( isExample ){
      Sample.explain = Sample.checking( "EX-20261127-0003", form.files.length );
      Sample.readCount = 0;
      return;
    }
    await client.post( "[경로 미정]", { } );
  }

  // 3. 진행 상태 ( M45 , M46 )
  Future<Explain> readProgress() async {
    if( isExample ){
      if( !Session.submitted ){ return Sample.notYet(); }
      // 예시 : 서류를 낸 뒤 두 번째로 열면 거부된 것으로 본다 ( 재소명 화면까지 볼 수 있게 )
      Sample.readCount++;
      if( Sample.readCount > 1 ){ Sample.explain = Sample.refused( Sample.explain.no, Sample.explain.fileCount ); }
      return Sample.explain;
    }
    final dynamic data = await client.get( "[경로 미정]" );
    return data;
  }
}

final ExplainApi explainApi = ExplainApi();
