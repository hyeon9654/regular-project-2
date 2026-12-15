import "../../api/client.dart";
import "../../api/notification_api.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/ui.dart";

class NotificationListScreen extends StatefulWidget {
  const NotificationListScreen({super.key});

  @override
  State<NotificationListScreen> createState() => _NotificationListScreenState();
}

class _NotificationListScreenState extends State<NotificationListScreen> {
  static const int _pageSize = 20;
  final List<MemberNotification> _items = [];
  final Set<int> _marking = {};
  final Set<int> _read = {};
  int _page = 0;
  bool _hasMore = true;
  bool _loading = false;
  bool _retryRefresh = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load({bool refresh = false}) async {
    if (_loading) return;
    final page = refresh ? 0 : _page;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final items = await notificationApi.readList(page, _pageSize);
      if (!mounted) return;
      setState(() {
        if (refresh) _items.clear();
        final existingIds = _items.map((item) => item.id).toSet();
        _items.addAll(items.where((item) => existingIds.add(item.id)));
        _page = page + 1;
        _hasMore = items.length == _pageSize;
      });
    } on ApiError catch (error) {
      if (!mounted) return;
      setState(() {
        _error = error.message;
        _retryRefresh = refresh;
      });
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _markAsRead(int id) async {
    setState(() => _marking.add(id));
    try {
      await notificationApi.markAsRead(id);
      if (mounted) setState(() => _read.add(id));
    } on ApiError catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(error.message)),
      );
    } finally {
      if (mounted) setState(() => _marking.remove(id));
    }
  }

  @override
  Widget build(BuildContext context) {
    return AppScreen(
      header: const AppHeader("알림"),
      body: RefreshIndicator(
        onRefresh: () => _load(refresh: true),
        child: ListView.builder(
          physics: const AlwaysScrollableScrollPhysics(),
          itemCount: _items.length + 1,
          itemBuilder: (context, index) {
            if (index == _items.length) return _buildFooter();
            final item = _items[index];
            final isRead = item.isRead || _read.contains(item.id);
            return ListTile(
              tileColor: isRead ? AppColors.white : AppColors.soft,
              title: Text(item.title, style: font(15, weight: isRead ? 400 : 600)),
              subtitle: Text("${item.type} · ${isRead ? '읽음' : '읽지 않음'}"),
              trailing: const Text("사건 목록"),
              onTap: () {
                if (!isRead && !_marking.contains(item.id)) _markAsRead(item.id);
                Go.papers(context);
              },
            );
          },
        ),
      ),
    );
  }

  Widget _buildFooter() {
    final error = _error;
    return Padding(
      padding: const EdgeInsets.all(20),
      child: Center(
        child: _loading
            ? const CircularProgressIndicator()
            : error != null
                ? Column(
                    children: [
                      Text(error),
                      TextButton(
                        onPressed: () => _load(refresh: _retryRefresh),
                        child: const Text("다시 시도"),
                      ),
                    ],
                  )
                : _items.isEmpty
                    ? const Text("받은 알림이 없어요.")
                    : _hasMore
                        ? TextButton(
                            onPressed: () => _load(),
                            child: const Text("더 보기"),
                          )
                        : const SizedBox.shrink(),
      ),
    );
  }

}
