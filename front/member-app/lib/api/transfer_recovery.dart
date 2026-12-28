import 'dart:convert';
import 'dart:math';
import 'package:flutter/foundation.dart';
import '../data/models.dart';
import '../data/session.dart';
import 'transfer_request.dart';
import 'account_api.dart';
import 'client.dart';
import 'read_mapping.dart';

final TransferRecoveryStore transferRecoveryStore =
    MemoryTransferRecoveryStore();
final Expando<Map<String, Future<TransferAttempt>>> _coordinators = Expando();

class TransferRecovery {
  final Client connection;
  final TransferRecoveryStore store;
  final AccountApi queries;
  final bool writesAllowed;
  // 같은 저장소를 사용하는 화면/서비스가 재생성되어도 한 요청의 작업은 공유한다.
  Map<String, Future<TransferAttempt>> get _running =>
      _coordinators[store] ??= {};

  TransferRecovery(
      {Client? connection, TransferRecoveryStore? store, AccountApi? queries,
      bool enableWrites = false})
      : connection = connection ?? client,
        store = store ?? transferRecoveryStore,
        queries = queries ?? AccountApi(useServer: true, connection: connection),
        writesAllowed = enableWrites && _secureEndpoint((connection ?? client).url);

  static bool _secureEndpoint(String url) {
    final endpoint = url.isEmpty && kIsWeb ? Uri.base : Uri.tryParse(url);
    if (endpoint == null || endpoint.host.isEmpty || endpoint.userInfo.isNotEmpty) return false;
    return endpoint.scheme == 'https' ||
        (endpoint.scheme == 'http' &&
            {'localhost', '127.0.0.1', '::1'}.contains(endpoint.host));
  }

  // 테스트 코드에서 명시한 루프백 fixture에만 사용한다. 운영 URL은 허용하지 않는다.
  TransferRecovery.isolated(
      {required this.connection, required this.store, AccountApi? queries})
      : queries =
            queries ?? AccountApi(useServer: true, connection: connection),
        writesAllowed = true {
    final uri = Uri.parse(connection.url);
    if (uri.scheme != 'http' ||
        uri.host != '127.0.0.1' ||
        uri.port < 1024 ||
        uri.port == 8080 ||
        uri.userInfo.isNotEmpty ||
        uri.path.isNotEmpty ||
        uri.hasQuery ||
        uri.hasFragment) {
      throw ArgumentError('Only a disposable loopback fixture is allowed');
    }
  }

  String get owner {
    final member = Session.customerId;
    if (member == null) throw ApiError('AUTH_REQUIRED', '같은 회원으로 다시 로그인해 주세요');
    return '${connection.url}|CUSTOMER:$member';
  }

  String makeRequestNo() {
    final random = Random.secure();
    return 'RQ-${base64Url.encode(List.generate(16, (_) => random.nextInt(256))).replaceAll('=', '')}';
  }

  Future<TransferAttempt> _locked(
      String scope, String key, Future<TransferAttempt> Function() action) {
    if (owner != scope)
      throw ApiError('SESSION_CHANGED', '회원이 변경되어 작업을 중단했습니다');
    final lock = '$scope|$key';
    final previous = _running[lock];
    if (previous != null) return previous;
    late Future<TransferAttempt> task;
    task = Future.sync(action).whenComplete(() {
      if (identical(_running[lock], task)) _running.remove(lock);
    });
    _running[lock] = task;
    return task;
  }

  Future<void> _save(TransferAttempt attempt) async {
    try {
      await store.save(attempt);
    } catch (_) {
      throw ApiError('RECOVERY_STORE_FAILED',
          '거래 원본 또는 결과를 안전하게 보관하지 못했습니다. 전송을 반복하지 마세요');
    }
  }

  void _sameSession(String scope, int epoch) {
    if (Session.authEpoch != epoch || owner != scope) {
      throw ApiError('SESSION_CHANGED', '인증 상태가 변경되었습니다. 같은 회원으로 다시 확인해 주세요');
    }
  }

