import 'dart:convert';
import 'dart:math';
import 'package:shared_preferences/shared_preferences.dart';
import '../data/session.dart';
import 'client.dart';

typedef CreditRow = Map<String, dynamic>;
CreditRow creditMap(dynamic value) {
  if (value is Map) return Map<String, dynamic>.from(value);
  throw ApiError('INVALID_RESPONSE', '금융 정보를 확인할 수 없습니다. 다시 조회해 주세요.');
}
List<CreditRow> creditRows(dynamic value) {
  if (value is List) return value.map(creditMap).toList();
  throw ApiError('INVALID_RESPONSE', '목록을 확인할 수 없습니다.');
}
String creditKey() => List.generate(24, (_) => Random.secure().nextInt(256).toRadixString(16).padLeft(2, '0')).join();

/// Only transaction identity is persisted. Never persist a JWT, PIN, OTP or bank approval command.
class CreditPendingStore {
  String key(String member) => 'fink.credit.pending.v1.$member';
  Future<CreditRow?> read(String member) async {
    final raw = (await SharedPreferences.getInstance()).getString(key(member));
    if (raw == null) return null;
    try {
      final row = creditMap(jsonDecode(raw));
      if (row['member'] != member || row['requestKey'] is! String || row['contract'] is! String ||
          !['DRAW', 'GENERAL'].contains(row['kind']) || row['amount'] is! int || row['amount'] <= 0) throw FormatException();
      return row;
    } catch (_) { throw ApiError('PENDING_UNREADABLE', '이전 거래 기록을 확인할 수 없습니다. 새 거래를 진행하지 말고 문의해 주세요.'); }
  }
  Future<void> save(CreditRow row) async {
    final member = row['member'] as String;
    final old = await read(member);
    if (old != null && (old['requestKey'] != row['requestKey'] || old['contract'] != row['contract'] || old['amount'] != row['amount'] || old['kind'] != row['kind'])) {
      throw ApiError('PENDING_TRANSACTION', '이전 거래의 처리 결과를 먼저 확인해 주세요.');
    }
    final safe = {for(final field in ['member','contract','kind','amount','requestKey','operationId','rejected']) if(row.containsKey(field)) field:row[field]};
    if (!await (await SharedPreferences.getInstance()).setString(key(member), jsonEncode(safe))) {
      throw ApiError('PENDING_STORAGE_FAILED', '거래 복구 정보를 저장하지 못해 요청하지 않았습니다.');
    }
  }
  Future<void> clearRejected(String member) async {
    final row=await read(member);
    if(row?['rejected']!=true || row?['operationId']!=null) throw ApiError('TRANSACTION_UNCONFIRMED','기존 거래를 먼저 확인해 주세요.');
    await (await SharedPreferences.getInstance()).remove(key(member));
  }
  Future<void> acknowledge(String member, CreditRow result) async {
    final old = await read(member), intent = creditMap(result['intent']);
    final posted=['CREDIT_COMMITTED', 'RECONCILED'].contains(intent['state']) && result['booking'] is List && (result['booking'] as List).isNotEmpty;
    final rejected=result['definitivelyRejected']==true && intent['state']=='REVIEW_REQUIRED' && result['booking'] is List && (result['booking'] as List).isEmpty;
    if (old == null || old['operationId'] != intent['intent_id'] || (!posted&&!rejected)) {
      throw ApiError('TRANSACTION_UNCONFIRMED', '아직 완료가 확인되지 않았습니다. 거래 기록을 유지합니다.');
    }
    await (await SharedPreferences.getInstance()).remove(key(member));
  }
}

