import "read_mapping.dart";
import "../data/models.dart";
import "../data/sample.dart";
import "../data/session.dart";
import "client.dart";

// 통장 , 거래 내역 , 계좌 개설
class AccountApi {

  final Client connection;
  final bool useServer;
  final Expando<int> balanceRequests = Expando<int>();
  AccountApi({Client? connection, this.useServer = serverReads})
      : connection = connection ?? client;

  // DB2 원본 계좌 목록. GET에서 사본을 생성하지 않는다.
  Future<List<Account>> readAccounts() async {
    if (!useServer) return Sample.accounts;
    final data = await connection.get("/api/customer/accounts");
    return apiList(data).map((value) {
      final row = apiMap(value);
      final frozen = row["frozen"];
      if (frozen != null && frozen is! bool) invalidResponse();
      return Account(id: apiInt(row["accountId"]), no: apiText(row["accountNo"]),
          name: "계좌", balance: null, readOnly: true, frozen: frozen as bool?);
    }).toList();
  }

  Future<void> readBalance(Account account) async {
    if (!account.readOnly) return;
    final ticket = (balanceRequests[account] ?? 0) + 1;
    balanceRequests[account] = ticket;
    account.balance = null;
    account.copyBalance = null;
    account.balanceFromLedger = false;
    account.ledgerBalanceAt = null;
    account.balanceState = "조회 중";
    account.balanceError = "";
    try {
      final row = apiMap(await connection.get(
          "/api/customer/transfers/accounts/${account.id}/balance/copy"));
      if (balanceRequests[account] != ticket) return;
      final copy = CopyBalance(accountId: apiInt(row["accountId"]),
          entryId: apiInt(row["entryId"]), balanceAfter: apiInt(row["balanceAfter"]),
          txNo: apiText(row["txNo"]), occurredAt: apiDate(row["occurredAt"]),
          copiedAt: apiDate(row["copiedAt"]), source: apiText(row["source"]));
      if (copy.accountId != account.id || copy.source != "DB1_COPY") {
        throw ApiError("INVALID_RESPONSE", "사본 응답의 계좌 또는 출처를 확인할 수 없습니다");
      }
      account.copyBalance = copy;
      account.balance = copy.balanceAfter;
      account.balanceState = "사본 잔액";
    } on ApiError catch (e) {
      if (balanceRequests[account] != ticket) return;
      if (e.statusCode != 404 ||
          !["LEDGER_COPY_NOT_FOUND", "RESOURCE_NOT_FOUND"].contains(e.code)) {
        account.balanceState = "조회 실패";
        account.balanceError = e.message;
        if (e.code == "UNAUTHORIZED") rethrow;
        return;
      }
      await _readLedgerBalance(account, ticket);
    }
  }

  Future<void> _readLedgerBalance(Account account, int ticket) async {
    try {
      final row = apiMap(await connection.get(
          "/api/customer/transfers/accounts/${account.id}/balance"));
      if (balanceRequests[account] != ticket) return;
      final amount = apiInt(row["balanceAfter"]);
      if (apiInt(row["accountId"]) != account.id || amount < 0) invalidResponse();
      DateTime? occurredAt;
      if (row["entryId"] == null) {
        // 기존 원장 API는 거래가 없는 소유 계좌에만 빈 원장 식별자와 0을 반환한다.
        if (amount != 0 || row["txNo"] != null || row["occurredAt"] != null) invalidResponse();
      } else {
        if (apiInt(row["entryId"]) <= 0) invalidResponse();
        apiText(row["txNo"]);
        occurredAt = apiDate(row["occurredAt"]);
      }
      account.balance = amount;
      account.ledgerBalanceAt = occurredAt;
      account.balanceFromLedger = true;
      account.balanceState = "원장 잔액";
    } on ApiError catch (error) {
      if (balanceRequests[account] != ticket) return;
      account.balanceState = error.statusCode == 404 && error.code == "RESOURCE_NOT_FOUND"
          ? "계좌 없음" : "조회 실패";
      account.balanceError = error.message;
      if (error.code == "UNAUTHORIZED") rethrow;
    }
  }

