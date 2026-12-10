import "client.dart";

class MemberNotification {
  final int id;
  final String type;
  final String title;
  final bool isRead;

  const MemberNotification({
    required this.id,
    required this.type,
    required this.title,
    required this.isRead,
  });

  factory MemberNotification.fromJson(Map<String, dynamic> json) {
    return MemberNotification(
      id: json["notificationId"] as int,
      type: json["type"] as String,
      title: json["title"] as String,
      isRead: json["readAt"] != null,
    );
  }
}

class NotificationApi {
  static const String _path = "/api/customer/notifications";

  Future<List<MemberNotification>> readList(int page, int size) async {
    if (isExample) return [];
    final data = await client.get("$_path?page=$page&size=$size");
    if (data is! List) {
      throw ApiError("INVALID_RESPONSE", "알림 목록을 불러오지 못했어요.");
    }
    return data.map((row) {
      return MemberNotification.fromJson(row as Map<String, dynamic>);
    }).toList();
  }

  Future<void> markAsRead(int id) => client.patch("$_path/$id/read");
}

final notificationApi = NotificationApi();