class CreditApi {
  static final Set<String> _preparing = {};
  final Client connection;
  final CreditPendingStore pending;
  CreditApi({Client? connection, CreditPendingStore? pending}) : connection = connection ?? client, pending = pending ?? CreditPendingStore();
  static const base = '/api/customer/credit';
  String get member => Session.customerId ?? (throw ApiError('UNAUTHORIZED', '기존 Fink 계정으로 로그인해 주세요.'));
  Future<dynamic> get(String path) async { member; return connection.get('$base$path'); }
  Future<dynamic> post(String path, [CreditRow? body]) async { member; return connection.post('$base$path', body); }
  Future<List<CreditRow>> list(String path) async => creditRows(await get(path));
  Future<CreditRow> object(String path) async => creditMap(await get(path));
  Future<CreditRow> send(String path, [CreditRow? body]) async => creditMap(await post(path, body));
  Future<CreditRow?> saved() => pending.read(member);

  Future<CreditRow> begin(String contract, String kind, int amount) async {
    final who=member;
    if(!_preparing.add(who)) throw ApiError('PENDING_TRANSACTION','이미 거래를 요청 중입니다.');
    try{return await _begin(contract,kind,amount);}finally{_preparing.remove(who);}
  }
  Future<CreditRow> _begin(String contract, String kind, int amount) async {
    final who = member, epoch = Session.authEpoch;
    if (amount <= 0) throw ApiError('INVALID_AMOUNT', '1원 이상의 금액을 입력해 주세요.');
    final old = await pending.read(who);
    if (old != null) throw ApiError('PENDING_TRANSACTION', '기존 거래 결과를 먼저 확인해 주세요.');
    final row = <String,dynamic>{'member':who,'contract':contract,'kind':kind,'amount':amount,'requestKey':creditKey()};
    await pending.save(row); // Persistence must succeed BEFORE the first financial POST.
    if (Session.authEpoch != epoch || member != who) throw ApiError('SESSION_CHANGED', '로그인이 변경됐습니다.');
    return recover(row);
  }
  Future<CreditRow> recover(CreditRow row) async {
    final who = member, epoch = Session.authEpoch;
    if (row['member'] != who) throw ApiError('SESSION_CHANGED', '다른 회원의 거래를 조회할 수 없습니다.');
    final CreditRow result;
    try { result = row['operationId'] != null
      ? await object('/funding/${row['operationId']}')
      : await send('/contracts/${row['contract']}/${row['kind'] == 'DRAW' ? 'drawdowns' : 'payments'}',
          {'amount':row['amount'],'requestKey':row['requestKey'],if(row['kind'] != 'DRAW') 'mode':'GENERAL'});
    } on ApiError catch(e) {
      if(row['operationId']==null && [400,422].contains(e.statusCode) && ['INVALID_INPUT','EXCEEDS_DEBT','FUNDING_CAPACITY_EXCEEDED','DRAWDOWN_RESTRICTED','CONTRACT_NOT_ACTIVE','PLATFORM_RESTRICTED','ELIGIBILITY_EXPIRED'].contains(e.code)) {
        await pending.save({...row,'rejected':true});
      }
      rethrow;
    }
    if (Session.authEpoch != epoch || member != who) throw ApiError('SESSION_CHANGED', '로그인이 변경됐습니다.');
    final intent = creditMap(result['intent']);
    if (intent['contract_id'] != row['contract'] || intent['intent_id'] is! String ||
        (intent['amount'] as num?)?.toInt() != row['amount'] ||
        intent['kind'] != (row['kind']=='DRAW' ? 'DRAW' : 'GENERAL_REPAY')) throw ApiError('INVALID_RESPONSE', '거래 응답이 원래 요청과 다릅니다. 새 거래를 진행하지 마세요.');
    await pending.save({...row, 'operationId':intent['intent_id']});
    return result;
  }
  Future<void> authorize(CreditRow result, String pin) async {
    if (!RegExp(r'^\d{4}$').hasMatch(pin)) throw ApiError('INVALID_PIN', '계좌 비밀번호 네 자리를 입력해 주세요.');
    final row = await saved();
    if (row == null || row['operationId'] != creditMap(result['intent'])['intent_id']) throw ApiError('INVALID_RESPONSE', '원래 거래를 먼저 조회해 주세요.');
    await send('/contracts/${row['contract']}/funding-authorizations', {'request':result['command'],'password':pin});
  }
}
