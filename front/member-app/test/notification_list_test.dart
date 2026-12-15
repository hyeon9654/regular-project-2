import 'dart:convert';

import 'package:fink_app/api/client.dart';
import 'package:fink_app/api/explain_api.dart';
import 'package:fink_app/screens/home/notification_list.dart';
import 'package:fink_app/common/ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

void main() {
  testWidgets('알림은 한 번만 읽음 처리하고 소명요청도 상세보기에서 제출 화면을 연다', (tester) async {
    final requests = <String>[];
    var submissionOpen = true;
    Map<String, dynamic> requestedCase() => {
      'caseNo': 'MK-002', 'stage': '소명요청', 'canSubmit': submissionOpen, 'fileCount': 0,
    };
    await http.runWithClient(() async {
      await tester.pumpWidget(const MaterialApp(home: NotificationListScreen()));
      await tester.pumpAndSettle();
      for (final status in ['읽지 않음', '읽음']) {
        await tester.tap(find.text('탐지 · $status'));
        await tester.pumpAndSettle();
        expect(find.text('이상거래 사건'), findsOneWidget);
        expect(find.text('MK-001'), findsOneWidget);
        expect(find.text('MK-002'), findsOneWidget);
        expect(find.text('상세보기'), findsNWidgets(2));
        expect(find.text('소명서류 제출'), findsNothing);
        if (status == '읽지 않음') {
          await tester.tap(find.text('상세보기').last);
          await tester.pumpAndSettle();
          expect(find.text('이상거래 진행 현황'), findsOneWidget);
          await tester.ensureVisible(find.text('소명서류 제출'));
          await tester.pumpAndSettle();
          await tester.tap(find.text('소명서류 제출'));
          await tester.pumpAndSettle();
          expect(find.text('사건번호 MK-002'), findsOneWidget);
          submissionOpen = false;
          Navigator.of(tester.element(find.text('사건번호 MK-002'))).pop();
          await tester.pumpAndSettle();
        } else {
          await tester.tap(find.text('MK-002'));
          await tester.pumpAndSettle();
        }
        expect(find.text('이상거래 진행 현황'), findsOneWidget);
        expect(find.text('소명서류 제출'), findsNothing);
        Navigator.of(tester.element(find.text('MK-002'))).pop();
        await tester.pumpAndSettle();
        Navigator.of(tester.element(find.text('MK-001'))).pop();
        await tester.pumpAndSettle();
      }
    }, () => MockClient((request) async {
      final key = '${request.method} ${request.url.path}';
      requests.add(key);
      final data = switch (key) {
        'GET /api/customer/notifications' => [
          {'notificationId': 7, 'type': '탐지', 'title': '거래 탐지', 'readAt': null},
        ],
        'GET /api/customer/explanations' => [
          {'caseNo': 'MK-001', 'stage': '탐지', 'canSubmit': false, 'fileCount': 0},
          requestedCase(),
        ],
        'GET /api/customer/explanations/MK-002' => {
          'incident': requestedCase(),
          'trade': {
            'requestNo': 'RQ-002', 'requestType': '이체', 'amount': '10000',
            'status': '완료', 'accountNo': '1234', 'requestedAt': '2026-12-14T15:00:00',
          },
          'history': [],
        },
        'PATCH /api/customer/notifications/7/read' => null,
        _ => throw StateError(key),
      };
      return http.Response.bytes(utf8.encode(jsonEncode(data)), 200);
    }));
    expect(requests.where((key) => key.startsWith('PATCH')), hasLength(1));
    expect(requests.where((key) => key == 'GET /api/customer/explanations'), hasLength(4));
  }, skip: isExample || !useServerExplanations);
}