  Future<void> readBalances(List<Account> accounts) async {
    for (var i = 0; i < accounts.length; i += 4) {
      await Future.wait(accounts.skip(i).take(4).map(readBalance));
    }
  }

  DateTime? balanceAt([Account? account]) => account?.readOnly == true
      ? account?.copyBalance?.occurredAt ?? account?.ledgerBalanceAt : useServer ? null : Sample.balanceAt;

  Future<List<Deal>> readDeals(Account account, String type, int page, int size) async {
    if (!useServer) {
      return Sample.deals.where((deal) => deal.accountNo == account.no &&
          (type == "전체" || deal.type == type)).skip(page * size).take(size).toList();
    }
    final query = Uri(queryParameters: {"type": type, "page": "$page", "size": "$size"}).query;
    List<dynamic> rows;
    try {
      rows = apiList(await connection.get(
          "/api/customer/transfers/accounts/${account.id}/history?$query"));
    } on ApiError catch (error) {
      if (error.statusCode != 404 || error.code != "RESOURCE_NOT_FOUND") rethrow;
      return _readLedgerDeals(account, type, page, size);
    }
    if (rows.isEmpty && account.balanceFromLedger && account.ledgerBalanceAt != null) {
      return _readLedgerDeals(account, type, page, size);
    }
    return rows.map((row) {
      final deal = dealFromApi(row, account.id);
      if (deal.accountNo != account.no) {
        throw ApiError("INVALID_RESPONSE", "거래내역 응답의 계좌가 선택한 계좌와 다릅니다");
      }
      return deal;
    }).toList();
  }

  Future<List<Deal>> _readLedgerDeals(Account account, String type, int page, int size) async {
    final epoch = Session.authEpoch;
    final deals = <Deal>[];
    final offset = page * size;
    final target = offset + size;
    final batchSize = type == "전체" && target < 100 ? target : 100;
    int? before;
    int matched = 0;
    do {
      final query = Uri(queryParameters: {
        "size": "$batchSize",
        if (before != null) "beforeEntryId": "$before",
      }).query;
      final rows = apiList(await connection.get(
          "/api/customer/transfers/accounts/${account.id}/entries?$query"));
      if (Session.authEpoch != epoch) {
        throw ApiError("SESSION_CHANGED", "인증 상태가 변경되어 이전 내역을 사용하지 않습니다");
      }
      if (rows.length > batchSize) invalidResponse();
      for (final value in rows) {
        final row = apiMap(value);
        final entryId = apiInt(row["entryId"]);
        if (apiInt(row["accountId"]) != account.id || entryId <= 0 ||
            (before != null && entryId >= before)) invalidResponse();
        before = entryId;
        final entryType = apiText(row["entryType"]);
        if (type != "전체" && type != entryType) continue;
        if (matched++ < offset) continue;
        deals.add(Deal(accountId: account.id, ownerId: Session.customerId, accountNo: account.no,
            type: entryType, name: entryType, amount: apiInt(row["amount"]),
            after: apiInt(row["balanceAfter"]), status: "완료",
            txNo: apiText(row["txNo"]), at: apiDate(row["occurredAt"]), fromLedger: true));
        if (deals.length == size) return deals;
      }
      if (rows.length < batchSize) return deals;
    } while (true);
  }

  Future<Deal> readDetail(Deal deal) async {
    if (!useServer || deal.fromLedger || deal.status != "완료" || deal.accountId == null) return deal;
    if (deal.txNo.isEmpty) {
      throw ApiError("INVALID_RESPONSE", "완료 거래의 원본 거래번호가 없습니다");
    }
    final row = await connection.get(
        "/api/customer/transfers/accounts/${deal.accountId}/history/entries/${Uri.encodeComponent(deal.txNo)}");
    final result = dealFromApi(row, deal.accountId!);
    if (result.status != "완료" || result.txNo != deal.txNo || result.accountNo != deal.accountNo) {
      throw ApiError("INVALID_RESPONSE", "거래 상세 응답이 선택한 거래와 다릅니다");
    }
    return result;
  }