  Future<TransferAttempt?> stored(String requestNo) async {
    validateRequestNo(requestNo);
    final scope = owner;
    if (await store.belongsToAnotherOwner(scope, requestNo)) {
      throw ApiError('MEMBER_MISMATCH', '현재 회원의 요청이 아닙니다');
    }
    final result = await store.read(scope, requestNo);
    if (owner != scope) throw ApiError('SESSION_CHANGED', '회원이 변경되었습니다');
    return result;
  }

  Future<List<TransferAttempt>> pending() async {
    final scope = owner;
    final rows = await store.list(scope);
    if (owner != scope) throw ApiError('SESSION_CHANGED', '회원이 변경되었습니다');
    return rows.where((row) => !row.isFinal && !row.notAccepted).toList();
  }

  // 화면은 이 결과를 보관하고 submit에 넘긴다. 재진입 시 같은 계좌의 미확정 원본을 재사용한다.
  Future<TransferAttempt> prepare(
      {required int accountId,
      required String requestType,
      required String amount,
      String? toAccountNo,
      String? depositReference,
      bool preview = false,
      String? draftRequestNo}) {
    final scope = owner;
    return _locked(scope, '${preview ? 'preview' : 'prepare'}:$accountId', () async {
      final epoch = Session.authEpoch;
      final candidate = TransferOriginal(
          requestNo: 'validate-only',
          accountId: accountId,
          requestType: requestType,
          amount: amount,
          toAccountNo: toAccountNo,
          depositReference: depositReference);
      final rows = await store.list(scope);
      _sameSession(scope, epoch);
      final accountRows = rows.where((row) => row.accountId == accountId && !row.isFinal);
      final pending = accountRows.where((row) => !row.notAccepted).firstOrNull ??
          accountRows.where((row) => row.original?.sameContent(candidate) == true).firstOrNull;
      if (pending != null) {
        if (pending.original?.sameContent(candidate) == true) return pending;
        throw ApiError('UNRESOLVED_TRANSACTION', '이 계좌의 미확정 요청을 먼저 확인해 주세요');
      }
      final original = TransferOriginal(
          requestNo: draftRequestNo ?? makeRequestNo(),
          accountId: accountId,
          requestType: requestType,
          amount: amount,
          toAccountNo: toAccountNo,
          depositReference: depositReference);
      final attempt = TransferAttempt(
          owner: scope,
          requestNo: original.requestNo,
          accountId: accountId,
          original: original);
      // 취소할 수 있는 검사 단계는 금융 실행 복구 목록에 넣지 않는다.
      if (!preview) await _save(attempt);
      _sameSession(scope, epoch);
      return attempt;
    }).then((row) {
      final expected = TransferOriginal(
          requestNo: row.requestNo,
          accountId: accountId,
          requestType: requestType,
          amount: amount,
          toAccountNo: toAccountNo,
          depositReference: depositReference);
      if (row.original?.sameContent(expected) != true) {
        throw ApiError('UNRESOLVED_TRANSACTION', '이 계좌의 미확정 요청을 먼저 확인해 주세요');
      }
      return row;
    });
  }

  Future<void> preflight(TransferAttempt draft) async {
    final epoch = Session.authEpoch;
    final original = draft.original;
    _sameSession(draft.owner, epoch);
    if (!writesAllowed || original?.requestType != '이체') {
      throw ApiError('INVALID_REQUEST_TYPE', '이체 사전 검사 요청을 확인해 주세요');
    }
    final response = apiMap(await connection.postJson(
        '/api/customer/transfers/preflight', original!.jsonBody));
    _sameSession(draft.owner, epoch);
    if (response['requestNo'] != draft.requestNo || response['ready'] != true) {
      throw ApiError('INVALID_RESPONSE', '이체 사전 검사 결과를 확인할 수 없습니다');
    }
  }

