import "../../api/client.dart";
import "../../api/explain_api.dart";
import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/format.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/ui.dart";
import "explain_write.dart";

class IncidentStatusScreen extends StatefulWidget {
  final String caseNo;

  const IncidentStatusScreen({super.key, required this.caseNo});

  @override
  State<IncidentStatusScreen> createState() => _IncidentStatusScreenState();
}

class _IncidentStatusScreenState extends State<IncidentStatusScreen> {
  late Future<ExplanationCaseDetail> detail = explainApi.caseDetail(widget.caseNo);

  void reload() {
    setState(() { detail = explainApi.caseDetail(widget.caseNo); });
  }

  @override
  Widget build(BuildContext context) {
    return AppScreen(
      header: const AppHeader("이상거래 진행 현황"),
      body: FutureBuilder<ExplanationCaseDetail>(
        future: detail,
        builder: (context, snapshot) {
          if (snapshot.connectionState != ConnectionState.done) {
            return const Center(child: CircularProgressIndicator());
          }
          final data = snapshot.data;
          if (data == null) {
            final error = snapshot.error;
            return AppBody(
              children: [
                Text(error is ApiError ? error.message : "사건을 불러오지 못했어요."),
                AppButton("다시 조회", onTap: reload),
              ],
            );
          }
          final incident = data.incident;
          final deadline = incident.deadline;
          final receipt = incident.explanationNo;
          final trade = data.trade;
          final amount = trade.amount.replaceAllMapped(RegExp(r'\B(?=(\d{3})+(?!\d))'), (_) => ",");
          return AppBody(
            padding: const EdgeInsets.all(20),
            gap: 12,
            children: [
              Text(incident.caseNo, style: font(16, weight: 600)),
              Text("현재 단계 · ${incident.displayStage}"),
              if (incident.stage == "기한초과" ||
                  (!incident.canSubmit && deadline != null && deadline.isBefore(DateTime.now()) &&
                      const ["탐지", "소명요청", "재소명요청"].contains(incident.stage)))
                const Text("소명 제출 기한이 지났어요. 출금·이체 제한 여부는 계좌 상태에서 확인해 주세요."),
              if (deadline != null) Text("소명 제출 기한 · ${dayText(deadline)}"),
              if (receipt != null) Text("접수번호 $receipt · 제출 서류 ${incident.fileCount}개"),
              Text("탐지 대상 거래", style: font(16, weight: 600)),
              Text("${trade.requestType} · ${amount}원 · ${trade.status}"),
              Text("계좌번호 · ${trade.accountNo}"),
              Text("거래 요청번호 · ${trade.requestNo}"),
              Text("요청 시각 · ${fullText(trade.requestedAt)}"),
              if (incident.canSubmit)
                AppButton(incident.stage == "재소명요청" ? "재소명 서류 제출" : "소명서류 제출", onTap: () async {
                  await Go.to(context, ExplainWriteScreen(incident: incident));
                  if (mounted) reload();
                }),
              AppButton("진행 현황 다시 조회", kind: "line", onTap: reload),
              Text("진행 이력", style: font(16, weight: 600)),
              if (data.history.isEmpty) const Text("등록된 진행 이력이 없어요."),
              for (final event in data.history)
                Text("${shortText(event.occurredAt)} · ${event.stage}"),
            ],
          );
        },
      ),
    );
  }
}
