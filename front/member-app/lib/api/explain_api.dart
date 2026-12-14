import "package:http/http.dart" as http;

import "../data/models.dart";
import "../data/sample.dart";
import "../data/session.dart";
import "client.dart";

const bool useServerExplanations = bool.fromEnvironment("SERVER_EXPLANATIONS", defaultValue: !isExample);

class ExplanationCase {
  final String caseNo;
  final String stage;
  final DateTime? deadline;
  final bool canSubmit;
  final String? explanationNo;
  final int fileCount;

  ExplanationCase.fromJson(Map<String, dynamic> json)
      : caseNo = json["caseNo"] as String,
        stage = json["stage"] as String,
        deadline = DateTime.tryParse(json["deadline"] as String? ?? ""),
        canSubmit = json["canSubmit"] as bool,
        explanationNo = json["explanationNo"] as String?,
        fileCount = json["fileCount"] as int;
}

class ExplainApi {

  Future<List<ExplanationCase>> cases() async {
    final response = await client.get("/api/customer/explanations") as List;
    return response.map((item) => ExplanationCase.fromJson(item as Map<String, dynamic>)).toList();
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