  Future<TransferAttempt> submit(TransferAttempt prepared,
      {String? accountPassword}) {
    final scope = owner;
    final epoch = Session.authEpoch;
    if (prepared.owner != scope)
      throw ApiError('MEMBER_MISMATCH', '현재 회원의 요청이 아닙니다');
    return _locked(scope, prepared.requestNo, () async {
      final row = await stored(prepared.requestNo);
      _sameSession(scope, epoch);
      if (row?.original == null ||
          row!.accountId != prepared.accountId ||
          row.original!.jsonBody != prepared.original?.jsonBody) {
        throw ApiError('MISSING_ORIGINAL', '최초 거래 원본이 없어 전송할 수 없습니다');
      }
      if (row.isFinal || row.attempted)
        return row; // 재전송은 recover에서만 명시적으로 수행한다.
      return _exchange(row,
          post: true, expectedEpoch: epoch, accountPassword: accountPassword);
    });
  }

  Future<TransferAttempt> lookup(String requestNo, {required int accountId}) {
    final scope = owner;
    final epoch = Session.authEpoch;
    return _locked(
        scope, requestNo, () => _lookup(requestNo, accountId, scope, epoch));
  }

  Future<TransferAttempt> _lookup(
      String requestNo, int accountId, String scope, int epoch) async {
    final row = await _known(requestNo, accountId, scope, epoch);
    if (row.isFinal) return row;
    return _exchange(row, post: false, expectedEpoch: epoch);
  }

  bool canRecover(TransferAttempt? row) =>
      writesAllowed &&
      row?.original != null &&
      row!.attempted &&
      !row.isFinal &&
      !row.recoveryBlocked &&
      row.code != 'FDS_HELD' &&
      (row.receipt?.status == '처리중' || row.passwordRequired) &&
      row.issue != TransferIssue.queryFailed &&
      row.issue != TransferIssue.authentication;

  Future<TransferAttempt> recover(String requestNo,
      {required int accountId, String? accountPassword}) {
    final scope = owner;
    final epoch = Session.authEpoch;
    return _locked(scope, requestNo, () async {
      final original = await stored(requestNo);
      _sameSession(scope, epoch);
      if (original?.original == null)
        throw ApiError('MISSING_ORIGINAL', '최초 거래 원본이 없어 POST 복구를 차단했습니다');
      if (original!.accountId != accountId)
        throw ApiError('REQUEST_CONFLICT', '원래 계좌 ID와 다릅니다');
      if (original.isFinal) return original;
      if (!writesAllowed)
        throw ApiError('READ_ONLY', '실제 금융 거래와 POST 복구는 비활성 상태입니다');
      final checked = await _lookup(
          requestNo, accountId, scope, epoch); // GET 자체는 재처리하지 않는다.
      _sameSession(scope, epoch);
      if (checked.isFinal || !canRecover(checked)) return checked;
      return _exchange(checked,
          post: true, expectedEpoch: epoch, accountPassword: accountPassword);
    });
  }

  // 앱을 다시 켜서 원본이 없어도 서버에 접수된 요청을 같은 요청번호로 이어 간다.
  // 비밀번호가 없으면 서버는 은행 결과만 조회한다. 사전 검사가 진행 중이면 잠시 뒤 같은 요청으로 다시 묻는다.
  Future<TransferAttempt> resume(String requestNo,
      {required int accountId, String? accountPassword}) {
    final scope = owner;
    final epoch = Session.authEpoch;
    return _locked(scope, requestNo, () async {
      if (!writesAllowed)
        throw ApiError('READ_ONLY', '실제 금융 거래와 POST 복구는 비활성 상태입니다');
      var row = await _known(requestNo, accountId, scope, epoch);
      for (var turn = 0; turn < 8 && !row.isFinal; turn++) {
        if (turn > 0) await Future<void>.delayed(const Duration(seconds: 1));
        row = await _exchange(row, post: true, resume: true,
            expectedEpoch: epoch, accountPassword: accountPassword);
        if (accountPassword == null || row.code != 'FDS_PENDING') break;
      }
      return row;
    });
  }

