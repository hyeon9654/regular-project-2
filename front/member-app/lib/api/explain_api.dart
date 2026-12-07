import "../data/models.dart";
import "../data/sample.dart";
import "../data/session.dart";
import "client.dart";

// 소명서류 ( 주소와 값 이름은 팀이 정하기 전이라 [경로 미정] 으로 두었다 )
class ExplainApi {

  // 1. 소명서류 내기 ( M43 )
  Future<void> submit( ExplainForm form ) async {
    if( isExample ){
      Sample.explain = Sample.checking( "EX-20261126-0031", form.files.length );
      Sample.readCount = 0;
      Session.submitted = true;
      return;
    }
    await client.post( "[경로 미정]", { } );
    Session.submitted = true;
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
