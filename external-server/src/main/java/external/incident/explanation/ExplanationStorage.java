package external.incident.explanation;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
@Component
class ExplanationStorage {
    private static final String KEY_PREFIX = "explanation/";
    private static final Pattern KEY = Pattern.compile(
            KEY_PREFIX + "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final byte[] JPEG = HexFormat.of().parseHex("ffd8ff");
    private static final byte[] PNG = HexFormat.of().parseHex("89504e470d0a1a0a");
    private static final byte[] PDF = HexFormat.of().parseHex("255044462d");

    private final Path directory;

    ExplanationStorage(@Value("${explanation.storage-dir:./data/explanation-files}") String directory) {
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    Evidence save(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank() || name.length() > 200
                || name.contains("/") || name.contains("\\") || name.chars().anyMatch(Character::isISOControl)) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        if (file.getSize() > 5L * 1024 * 1024) {
            throw new BusinessException(CommonErrorCode.FILE_TOO_BIG);
        }
        try {
            return saveBytes(name, file.getBytes());
        } catch (IOException error) {
            throw new BusinessException(ExplanationService.SubmissionError.EVIDENCE_STORAGE_FAILED);
        }
    }

    String saveSignature(String data) {
        String prefix = "data:image/png;base64,";
        if (data == null || !data.startsWith(prefix) || data.length() > 400000)
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        try {
            byte[] bytes = java.util.Base64.getDecoder().decode(data.substring(prefix.length()));
            if (!startsWith(bytes, PNG) || bytes.length < 24) throw new IllegalArgumentException();
            var header = java.nio.ByteBuffer.wrap(bytes);
            int width = header.getInt(16), height = header.getInt(20);
            if (width <= 0 || height <= 0 || width > 4096 || height > 1024) throw new IllegalArgumentException();
            var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(bytes));
            int ink = 0;
            for (int y = 0; image != null && y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int pixel = image.getRGB(x,y);
                    if ((pixel >>> 24) > 40 && (pixel & 255) < 220 && ++ink >= 10)
                        return saveBytes("signature.png", bytes).key();
                }
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // 손상된 PNG 또는 올바르지 않은 base64
        }
        throw new BusinessException(CommonErrorCode.INVALID_INPUT);
    }

    private Evidence saveBytes(String name, byte[] bytes) {
        String key = KEY_PREFIX + UUID.randomUUID();
        Path destination = pathFor(key);
        try {
            validateFileType(bytes);
            // TODO(S3): 같은 storageKey로 비공개 버킷에 업로드하도록 바꾼다.
            Files.createDirectories(directory);
            Files.createFile(destination);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        delete(destination);
                    }
                }
            });
            Files.write(destination, bytes, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            return new Evidence(name, key);
        } catch (IOException error) {
            log.warn("증빙 서류 저장 실패: {}", error.getClass().getSimpleName());
            throw new BusinessException(ExplanationService.SubmissionError.EVIDENCE_STORAGE_FAILED);
        }
    }

    Resource read(String key) {
        // TODO(S3): 직원 다운로드용 원본을 저장 키로 비공개 버킷에서 읽도록 바꾼다.
        Path file = pathFor(key);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new BusinessException(CommonErrorCode.NOT_FOUND);
        }
        return new FileSystemResource(file);
    }

    private Path pathFor(String key) {
        if (!KEY.matcher(key).matches()) {
            throw new BusinessException(CommonErrorCode.NOT_FOUND);
        }
        return directory.resolve(key.substring(KEY_PREFIX.length()));
    }

    private void delete(Path file) {
        // TODO(S3): DB 롤백 시 같은 저장 키의 객체를 삭제하도록 바꾼다.
        try {
            Files.deleteIfExists(file);
        } catch (IOException error) {
            log.warn("롤백된 증빙 파일 삭제 실패: {}", file.getFileName());
        }
    }

    private static void validateFileType(byte[] bytes) {
        if (!startsWith(bytes, JPEG) && !startsWith(bytes, PNG) && !startsWith(bytes, PDF)) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
    }

    private static boolean startsWith(byte[] bytes, byte[] signature) {
        return bytes.length >= signature.length
                && Arrays.equals(bytes, 0, signature.length, signature, 0, signature.length);
    }

    record Evidence(String name, String key) {}
}
