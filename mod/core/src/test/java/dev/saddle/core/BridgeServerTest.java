package dev.saddle.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class BridgeServerTest {
    @TempDir
    Path tempDir;

    @Test
    void enforcesAuthHostCheckAllowlistAndSafeErrors() throws Exception {
        ToolRegistry registry = new ToolRegistry();
        registry.register(new SaddleTool() {
            @Override
            public String name() {
                return "demo.add";
            }

            @Override
            public String description() {
                return "Adds a and b";
            }

            @Override
            public JsonElement execute(JsonObject args) throws ToolException {
                if (!args.has("a") || !args.has("b")) {
                    throw new ToolException("missing_arg", "Fields 'a' and 'b' are required");
                }
                JsonObject result = new JsonObject();
                result.addProperty("sum", args.get("a").getAsInt() + args.get("b").getAsInt());
                return result;
            }
        });
        registry.register(new SaddleTool() {
            @Override
            public String name() {
                return "demo.crash";
            }

            @Override
            public String description() {
                return "Throws an unexpected runtime error";
            }

            @Override
            public JsonElement execute(JsonObject args) {
                throw new IllegalStateException("secret internal detail");
            }
        });

        Path sessionPath = tempDir.resolve(".saddle/session.json");
        HttpClient client = HttpClient.newHttpClient();

        try (BridgeServer server = BridgeServer.start(registry, 0, sessionPath)) {
            assertTrue(Files.exists(sessionPath));
            if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                String perms = PosixFilePermissions.toString(Files.getPosixFilePermissions(sessionPath));
                assertEquals("rw-------", perms);
            }

            String baseUrl = "http://127.0.0.1:" + server.port();

            HttpResponse<String> unauth = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(401, unauth.statusCode());

            HttpResponse<String> wrongToken = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/health"))
                    .header("Authorization", "Bearer wrong-token")
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(401, wrongToken.statusCode());

            assertEquals(403, sendRawHostHeader(server.port(), "evil.example", server.token()));

            HttpResponse<String> health = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/health"))
                    .header("Authorization", "Bearer " + server.token())
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, health.statusCode());
            assertTrue(JsonParser.parseString(health.body()).getAsJsonObject().get("ok").getAsBoolean());

            HttpResponse<String> tools = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/tools"))
                    .header("Authorization", "Bearer " + server.token())
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, tools.statusCode());
            assertEquals(2, JsonParser.parseString(tools.body()).getAsJsonObject().getAsJsonArray("tools").size());

            HttpResponse<String> okCall = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/call"))
                    .header("Authorization", "Bearer " + server.token())
                    .POST(HttpRequest.BodyPublishers.ofString("{\"tool\":\"demo.add\",\"args\":{\"a\":2,\"b\":3}}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, okCall.statusCode());
            assertEquals(
                5,
                JsonParser.parseString(okCall.body())
                    .getAsJsonObject()
                    .getAsJsonObject("result")
                    .get("sum")
                    .getAsInt()
            );

            HttpResponse<String> unknownCall = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/call"))
                    .header("Authorization", "Bearer " + server.token())
                    .POST(HttpRequest.BodyPublishers.ofString("{\"tool\":\"os.exec\",\"args\":{}}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(404, unknownCall.statusCode());

            HttpResponse<String> toolError = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/call"))
                    .header("Authorization", "Bearer " + server.token())
                    .POST(HttpRequest.BodyPublishers.ofString("{\"tool\":\"demo.add\",\"args\":{}}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(400, toolError.statusCode());
            assertEquals(
                "missing_arg",
                JsonParser.parseString(toolError.body())
                    .getAsJsonObject()
                    .getAsJsonObject("error")
                    .get("code")
                    .getAsString()
            );

            HttpResponse<String> crashCall = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/call"))
                    .header("Authorization", "Bearer " + server.token())
                    .POST(HttpRequest.BodyPublishers.ofString("{\"tool\":\"demo.crash\",\"args\":{}}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(500, crashCall.statusCode());
            assertFalse(crashCall.body().contains("secret internal detail"));
        }

        assertFalse(Files.exists(sessionPath));
    }

    @Test
    void rejectsOversizedCallBodyWith413() throws Exception {
        Path sessionPath = tempDir.resolve(".saddle/session.json");
        HttpClient client = HttpClient.newHttpClient();
        String oversizedBody = "a".repeat(1024 * 1024 + 1);

        try (BridgeServer server = BridgeServer.start(new ToolRegistry(), 0, sessionPath)) {
            HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/call"))
                    .header("Authorization", "Bearer " + server.token())
                    .POST(HttpRequest.BodyPublishers.ofString(oversizedBody))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(413, response.statusCode());
            assertEquals(
                "payload_too_large",
                JsonParser.parseString(response.body())
                    .getAsJsonObject()
                    .getAsJsonObject("error")
                    .get("code")
                    .getAsString()
            );
        }
    }

    private static int sendRawHostHeader(int port, String hostHeader, String token) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            String raw = "GET /health HTTP/1.1\r\n"
                + "Host: " + hostHeader + "\r\n"
                + "Authorization: Bearer " + token + "\r\n"
                + "Connection: close\r\n\r\n";
            OutputStream out = socket.getOutputStream();
            out.write(raw.getBytes(StandardCharsets.UTF_8));
            out.flush();
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)
            );
            String statusLine = reader.readLine();
            return Integer.parseInt(statusLine.split(" ")[1]);
        }
    }
}