  // 4. 받는 계좌 이름 찾기 ( M31 ) , 없으면 null
  Future<Receiver?> findReceiver( String no ) async {
    if( !useServer && isExample ){
      for( final Receiver row in Sample.receivers ){
        if( row.no.replaceAll( "-", "" ) == no.replaceAll( "-", "" ) ){ return row; }      // 줄표는 빼고 비교
      }
      return null;
    }
    try {
      final row = apiMap(await connection.post('/api/customer/transfers/recipients/lookup', {'accountNo': no}));
      final found = _receiver(row);
      if (found.no != no) throw ApiError('INVALID_RESPONSE', '조회한 수신 계좌가 입력한 계좌와 다릅니다');
      return found;
    } on ApiError catch (e) {
      if (e.statusCode == 404 && e.code == 'RESOURCE_NOT_FOUND') return null;
      rethrow;
    }
  }

  // 5. 최근 보낸 계좌 ( M31 )
  Future<List<Receiver>> readRecent() async {
    if( !useServer && isExample ){ return Sample.receivers.take( 2 ).toList(); }
    final rows = apiList(await connection.get('/api/customer/transfers/recipients/recent'));
    if (rows.length > 10) throw ApiError('INVALID_RESPONSE', '최근 계좌 응답을 확인해 주세요');
    final result = rows.map((r) => _receiver(apiMap(r))).toList();
    if (result.map((r) => r.no).toSet().length != result.length) throw ApiError('INVALID_RESPONSE', '중복 수신 계좌 응답입니다');
    return result;
  }

  Receiver _receiver(Map<String, dynamic> row) {
    final no = apiText(row['accountNo']);
    final name = apiText(row['name']);
    if (no.length > 20 || !RegExp(r'^[0-9]+(-[0-9]+)*$').hasMatch(no) || !name.contains('*')) {
      throw ApiError('INVALID_RESPONSE', '수신 계좌 응답을 확인해 주세요');
    }
    return Receiver(no, name);
  }

  // 6. 동결 정보 ( M39 , M41 , M42 , M43 )
  Future<Freeze> readFreeze() async {
    if( isExample ){ return Sample.freeze; }
    final dynamic data = await client.get( "[경로 미정]" );
    return data;
  }

  // 7. 신분증 읽기 ( M13 ) : POST /api/customer/id-cards ( 사진 칸 image , 종류 칸 idType ) → { name , birthDate , issueDate }
  //    서버1 이 구글로 글자를 읽고 주민등록번호 뒷자리를 가린 사진을 10분 보관한다 ( 주민등록번호는 돌려주지 않는다 )
  //    오류 : TEXT_NOT_FOUND , NUMBER_NOT_FOUND ( 다시 찍기 ) , IMAGE_WRONG , FILE_TOO_BIG , READ_FAILED
  Future<IdCard> readIdCard( String photo, String idType ) async {
    final String type = idType == "DRIVER" ? "운전면허증" : "주민등록증";
    if( joinExample ){
      return IdCard( type: type, name: Sample.memberName, birth: Sample.birth, issued: idType == "DRIVER" ? "2019.07.22" : "" );
    }
    final dynamic data = await client.upload( "/api/customer/id-cards", "image", photo, { "idType": idType } );
    return IdCard(
      type: type,
      name: ( data["name"] ?? "" ).toString(),
      birth: dotDate( data["birthDate"] ),
      issued: dotDate( data["issueDate"] ),
    );
  }

  // 서버의 날짜 1990-05-14 를 화면 모양 1990.05.14 로 ( 없으면 빈칸 )
  String dotDate( dynamic text ) {
    return text == null ? "" : text.toString().replaceAll( "-", "." );
  }

  // 8. 신분증 확인 ( M14 맞아요 ) : POST /api/customer/id-cards/confirm → 204
  //    서버2 가 읽은 이름 , 생년월일이 가입한 회원과 같은지 본다
  //    오류 : READ_NOT_FOUND ( 10분 지남 , 다시 찍기 ) , NOT_SAME_PERSON , LEDGER_DOWN
  Future<void> confirmIdCard() async {
    if( joinExample ){ return; }
    await client.post( "/api/customer/id-cards/confirm" );
  }