  // 은행에 보내기 전인 요청을 취소한다. 취소할 수 없으면 서버의 이유를 그대로 던진다.
  Future<TransferAttempt> cancel(String requestNo, {required int accountId}) {
    final scope = owner;
    final epoch = Session.authEpoch;
    return _locked(scope, requestNo, () async {
      final row = await _known(requestNo, accountId, scope, epoch);
      if (row.isFinal) return row;
      final data = await connection.postJson(
          '/api/customer/transfers/${Uri.encodeComponent(requestNo)}/cancel', null);
      _sameSession(scope, epoch);
      _verifyRead(data, row);
      final receipt = TransferReceipt.fromApi(data, requestNo);
      final closed = row.update(
          receipt: receipt,
          attempted: true,
          passwordRequired: false,
          recoveryBlocked: false,
          issue: TransferIssue.none,
          code: '',
          message: receipt.status == '거절' ? '취소한 요청입니다. 돈은 움직이지 않았습니다' : '');
      await _save(closed);
      _sameSession(scope, epoch);
      return closed;
    });
  }

  Future<TransferAttempt> _known(
      String requestNo, int accountId, String scope, int epoch) async {
    final row = await stored(requestNo) ??
        TransferAttempt(
            owner: scope,
            requestNo: requestNo,
            accountId: accountId,
            attempted: true);
    _sameSession(scope, epoch);
    if (row.accountId != accountId)
      throw ApiError('REQUEST_CONFLICT', '원래 계좌 ID와 다릅니다');
    return row;
  }

  Future<TransferAttempt> _exchange(TransferAttempt base,
      {required bool post,
      bool resume = false,
      required int expectedEpoch,
      String? accountPassword}) async {
    final epoch = expectedEpoch;
    _sameSession(base.owner, epoch);
    var row = base;
    String? transientPassword;
    if (post) {
      if (!writesAllowed)
        throw ApiError('READ_ONLY', '실제 금융 거래와 POST 복구는 비활성 상태입니다');
      if (!resume && row.original == null)
        throw ApiError('MISSING_ORIGINAL', '최초 거래 원본이 없습니다');
      if (resume ? accountPassword != null : !row.attempted || row.passwordRequired) {
        if (accountPassword == null ||
            !RegExp(r'^[0-9]{4}$').hasMatch(accountPassword)) {
          throw ApiError(
              'ACCOUNT_PASSWORD_REQUIRED', '4자리 계좌 비밀번호를 다시 입력해 주세요');
        }
        transientPassword = accountPassword;
      }
      // 재전송 여부가 불명확하면 인증 입력을 보내지 않는다. 서버1이 확정 원장만 복구한다.
      row = row.update(
          attempted: true,
          issue: TransferIssue.uncertain,
          passwordRequired: false);
      await _save(row);
      _sameSession(row.owner, epoch);
    }
    try {
      final data = post
          ? resume
              ? await connection.postJson(
                  '/api/customer/transfers/${Uri.encodeComponent(row.requestNo)}/resume',
                  jsonEncode({if (transientPassword != null) 'accountPassword': transientPassword}))
              : await connection.postJson('/api/customer/transfers',
                  _requestBody(row.original!, transientPassword))
          : await connection.get(
              '/api/customer/transfers/${Uri.encodeComponent(row.requestNo)}');
      _sameSession(row.owner, epoch);
      if (!post) _verifyRead(data, row);
      final receipt = TransferReceipt.fromApi(data, row.requestNo);
      final keepPasswordHint =
          !post && !receipt.isFinal && base.passwordRequired;
      final keepRejection = !post && receipt.status == '거절' && base.issue == TransferIssue.business;
      final keepHold = !post && !receipt.isFinal && base.code == 'FDS_HELD';
      row = row.update(
          passwordRequired: keepPasswordHint,
          receipt: receipt,
          attempted: true,
          issue: keepPasswordHint
              ? base.issue
              : receipt.isFinal
                  ? TransferIssue.none
                  : row.recoveryBlocked
                      ? row.issue
                      : TransferIssue.processing,
          recoveryBlocked: receipt.isFinal ? false : row.recoveryBlocked,
          code: keepPasswordHint || keepRejection || keepHold
              ? base.code
              : row.recoveryBlocked && !receipt.isFinal
                  ? row.code
                  : '',
          message: keepPasswordHint || keepRejection || keepHold
              ? base.message
              : row.recoveryBlocked && !receipt.isFinal
                  ? row.message
                  : receipt.isFinal
                      ? ''
                      : '서버에서 처리중인 요청입니다');
    } on ApiError catch (e) {
      final issue = _issue(e, post: post);
      // 서버1이 첫 요청을 접수하기 전에 반환하는 두 오류만 재전송 불명 상태에서 제외한다.
      final notAccepted = post && !base.attempted && e.statusCode == 503 &&
          (e.code == 'TRANSFER_STORE_NOT_READY' || e.code == 'CORE_NOT_CONNECTED');
      final preflightFailure = post && base.original?.requestType == '이체' &&
          (e.statusCode == 503 &&
                  (e.code == 'FDS_PENDING' || e.code == 'FDS_UNAVAILABLE') ||
              e.statusCode == 409 && e.code == 'FDS_HELD');
      row = row.update(
          attempted: notAccepted || preflightFailure ? false : null,
          passwordRequired: post ? !preflightFailure && _passwordNeeded(e) : base.passwordRequired,
          issue: issue,
          code: e.code,
          message: post && !preflightFailure && e.code == 'FDS_PENDING' && e.statusCode == 503
              ? '${e.message}\n계좌 비밀번호는 아직 검증되지 않았습니다. 신규 전송 시 다시 입력해 주세요.'
              : e.message,
          recoveryBlocked: row.recoveryBlocked ||
              issue == TransferIssue.conflict ||
              issue == TransferIssue.mismatch);
    }
    await _save(row);
    _sameSession(row.owner, epoch); // 회원 전환/로그아웃 뒤 늦게 온 응답을 화면에 전달하지 않는다.
    if (post && (row.issue == TransferIssue.business ||
        resume && (row.issue == TransferIssue.uncertain || row.code == 'FDS_HELD') ||
        row.original?.requestType == '이체' && row.issue == TransferIssue.uncertain)) {
      // 동일 요청의 잠금을 유지한 상태에서 서버에 저장된 거래 상태를 조회한다.
      return _lookup(row.requestNo, row.accountId, row.owner, epoch);
    }
    return row;
  }

