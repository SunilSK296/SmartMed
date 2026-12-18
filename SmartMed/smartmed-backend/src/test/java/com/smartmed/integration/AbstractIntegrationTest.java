package com.smartmed.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Base class of the integration tests: a real MongoDB 7 <b>replica set</b> (so multi-document transactions work) is
 * started with Testcontainers (singleton container shared across IT classes so Spring's cached context stays valid)
 * and the application is started on a random port with freshly generated demo data.
 * The tests are skipped automatically when Docker is not available.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"smartmed.seed.enabled=true", "smartmed.seed.reset=true", "smartmed.engine.request-wait-ms=10000"})
@Testcontainers(disabledWithoutDocker = true)
abstract class AbstractIntegrationTest {

    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7.0");

    static {
        if (DockerClientFactory.instance().isDockerAvailable()) {
            MONGO.start();
        }
    }

    @DynamicPropertySource
    static void mongoProps(DynamicPropertyRegistry r) {
        r.add("spring.data.mongodb.uri", () -> MONGO.getReplicaSetUrl("smartmed_it"));
        r.add("smartmed.database.transactions", () -> "true");
        r.add("smartmed.jwt.secret", () -> "integration-test-secret-key-0123456789-abcdef");
    }

    @LocalServerPort
    int port;

    final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    /** Minimal response wrapper. */
    record Api(int status, String body, JsonNode json, String contentType) { }

    Api call(String method, String path, String token, Object body) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json");
            if (token != null) {
                b.header("Authorization", "Bearer " + token);
            }
            HttpRequest.BodyPublisher pub = body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body instanceof String s ? s : json.writeValueAsString(body));
            HttpResponse<byte[]> r = http.send(b.method(method, pub).build(), HttpResponse.BodyHandlers.ofByteArray());
            String text = new String(r.body(), StandardCharsets.UTF_8);
            JsonNode node = null;
            try {
                node = text.isBlank() ? null : json.readTree(text);
            } catch (Exception notJson) {
                // binary / csv response
            }
            return new Api(r.statusCode(), text, node, r.headers().firstValue("Content-Type").orElse(""));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    Api get(String path, String token) {
        return call("GET", path, token, null);
    }

    Api post(String path, String token, Object body) {
        return call("POST", path, token, body);
    }

    String login(String username, String password) {
        Api r = post("/api/v1/auth/login", null, java.util.Map.of("username", username, "password", password));
        if (r.status() != 200) {
            throw new IllegalStateException("login failed for " + username + ": " + r.status() + " " + r.body());
        }
        return r.json().get("token").asText();
    }

    String staff() { return login("staff", "Staff@12345"); }
    String inventory() { return login("inventory", "Inventory@12345"); }
    String manager() { return login("manager", "Manager@12345"); }

    /** Polls until the condition holds (background monitor / notification work is asynchronous). */
    static boolean eventually(long timeoutMs, BooleanSupplier cond) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (cond.getAsBoolean()) {
                return true;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return cond.getAsBoolean();
    }

    /** Finds a seeded medicine by its code. */
    String medicineId(String code, String token) {
        Api r = get("/api/v1/medicines?q=" + code + "&size=50", token);
        for (JsonNode m : r.json().get("content")) {
            if (code.equals(m.get("code").asText())) {
                return m.get("id").asText();
            }
        }
        throw new IllegalStateException("medicine " + code + " not seeded");
    }
}
