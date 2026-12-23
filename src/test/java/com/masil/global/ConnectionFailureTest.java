package com.masil.global;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.FileSystemUtils;

import com.masil.auth.dto.Session;
import com.masil.auth.service.AuthService;
import com.masil.file.domain.FileDomainType;
import com.masil.file.service.FileService;
import com.masil.user.service.UserService;
import com.zaxxer.hikari.HikariDataSource;

/**
 * 연결이 끊긴 쪽을 구분하는지 봅니다. 서버와 DB 사이가 끊기면 500과 오류 로그, 받는 쪽이 끊으면 오류 로그가 없어야 합니다.
 * DB 앞에 중계 서버를 두고 끊습니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=",
        "spring.datasource.hikari.connection-timeout=1000", "spring.datasource.hikari.maximum-pool-size=3"})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
@ExtendWith(OutputCaptureExtension.class)
class ConnectionFailureTest {
    private static final Path UPLOAD_DIR = createUploadDir();
    private static final DbProxy DB = new DbProxy();
    private static final String ERROR_LOG = "Unhandled exception";

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    FileService files;

    @Autowired
    HikariDataSource pool;

    @Autowired
    JdbcClient jdbc;

    private final HttpClient http = HttpClient.newHttpClient();
    private long userId;
    private Session login;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("masil.file.upload-dir", UPLOAD_DIR::toString);
        // 중계 서버가 COMMIT 문장을 알아보도록 암호화하지 않습니다.
        registry.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + DB.port()
                + "/masil?sslMode=DISABLED&allowPublicKeyRetrieval=true");
    }

    @BeforeEach
    void setUp() {
        LocalDateTime now = LocalDateTime.now();
        userId = users.signUp("google", UUID.randomUUID().toString(), "연결끊김", now, now).getUserId();
        login = sessions.open(userId);
    }

    @AfterEach
    void cleanUp() {
        DB.restore();
        Awaitility.await().ignoreExceptions().until(() -> jdbc.sql("SELECT 1").query(Integer.class).single() == 1);
        jdbc.sql("DELETE FROM files WHERE uploader_id = :id").param("id", userId).update();
        jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", userId).update();
    }

    @AfterAll
    static void close() throws IOException {
        DB.close();
        FileSystemUtils.deleteRecursively(UPLOAD_DIR);
    }

    /** 트랜잭션을 시작하지 못합니다. 빈 200이면 화면이 로그아웃되고 실패한 저장이 성공으로 보입니다. */
    @ParameterizedTest
    @EnumSource(Cut.class)
    void databaseThatCannotBeReachedIsAServerError(Cut cut, CapturedOutput output) throws Exception {
        DB.cut(cut);

        assertServerError(refresh(), output, 1);
        assertServerError(http.send(request("/api/v1/contents").GET().build(),
                HttpResponse.BodyHandlers.ofString()), output, 2);
    }

    /** 로그인한 요청은 인증 필터가 회원을 읽다가 실패합니다. 여기서도 화면이 읽는 오류 코드를 줍니다. */
    @ParameterizedTest
    @EnumSource(Cut.class)
    void databaseLostWhileAuthenticatingIsAServerError(Cut cut, CapturedOutput output) throws Exception {
        DB.cut(cut);

        assertServerError(http.send(request("/api/v1/users/me").header("Authorization",
                "Bearer " + login.getAccessToken()).GET().build(), HttpResponse.BodyHandlers.ofString()), output, 1);
        assertThat(output).doesNotContain("Servlet.service()");
        // 회원을 읽기 전에 거절하는 요청은 그대로 401입니다.
        for (String token : List.of("", "Bearer not-a-token")) {
            var request = request("/api/v1/users/me").GET();
            if (!token.isEmpty()) {
                request.header("Authorization", token);
            }
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(401);
            assertThat(response.body()).contains("\"code\":\"UNAUTHORIZED\"");
            assertThat(response.headers().firstValue("WWW-Authenticate")).isPresent();
        }
    }

    @Test
    void connectionLostWhileCommittingIsAServerError(CapturedOutput output) throws Exception {
        DB.cutOnCommit = true;

        assertServerError(refresh(), output, 1);
    }

    @Test
    void exhaustedPoolIsAServerError(CapturedOutput output) throws Exception {
        List<Connection> held = new ArrayList<>();
        try {
            for (int i = 0; i < pool.getMaximumPoolSize(); i++) {
                held.add(pool.getConnection());
            }
            assertServerError(refresh(), output, 1);
        } finally {
            for (Connection connection : held) {
                connection.close();
            }
        }
    }

    @Test
    void clientThatLeavesDuringADownloadIsNotAServerError(CapturedOutput output) throws Exception {
        String fileId = files.upload(userId, FileDomainType.CHAT, new MockMultipartFile("file", "큰파일.txt",
                "text/plain", new byte[10 * 1024 * 1024])).getFileId();
        for (int i = 0; i < 5; i++) {
            try (Socket socket = new Socket()) {
                socket.setReceiveBufferSize(4096);
                socket.connect(new java.net.InetSocketAddress("127.0.0.1", port));
                socket.getOutputStream().write(("GET /api/v1/files/" + fileId + "/download HTTP/1.1\r\nHost: x\r\n"
                        + "Authorization: Bearer " + login.getAccessToken() + "\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                assertThat(new String(socket.getInputStream().readNBytes(12), StandardCharsets.UTF_8))
                        .isEqualTo("HTTP/1.1 200");
                socket.setSoLinger(i % 2 == 0, 0);
            }
        }
        Thread.sleep(500);
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
        assertThat(output).doesNotContain(ERROR_LOG, "ERROR");
    }

    /** 본문을 보내다 만 요청은 오류 로그가 없고, 아직 받고 있는 쪽에는 성공으로 답하지 않습니다. */
    @Test
    void clientThatStopsSendingItsBodyIsNotAServerError(CapturedOutput output) throws Exception {
        for (String target : List.of("PATCH /api/v1/users/me/nickname|application/json|{\"nick",
                "POST /api/v1/files|multipart/form-data; boundary=x|--x\r\nContent-Disposition: form-data; ")) {
            String[] parts = target.split("\\|");
            for (boolean reset : new boolean[] {false, true}) {
                try (Socket socket = new Socket("127.0.0.1", port)) {
                    socket.setSoTimeout(10_000);
                    socket.getOutputStream().write((parts[0] + " HTTP/1.1\r\nHost: x\r\nConnection: close\r\n"
                            + "Authorization: Bearer " + login.getAccessToken() + "\r\nContent-Type: " + parts[1]
                            + "\r\nContent-Length: 1000\r\n\r\n" + parts[2]).getBytes(StandardCharsets.UTF_8));
                    Thread.sleep(200);
                    if (reset) {
                        socket.setSoLinger(true, 0);
                    } else {
                        socket.shutdownOutput();
                        assertThat(new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8))
                                .doesNotStartWith("HTTP/1.1 2");
                    }
                }
            }
        }
        Thread.sleep(500);
        assertThat(output).doesNotContain(ERROR_LOG, "ERROR");
    }

    // ---- helpers ----

    private HttpResponse<String> refresh() throws Exception {
        return http.send(request("/api/v1/auth/refresh").header("Origin", "http://127.0.0.1:" + port)
                .header("Cookie", com.masil.auth.support.RefreshTokenCookie.NAME + "=" + login.getRefreshToken())
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(30));
    }

    private static void assertServerError(HttpResponse<String> response, CapturedOutput output, int logged) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(500);
        assertThat(response.body()).contains("\"code\":\"INTERNAL_ERROR\"");
        assertThat(output.toString().split(ERROR_LOG, -1)).hasSize(logged + 1);
    }

    private static Path createUploadDir() {
        try {
            return Files.createTempDirectory("masil-connection-test");
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    enum Cut {
        /** 이어진 연결을 정상으로 닫고, 새 연결은 받자마자 닫습니다. */
        EOF,
        /** 이어진 연결과 새 연결을 RST로 끊습니다. */
        RESET,
        /** 이어진 연결을 닫고 새 연결은 받지 않습니다. */
        REFUSED
    }

    /** 앱과 테스트 DB 사이에서 바이트를 그대로 넘기다가 시키는 대로 끊습니다. */
    private static final class DbProxy {
        private final Set<Socket> open = ConcurrentHashMap.newKeySet();
        private final int port;
        private volatile ServerSocket server;
        private volatile Cut cut;
        private volatile boolean cutOnCommit;

        private DbProxy() {
            try {
                server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
            port = server.getLocalPort();
            accept(server);
        }

        int port() {
            return port;
        }

        void cut(Cut how) throws IOException {
            cut = how;
            if (how == Cut.REFUSED) {
                server.close();
            }
            open.forEach(this::drop);
        }

        void restore() {
            cut = null;
            cutOnCommit = false;
            if (server.isClosed()) {
                try {
                    var reopened = new ServerSocket();
                    reopened.setReuseAddress(true);
                    reopened.bind(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), port));
                    server = reopened;
                    accept(reopened);
                } catch (IOException ex) {
                    throw new IllegalStateException(ex);
                }
            }
        }

        void close() throws IOException {
            server.close();
            open.forEach(this::drop);
        }

        private void accept(ServerSocket listening) {
            Thread.ofVirtual().start(() -> {
                while (!listening.isClosed()) {
                    try {
                        Socket app = listening.accept();
                        if (cut != null) {
                            drop(app);
                            continue;
                        }
                        Socket db = new Socket("127.0.0.1", Integer.parseInt(System.getenv("MASIL_DB_PORT")));
                        open.add(app);
                        open.add(db);
                        Thread.ofVirtual().start(() -> pump(app, db, true));
                        Thread.ofVirtual().start(() -> pump(db, app, false));
                    } catch (IOException ex) {
                        // 닫았거나 DB에 붙지 못했습니다.
                    }
                }
            });
        }

        private void pump(Socket from, Socket to, boolean watchCommit) {
            byte[] buffer = new byte[65_536];
            try (from; to) {
                InputStream in = from.getInputStream();
                OutputStream out = to.getOutputStream();
                int count;
                while ((count = in.read(buffer)) >= 0) {
                    if (watchCommit && cutOnCommit && new String(buffer, 0, count, StandardCharsets.ISO_8859_1)
                            .toUpperCase(Locale.ROOT).endsWith("COMMIT")) {
                        return;
                    }
                    out.write(buffer, 0, count);
                }
            } catch (IOException ex) {
                // 한쪽이 끊었습니다.
            } finally {
                open.remove(from);
                open.remove(to);
            }
        }

        private void drop(Socket socket) {
            try {
                if (cut == Cut.RESET) {
                    socket.setSoLinger(true, 0);
                }
                socket.close();
            } catch (IOException ex) {
                // 이미 닫혔습니다.
            }
        }
    }
}