  String _requestBody(TransferOriginal original, String? password) {
    if (password == null) return original.jsonBody;
    // 18자리 금액 토큰을 jsonDecode/double로 변환하지 않고 인증 입력만 전송 시 덧붙인다.
    return '${original.jsonBody.substring(0, original.jsonBody.length - 1)},"accountPassword":${jsonEncode(password)}}';
  }

  bool _passwordNeeded(ApiError error) {
    const statuses = {
      'ACCOUNT_PASSWORD_REQUIRED': 400,
      'ACCOUNT_PASSWORD_MISMATCH': 403,
      'ACCOUNT_PASSWORD_LOCKED': 423,
      'ACCOUNT_AUTH_BUSY': 409,
      'ACCOUNT_AUTH_UNAVAILABLE': 503,
      'FDS_PENDING': 503,
      'FDS_UNAVAILABLE': 503
    };
    return statuses[error.code] == error.statusCode &&
        statuses.containsKey(error.code);
  }

  void _verifyRead(dynamic data, TransferAttempt row) {
    final json = apiMap(data);
    if (apiInt(json['accountId']) != row.accountId)
      throw ApiError('REQUEST_CONFLICT', '요청의 계좌 ID가 다릅니다');
    final original = row.original;
    if (original != null &&
        (json['requestType'] != original.requestType ||
            apiInt(json['amount']).toString() != original.amount ||
            optionalText(json['toAccountNo']) !=
                (original.toAccountNo ?? ''))) {
      throw ApiError('REQUEST_CONFLICT', '조회한 요청과 최초 거래 원본이 다릅니다');
    }
  }

