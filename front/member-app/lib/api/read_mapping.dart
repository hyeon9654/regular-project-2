import "package:flutter/foundation.dart";
import "../data/models.dart";
import "../data/session.dart";
import "client.dart";

Never invalidResponse() => throw ApiError("INVALID_RESPONSE", "조회 응답 형식을 확인할 수 없습니다");
Map<String, dynamic> apiMap(dynamic value) => value is Map<String, dynamic> ? value : invalidResponse();
List<dynamic> apiList(dynamic value) => value is List ? value : invalidResponse();
String apiText(dynamic value) => value is String && value.isNotEmpty ? value : invalidResponse();
String optionalText(dynamic value) => value == null ? "" : value is String ? value : invalidResponse();

// Web의 JSON number는 53비트를 넘으면 이미 정밀도를 잃을 수 있다.
// 해당 값은 표시하지 않는다. 18자리 금액은 별도 문자열/BigInt 계약이 필요하다.
int apiInt(dynamic value, {bool web = kIsWeb}) {
  if (value is double && value.isFinite && value == value.truncateToDouble()) {
    if (value.abs() > 9007199254740991) {
      throw ApiError("UNSAFE_NUMBER", "수치의 정밀도를 확인할 수 없습니다");
    }
    value = value.toInt();
  }
  if (value is! int) invalidResponse();
  if (web && value.abs() > 9007199254740991) {
    throw ApiError("UNSAFE_NUMBER", "웹에서 정확히 표시할 수 없는 큰 금액 또는 ID입니다");
  }
  return value;
}

DateTime apiDate(dynamic value) {
  final parsed = value is String ? DateTime.tryParse(value) : null;
  return parsed ?? invalidResponse();
}

Deal dealFromApi(dynamic value, int accountId) {
  final row = apiMap(value);
  return Deal(accountId: accountId, ownerId: Session.customerId, accountNo: apiText(row["accountNo"]),
      type: apiText(row["type"]), name: apiText(row["name"]),
      otherNo: optionalText(row["otherNo"]), amount: apiInt(row["amount"]),
      after: row["after"] == null ? null : apiInt(row["after"]),
      status: apiText(row["status"]), txNo: optionalText(row["txNo"]),
      requestNo: optionalText(row["requestNo"]), at: apiDate(row["at"]),
      reason: optionalText(row["reason"]));
}
