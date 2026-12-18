import "package:camera/camera.dart";

import "../../common/buttons.dart";
import "../../common/camera.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";

// 촬영 화면을 열고 찍은 파일을 받아 온다 ( 그냥 돌아오면 null )
const int explanationAttachmentLimit = 5 * 1024 * 1024;

Future<AttachFile?> openCamera(BuildContext context, int number, {bool capture = false}) async {
  return await Navigator.push<AttachFile>(
    context,
    MaterialPageRoute<AttachFile>(builder: (context) => ExplainCameraScreen(number: number, capture: capture)),
  );
}

// M44 소명서류 촬영
class ExplainCameraScreen extends StatefulWidget {
  final int number;       // 몇 번째 파일인지
  final bool capture;

  const ExplainCameraScreen({super.key, required this.number, this.capture = false});

  @override
  State<ExplainCameraScreen> createState() => _ExplainCameraScreenState();
}

class _ExplainCameraScreenState extends State<ExplainCameraScreen> {
  final camera = AppCamera();
  bool taking = false;
  String error = "";

  Future<void> takePhoto() async {
    final name = "촬영한_서류_${widget.number}.jpg";
    if (!widget.capture) {
      Navigator.pop(context, AttachFile(name, "1.0MB"));
      return;
    }
    if (taking || camera.controller == null) return;
    setState(() { taking = true; error = ""; });
    String path = "";
    try {
      path = await camera.shot();
      if (path.isEmpty) return;
      final image = XFile(path);
      final size = await image.length();
      if (size == 0 || size > explanationAttachmentLimit) {
        if (mounted) setState(() => error = "첨부 가능한 사진 크기는 5MB까지예요.");
        return;
      }
      final bytes = await image.readAsBytes();
      if (mounted) Navigator.pop(context, AttachFile(name, "${(bytes.length / 1024).ceil()}KB", bytes: bytes));
    } catch (_) {
      if (mounted) setState(() => error = "촬영한 사진을 열 수 없어요. 다시 촬영해 주세요.");
    } finally {
      if (path.isNotEmpty) camera.forget(path);
      if (mounted) setState(() => taking = false);
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "소명서류 촬영" ),
      body: AppBody(
        children: [
          question( "서류를 촬영해 주세요" ),
          CameraBox(height: 500, text: "서류를 네모 안에 맞춰 주세요", padX: 24, padY: 24,
            preview: widget.capture ? CameraView(camera: camera, onChanged: () => setState(() {})) : null),
          if (error.isNotEmpty || camera.error.isNotEmpty) Text(error.isNotEmpty ? error : camera.error),
        ],
      ),
      footer: AppFooter(
        children: [
          AppButton("촬영", onTap: !taking && (!widget.capture || camera.controller != null) ? takePhoto : null),
        ],
      ),
    );
  }
}