  TransferIssue _issue(ApiError error, {required bool post}) {
    if (post && _passwordNeeded(error)) {
      switch (error.code) {
        case 'ACCOUNT_PASSWORD_REQUIRED':
        case 'ACCOUNT_PASSWORD_MISMATCH':
          return TransferIssue.accountPassword;
        case 'ACCOUNT_PASSWORD_LOCKED':
          return TransferIssue.accountLocked;
        case 'ACCOUNT_AUTH_UNAVAILABLE':
          return TransferIssue.accountAuthUnavailable;
        case 'ACCOUNT_AUTH_BUSY':
          return TransferIssue.accountAuthBusy;
      }
    }
    if ([
          'UNAUTHORIZED',
          'AUTH_REQUIRED',
          'SESSION_CHANGED',
          'MEMBER_MISMATCH',
          'FORBIDDEN'
        ].contains(error.code) ||
        error.statusCode == 401 ||
        error.statusCode == 403 && error.code != 'DEPOSIT_NOT_APPROVED')
      return TransferIssue.authentication;
    if (error.code == 'REQUEST_CONFLICT') return TransferIssue.conflict;
    if (error.code == 'LEDGER_COPY_MISMATCH') return TransferIssue.mismatch;
    if (!post) return TransferIssue.queryFailed;
    if (error.code == 'FDS_PENDING' || error.code == 'FDS_UNAVAILABLE' ||
        error.code == 'FDS_HELD' && error.statusCode == 409)
      return TransferIssue.processing;
    if ([
      'INSUFFICIENT_FUNDS',
      'WITHDRAWAL_RESTRICTED',
      'TRANSFER_RESTRICTED',
      'INVALID_BALANCE',
      'DEPOSIT_NOT_APPROVED',
      'AUTH_WAIT_CANCELLED',
      'AUTH_WAIT_EXPIRED'
    ].contains(error.code)) return TransferIssue.business;
    if (error.code == 'INVALID_RESPONSE' || error.code == 'UNSAFE_NUMBER')
      return TransferIssue.uncertain;
    if (error.code.startsWith('INVALID_') ||
        error.code == 'LEDGER_INVALID_INPUT') return TransferIssue.validation;
    if (error.code.contains('STORE')) return TransferIssue.storage;
    return TransferIssue.uncertain;
  }

  Deal view(TransferAttempt row, Deal context) {
    if (row.owner != owner ||
        context.accountId != row.accountId ||
        context.requestNo != row.requestNo ||
        context.ownerId != null && context.ownerId != Session.customerId) {
      throw ApiError('MEMBER_MISMATCH', '현재 회원과 거래 화면이 일치하지 않습니다');
    }
    return context.copy(
        status: row.status,
        txNo: row.receipt?.resultTxNo ?? '',
        createdAt: row.receipt?.createdAt,
        processedAt: row.receipt?.processedAt,
        reason: row.status == '거절' && row.message.isEmpty ? '서버에서 거절 상태가 확정되었습니다' : row.message);
  }

  // 결과 확정과 화면 조회 실패를 구분한다. 잔액은 해당 tx의 after로 대체하지 않는다.
  Future<Deal> refreshCompleted(TransferAttempt row, Deal context) async {
    var deal = view(row, context);
    if (row.status != '완료') return deal;
    final epoch = Session.authEpoch;
    final account = Account(
        id: row.accountId,
        no: context.accountNo,
        name: '계좌',
        balance: null,
        readOnly: true);
    final warnings = <String>[];
    try {
      await queries.readBalance(account);
      if (account.balance == null) warnings.add('잔액을 갱신하지 못했습니다');
    } on ApiError {
      warnings.add('잔액 조회에 재인증이 필요할 수 있습니다');
    }
    _sameSession(row.owner, epoch);
    try {
      await queries.readDeals(account, '전체', 0, 5);
    } on ApiError {
      warnings.add('거래내역을 갱신하지 못했습니다');
    }
    _sameSession(row.owner, epoch);
    try {
      final entry = await queries.readDetail(deal);
      deal = deal.copy(after: entry.after, at: entry.at);
    } on ApiError {
      warnings.add('거래 후 잔액과 원본 거래 시각을 아직 조회하지 못했습니다');
    }
    _sameSession(row.owner, epoch);
    return deal.copy(queryWarning: warnings.join('\n'));
  }
}
