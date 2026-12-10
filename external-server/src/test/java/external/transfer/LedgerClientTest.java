package external.transfer;

import external.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.web.client.RestClient;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LedgerClientTest {
    @Test
    void productionClientRejectsHttpAndInvalidHttpsEndpoints() {
        for (String url : List.of("http://127.0.0.1:8081", "https://localhost:0", "https://localhost:65536",
                "https://", "https://localhost/a", "https://localhost?x=1", "https://localhost#x",
                "https://user@localhost")) {
            assertThrows(IllegalArgumentException.class,
                    () -> new LedgerClient(url, RestClient.builder(), SslBundle.systemDefault()), url);
        }
    }

    @Test
    void connectionTimeoutAlsoBoundsAnUnresponsiveTlsHandshake() throws Exception {
        // TCP 연결은 허용하지만 TLS 핸드셰이크에는 응답하지 않는 루프백 소켓이다.
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            LedgerClient client = new LedgerClient("https://127.0.0.1:" + listener.getLocalPort(),
                    RestClient.builder(), SslBundle.systemDefault());
            long start = System.nanoTime();
            BusinessException error = assertThrows(BusinessException.class, () -> client.balance(7L, 1L));
            long millis = Duration.ofNanos(System.nanoTime() - start).toMillis();
            assertEquals(TransferErrorCode.RESULT_UNCONFIRMED, error.getErrorCode());
            assertTrue(millis >= 1_500 && millis < 4_500, "2-second connect timeout: " + millis + " ms");
        }
    }
}