  // 9. 얼굴 확인 ( M15 ) : POST /api/customer/id-cards/face ( 사진 칸 image ) → 204
  //    서버1 이 신분증 사진과 셀카를 비교한다 ( 셀카는 저장하지 않고 점수만 남긴다 )
  //    오류 : FACE_NOT_FOUND , FACE_NOT_SAME , FACE_TRY_OVER ( 1시간에 5번 ) , FACE_FAILED
  Future<void> sendFace( String photo ) async {
    if( joinExample ){ return; }
    await client.upload( "/api/customer/id-cards/face", "image", photo );
  }

  // 10. 계좌 개설 ( M16 계좌 비밀번호 , M17 간편비밀번호 ) : POST /api/customer/accounts { pin , accountPassword }
  //     → 201 { accountNo , balance } : 바로 만들어짐 → 계좌번호를 돌려준다
  //     → 202 { requestId }           : 원장 서버가 늦어서 접수만 됨 → null 을 돌려준다 ( M18-1 접수 화면에서 checkOpen 으로 묻는다 )
  //     오류 : PIN_MISMATCH , PIN_LOCKED , IDCARD_NOT_DONE , FACE_NOT_DONE ( 10분 지남 , 처음부터 ) , PHOTO_SAVE_FAILED , LEDGER_DOWN
  //            OPEN_IN_PROGRESS ( 409 , 앞서 접수한 개설이 아직 처리 중 )
  //     예시 상태에서는 새 번호를 지어 내 통장 목록 끝에 잔액 0원으로 더한다 ( 홈으로 가면 한 줄 더 보인다 )
  Future<String?> openAccount( OpenForm form ) async {
    if( joinExample ){
      final int next = Sample.accounts.length + 1;
      final String no = "110-702-${ 118250 + next }";
      Sample.accounts.add( Account( id: next, no: no, name: "입출금 통장", balance: 0 ) );
      return no;
    }
    final dynamic data = await connection.post( "/api/customer/accounts", { "pin": form.pin, "accountPassword": form.password } );
    return data["accountNo"]?.toString();             // 202 면 계좌번호 칸이 비어 있다
  }

  // 10-1. 접수한 계좌 개설 확인 ( M18-1 ) : GET /api/customer/accounts/open
  //       → 201 { accountNo } : 다 만들어짐 → 계좌번호 , 202 : 아직 만드는 중 → null
  //       오류 : OPEN_NOT_FOUND ( 404 , 확인할 개설이 없음 ) , LEDGER_BAD_ANSWER · LEDGER_DOWN ( 개설 실패 , 다시 신청 )
  Future<String?> checkOpen() async {
    if( joinExample ){ return null; }
    final dynamic data = await client.get( "/api/customer/accounts/open" );
    return data["accountNo"]?.toString();
  }

  // 11. 계좌 비밀번호 확인 ( M24-1 입금 , M27-1 출금 , M33-1 이체 ) , 틀리면 서버1 이 오류 { code , message } 를 보낸다
  //     확인하는 방식은 팀에서 협의 중 ( 따로 묻는 대신 입금 , 출금 , 이체 요청에 같이 보낼 수도 있다 )
  //     예시 상태에서는 0000 만 틀렸다고 본다 ( 같은 숫자 반복이라 계좌 비밀번호로 정할 수 없는 번호 )
  Future<void> checkPassword( Account account, String password ) async {
    if (account.readOnly || serverReads) throw ApiError("READ_ONLY", "조회 전용 계좌입니다");
    if( isExample ){
      if( password == "0000" ){ throw ApiError( "WRONG_PASSWORD", "계좌 비밀번호가 맞지 않아요. 다시 입력해 주세요." ); }
      return;
    }
    await client.post( "[경로 미정]", { "accountId": account.id, "password": password } );
  }
}

final AccountApi accountApi = AccountApi();
