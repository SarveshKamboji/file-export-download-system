package com.growfin.export;

import com.growfin.export.repository.AppUserRepository;
import com.growfin.export.worker.ExportWorker;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.zip.GZIPInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExportSystemIntegrationTest {

    private static final String JWT_SECRET = "integration-test-jwt-secret-key-32-bytes!";
    private static final String S3_ACCESS = "testaccess";
    private static final String S3_SECRET = "testsecret123";
    private static final String S3_BUCKET = "exports";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18");

    @Container
    static final GenericContainer<?> SILO = new GenericContainer<>("pgsty/silo:RELEASE.2026-12-07T07-00-00Z")
            .withExposedPorts(9000)
            .withEnv("MINIO_ROOT_USER", S3_ACCESS)
            .withEnv("MINIO_ROOT_PASSWORD", S3_SECRET)
            .withCommand("server", "/data")
            .waitingFor(Wait.forHttp("/minio/health/live").forPort(9000));

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        String s3Url = "http://" + SILO.getHost() + ":" + SILO.getMappedPort(9000);
        registry.add("app.storage.mode", () -> "s3");
        registry.add("app.storage.endpoint", () -> s3Url);
        registry.add("app.storage.public-endpoint", () -> s3Url);
        registry.add("app.storage.bucket", () -> S3_BUCKET);
        registry.add("app.storage.region", () -> "us-east-1");
        registry.add("app.storage.access-key", () -> S3_ACCESS);
        registry.add("app.storage.secret-key", () -> S3_SECRET);
        registry.add("app.storage.path-style", () -> "true");
        registry.add("app.security.jwt-secret", () -> JWT_SECRET);
        registry.add("app.worker.enabled", () -> "false");
    }

    private static S3Client s3Client;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AppUserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ExportWorker exportWorker;

    @Autowired
    private JsonMapper json;

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @BeforeAll
    static void createBucket() {
        String s3Url = "http://" + SILO.getHost() + ":" + SILO.getMappedPort(9000);
        s3Client = S3Client.builder()
                .endpointOverride(URI.create(s3Url))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(S3_ACCESS, S3_SECRET)))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
        s3Client.createBucket(CreateBucketRequest.builder().bucket(S3_BUCKET).build());
    }

    @BeforeEach
    void resetDatabase() {
        jdbc.execute("TRUNCATE export_job, export_definition, invoice, app_user RESTART IDENTITY CASCADE");
        userRepository.upsert("alice", passwordEncoder.encode("alice-pw"), "ADMIN");
        userRepository.upsert("bob", passwordEncoder.encode("bob-pw"), "ADMIN");
        userRepository.upsert("charlie", passwordEncoder.encode("charlie-pw"), "VIEWER");
        jdbc.update("""
                INSERT INTO invoice (invoice_no, customer_name, amount, currency, status, issued_on, due_on)
                VALUES
                  ('INV-001', 'Globex, Inc.', 1500.50, 'USD', 'OVERDUE', DATE '2026-01-10', DATE '2026-02-10'),
                  ('INV-002', '=Formula Co', 2500.00, 'INR', 'OVERDUE', DATE '2026-01-15', DATE '2026-02-15'),
                  ('INV-003', 'Initech "India"', 900.00, 'GBP', 'PAID', DATE '2026-01-20', DATE '2026-02-20')
                """);
    }

    @Test
    void healthAndLoginArePublicWhileApiEnforcesJwtAndRoles() throws Exception {
        var healthRes = http.send(
                HttpRequest.newBuilder(uri("/actuator/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(healthRes.statusCode()).isEqualTo(200);
        assertThat(healthRes.body()).contains("UP");

        var unauthRes = http.send(
                HttpRequest.newBuilder(uri("/api/exports")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(unauthRes.statusCode()).isEqualTo(401);

        String expiredJwt = mintExpiredJwt("alice", "ADMIN");
        var expiredRes = http.send(
                HttpRequest.newBuilder(uri("/api/exports"))
                        .header("Authorization", "Bearer " + expiredJwt)
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(expiredRes.statusCode()).isEqualTo(401);

        // Wrong password rejected
        var badLogin = postJson("/api/auth/login", null, """
                {"username":"charlie","password":"wrong"}
                """);
        assertThat(badLogin.statusCode()).isEqualTo(401);

        // Viewer login succeeds, can read, but gets 403 on definition mutations
        String viewerJwt = login("charlie", "charlie-pw");
        var meRes = get("/api/auth/me", viewerJwt);
        assertThat(meRes.statusCode()).isEqualTo(200);
        assertThat(json.readTree(meRes.body()).get("role").asText()).isEqualTo("VIEWER");

        assertThat(get("/api/exports", viewerJwt).statusCode()).isEqualTo(200);
        var forbiddenDef = postJson("/api/export-definitions", viewerJwt, """
                {"name":"Blocked","columns":["invoiceNo"],"filters":{},"format":"CSV"}
                """);
        assertThat(forbiddenDef.statusCode()).isEqualTo(403);
        assertThat(json.readTree(forbiddenDef.body()).get("code").asText()).isEqualTo("FORBIDDEN");

        var forbiddenUsers = get("/api/users", viewerJwt);
        assertThat(forbiddenUsers.statusCode()).isEqualTo(403);
    }

    @Test
    void endToEndExportFlowWithSiloPresignedDownloadAndExpiry() throws Exception {
        String aliceJwt = login("alice", "alice-pw");
        String bobJwt = login("bob", "bob-pw");

        // 1. Alice (ADMIN) creates a definition
        var defRes = postJson("/api/export-definitions", aliceJwt, """
                {
                  "name": "Overdue Report",
                  "columns": ["invoiceNo", "customerName", "amount", "status"],
                  "filters": {"status": ["OVERDUE"], "amountMin": 1000},
                  "format": "CSV"
                }
                """);
        assertThat(defRes.statusCode()).isEqualTo(201);
        long defId = json.readTree(defRes.body()).get("id").asLong();

        // 2. Preview returns the 2 matching rows
        var previewRes = postJson("/api/export-definitions/" + defId + "/preview", aliceJwt, "{}");
        assertThat(previewRes.statusCode()).isEqualTo(200);
        assertThat(json.readTree(previewRes.body()).get("rows")).hasSize(2);

        // 3. Alice starts an export job
        var createJobRes = postJson("/api/exports", aliceJwt, "{\"definitionId\":" + defId + "}");
        assertThat(createJobRes.statusCode()).isEqualTo(202);
        long jobId = json.readTree(createJobRes.body()).get("id").asLong();

        // 4. Before worker runs, download returns 409 Conflict
        var notReadyRes = get("/api/exports/" + jobId + "/download-url", aliceJwt);
        assertThat(notReadyRes.statusCode()).isEqualTo(409);

        // 5. Shared definitions: Bob & Charlie (VIEWER) can view & preview Alice's definition, and Charlie can run an export
        String charlieJwt = login("charlie", "charlie-pw");
        assertThat(get("/api/export-definitions/" + defId, bobJwt).statusCode()).isEqualTo(200);
        assertThat(get("/api/export-definitions/" + defId, charlieJwt).statusCode()).isEqualTo(200);
        assertThat(postJson("/api/export-definitions/" + defId + "/preview", charlieJwt, "{}").statusCode()).isEqualTo(200);

        var charlieJobRes = postJson("/api/exports", charlieJwt, "{\"definitionId\":" + defId + "}");
        assertThat(charlieJobRes.statusCode()).isEqualTo(202);
        long charlieJobId = json.readTree(charlieJobRes.body()).get("id").asLong();

        // Personal export history & downloads remain user-specific (404 across users)
        assertThat(get("/api/exports/" + jobId, bobJwt).statusCode()).isEqualTo(404);
        assertThat(get("/api/exports/" + jobId, charlieJwt).statusCode()).isEqualTo(404);
        assertThat(get("/api/exports/" + charlieJobId, aliceJwt).statusCode()).isEqualTo(404);

        // 6. Worker claims job via SKIP LOCKED, streams rows, uploads gzip CSV to Silo
        exportWorker.pollNextJob();

        var jobStatusRes = get("/api/exports/" + jobId, aliceJwt);
        assertThat(jobStatusRes.statusCode()).isEqualTo(200);
        JsonNode jobJson = json.readTree(jobStatusRes.body());
        assertThat(jobJson.get("status").asText()).isEqualTo("READY");
        assertThat(jobJson.get("rowCount").asLong()).isEqualTo(2L);
        assertThat(jobJson.get("fileSize").asLong()).isGreaterThan(0L);

        // 7. History filter matches READY
        var historyRes = get("/api/exports?status=READY", aliceJwt);
        assertThat(historyRes.statusCode()).isEqualTo(200);
        assertThat(json.readTree(historyRes.body()).get("total").asLong()).isEqualTo(1L);

        // 8. Download endpoint returns 302 Location, and download-url returns presigned URL
        var redirectRes = get("/api/exports/" + jobId + "/download", aliceJwt);
        assertThat(redirectRes.statusCode()).isEqualTo(302);
        String presignedLocation = redirectRes.headers().firstValue("Location").orElseThrow();

        var dlUrlRes = get("/api/exports/" + jobId + "/download-url", aliceJwt);
        assertThat(dlUrlRes.statusCode()).isEqualTo(200);
        String presignedUrl = json.readTree(dlUrlRes.body()).get("url").asText();
        assertThat(presignedLocation).contains("/exports/exports/" + jobId + "-1.csv.gz");

        // 9. Fetch actual file from Silo using presigned URL and inspect gzipped CSV content
        var s3Download = http.send(
                HttpRequest.newBuilder(URI.create(presignedUrl)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()
        );
        assertThat(s3Download.statusCode()).isEqualTo(200);
        String csvText;
        try (var gz = new GZIPInputStream(new ByteArrayInputStream(s3Download.body()))) {
            csvText = new String(gz.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThat(csvText).startsWith("\uFEFFinvoiceNo,customerName,amount,status");
        assertThat(csvText).contains("INV-001,\"Globex, Inc.\",1500.50,OVERDUE");
        assertThat(csvText).contains("INV-002,'=Formula Co,2500.00,OVERDUE");
        assertThat(csvText).doesNotContain("INV-003");

        // 10. Simulate expiry: download returns 410 immediately; cleanup removes object and sets EXPIRED
        jdbc.update("UPDATE export_job SET expires_at = now() - interval '1 minute' WHERE id = ?", jobId);
        assertThat(get("/api/exports/" + jobId + "/download", aliceJwt).statusCode()).isEqualTo(410);
        assertThat(get("/api/exports/" + jobId + "/download-url", aliceJwt).statusCode()).isEqualTo(410);

        exportWorker.expireReadyJobs();
        assertThat(json.readTree(get("/api/exports/" + jobId, aliceJwt).body()).get("status").asText())
                .isEqualTo("EXPIRED");
        assertThatThrownBy(() -> s3Client.headObject(HeadObjectRequest.builder()
                .bucket(S3_BUCKET)
                .key("exports/" + jobId + "-1.csv.gz")
                .build()))
                .isInstanceOf(NoSuchKeyException.class);
    }

    @Test
    void workerRetriesAndEventuallyMarksJobFailedOnPersistentError() {
        jdbc.update("""
                INSERT INTO export_definition (owner, name, columns, filters)
                VALUES ('alice', 'Broken', '["unknownCol"]', '{}')
                """);
        Long defId = jdbc.queryForObject("SELECT id FROM export_definition WHERE owner = 'alice'", Long.class);
        jdbc.update("""
                INSERT INTO export_job (definition_id, owner, columns, filters, status)
                VALUES (?, 'alice', '["unknownCol"]', '{}', 'QUEUED')
                """, defId);
        Long jobId = jdbc.queryForObject("SELECT id FROM export_job WHERE owner = 'alice'", Long.class);

        // Attempt 1 fails -> requeued with delay
        exportWorker.pollNextJob();
        String status1 = jdbc.queryForObject("SELECT status FROM export_job WHERE id = ?", String.class, jobId);
        Integer attempts1 = jdbc.queryForObject("SELECT attempts FROM export_job WHERE id = ?", Integer.class, jobId);
        assertThat(status1).isEqualTo("QUEUED");
        assertThat(attempts1).isEqualTo(1);

        // Fast-forward attempt 2 & 3 -> FAILED
        jdbc.update("UPDATE export_job SET next_attempt_at = now() - interval '1 second' WHERE id = ?", jobId);
        exportWorker.pollNextJob();
        jdbc.update("UPDATE export_job SET next_attempt_at = now() - interval '1 second' WHERE id = ?", jobId);
        exportWorker.pollNextJob();

        var row = jdbc.queryForMap("SELECT status, attempts, last_error FROM export_job WHERE id = ?", jobId);
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("attempts")).isEqualTo(3);
        assertThat((String) row.get("last_error")).contains("Unsupported export column");
    }

    @Test
    void enforcesActiveExportJobLimitPerUserIgnoringCompletedAndFailedJobs() throws Exception {
        String aliceJwt = login("alice", "alice-pw");
        String charlieJwt = login("charlie", "charlie-pw");

        var defRes = postJson("/api/export-definitions", aliceJwt, """
                {"name":"Active Limit Test","columns":["invoiceNo"],"filters":{},"format":"CSV"}
                """);
        long defId = json.readTree(defRes.body()).get("id").asLong();

        // Seed 1 READY and 1 FAILED job for alice — these must NOT count as active
        jdbc.update("""
                INSERT INTO export_job (definition_id, owner, columns, filters, status)
                VALUES
                  (?, 'alice', '["invoiceNo"]', '{}', 'READY'),
                  (?, 'alice', '["invoiceNo"]', '{}', 'FAILED')
                """, defId, defId);

        // Alice can queue 5 active jobs
        for (int i = 0; i < 5; i++) {
            var res = postJson("/api/exports", aliceJwt, "{\"definitionId\":" + defId + "}");
            assertThat(res.statusCode()).isEqualTo(202);
        }

        // Alice's 6th active job is rejected with 429 + Retry-After
        var sixthRes = postJson("/api/exports", aliceJwt, "{\"definitionId\":" + defId + "}");
        assertThat(sixthRes.statusCode()).isEqualTo(429);
        assertThat(sixthRes.headers().firstValue("Retry-After")).isPresent();
        assertThat(json.readTree(sixthRes.body()).get("code").asText())
                .isEqualTo("ACTIVE_EXPORT_LIMIT_EXCEEDED");

        // Charlie has an independent limit and can still queue an export
        var charlieRes = postJson("/api/exports", charlieJwt, "{\"definitionId\":" + defId + "}");
        assertThat(charlieRes.statusCode()).isEqualTo(202);
    }

    private String login(String username, String password) throws Exception {
        var res = postJson("/api/auth/login", null,
                "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
        assertThat(res.statusCode()).isEqualTo(200);
        return json.readTree(res.body()).get("token").asText();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private HttpResponse<String> get(String path, String jwt) throws Exception {
        return http.send(
                HttpRequest.newBuilder(uri(path))
                        .header("Authorization", "Bearer " + jwt)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> postJson(String path, String jwt, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (jwt != null) {
            builder.header("Authorization", "Bearer " + jwt);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String mintExpiredJwt(String subject, String role) throws Exception {
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        String header = b64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        long exp = Instant.now().minusSeconds(60).getEpochSecond();
        String payloadJson = "{\"sub\":\"" + subject + "\",\"role\":\"" + role + "\",\"exp\":" + exp + "}";
        String payload = b64.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + payload;

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(JWT_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = b64.encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));
        return signingInput + "." + sig;
    }
}
