package dev.saddle.core;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Local-only HTTP+JSON bridge server bound strictly to 127.0.0.1.
 * Enforces Host header validation, constant-time Bearer token auth,
 * request body size limits, and tool allowlist lookup.
 */
public final class BridgeServer implements AutoCloseable {
    public static final String LOOPBACK_HOST = "127.0.0.1";
    private static final int MAX_BODY_BYTES = 1024 * 1024;
    private static final Gson GSON = new Gson();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ToolRegistry registry;
    private final String token;
    private final byte[] expectedAuthHeader;
    private final HttpServer httpServer;
    private final ExecutorService executor;
    private final SessionFile sessionFile;
    private final int port;

    private BridgeServer(
        ToolRegistry registry,
        String token,
        HttpServer httpServer,
        ExecutorService executor,
        SessionFile sessionFile
    ) {
        this.registry = registry;
        this.token = token;
        this.expectedAuthHeader = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        this.httpServer = httpServer;
        this.executor = executor;
        this.sessionFile = sessionFile;
        this.port = httpServer.getAddress().getPort();
    }

    public static BridgeServer start(ToolRegistry registry, int requestedPort, Path sessionFilePath)
        throws IOException {
        Objects.requireNonNull(registry, "registry");
        if (requestedPort < 0 || requestedPort > 65535) {
            throw new IllegalArgumentException("Port out of range: " + requestedPort);
        }

        String token = generateToken();
        InetSocketAddress bindAddress = new InetSocketAddress(
            InetAddress.getByName(LOOPBACK_HOST),
            requestedPort
        );
        HttpServer httpServer = HttpServer.create(bindAddress, 0);
        AtomicInteger threadId = new AtomicInteger(1);
        ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "saddle-bridge-" + threadId.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
        httpServer.setExecutor(executor);

        int boundPort = httpServer.getAddress().getPort();
        SessionFile sessionFile = null;
        try {
            if (sessionFilePath != null) {
                sessionFile = SessionFile.create(sessionFilePath, LOOPBACK_HOST, boundPort, token);
            }
            BridgeServer bridge = new BridgeServer(registry, token, httpServer, executor, sessionFile);
            httpServer.createContext("/", bridge::handle);
            httpServer.start();
            return bridge;
        } catch (IOException | RuntimeException e) {
            if (sessionFile != null) {
                try {
                    sessionFile.close();
                } catch (IOException suppressed) {
                    e.addSuppressed(suppressed);
                }
            }
            httpServer.stop(0);
            executor.shutdownNow();
            throw e;
        }
    }

    public int port() {
        return port;
    }

    public String token() {
        return token;
    }

    @Override
    public void close() throws IOException {
        httpServer.stop(0);
        executor.shutdownNow();
        if (sessionFile != null) {
            sessionFile.close();
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            if (!isAllowedHost(exchange.getRequestHeaders().getFirst("Host"))) {
                sendError(exchange, 403, "invalid_host", "Host header must target localhost");
                return;
            }
            if (!isAuthorized(exchange.getRequestHeaders().getFirst("Authorization"))) {
                sendError(exchange, 401, "unauthorized", "Missing or invalid Bearer token");
                return;
            }

            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            if (path == null) {
                sendError(exchange, 404, "not_found", "Unknown endpoint");
                return;
            }
            switch (path) {
                case "/health" -> handleHealth(exchange, method);
                case "/tools" -> handleTools(exchange, method);
                case "/call" -> handleCall(exchange, method);
                default -> sendError(exchange, 404, "not_found", "Unknown endpoint");
            }
        } catch (Exception e) {
            if (exchange.getResponseCode() == -1) {
                sendError(exchange, 500, "internal_error", "Request failed");
            }
        } finally {
            exchange.close();
        }
    }

    private void handleHealth(HttpExchange exchange, String method) throws IOException {
        if (!"GET".equals(method)) {
            sendError(exchange, 405, "method_not_allowed", "Use GET for /health");
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("ok", true);
        body.addProperty("status", "ready");
        sendJson(exchange, 200, body);
    }

    private void handleTools(HttpExchange exchange, String method) throws IOException {
        if (!"GET".equals(method)) {
            sendError(exchange, 405, "method_not_allowed", "Use GET for /tools");
            return;
        }
        JsonArray toolsArray = new JsonArray();
        for (SaddleTool tool : registry.list()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", tool.name());
            entry.addProperty("description", tool.description());
            entry.add("inputSchema", tool.inputSchema());
            toolsArray.add(entry);
        }
        JsonObject body = new JsonObject();
        body.addProperty("ok", true);
        body.add("tools", toolsArray);
        sendJson(exchange, 200, body);
    }

    private void handleCall(HttpExchange exchange, String method) throws IOException {
        if (!"POST".equals(method)) {
            sendError(exchange, 405, "method_not_allowed", "Use POST for /call");
            return;
        }

        byte[] rawBody = readBoundedBody(exchange.getRequestBody());
        if (rawBody == null) {
            sendError(exchange, 413, "payload_too_large", "Request body exceeds 1 MiB limit");
            return;
        }

        JsonObject request;
        try {
            JsonElement parsed = JsonParser.parseString(new String(rawBody, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                sendError(exchange, 400, "invalid_json", "Request body must be a JSON object");
                return;
            }
            request = parsed.getAsJsonObject();
        } catch (JsonParseException e) {
            sendError(exchange, 400, "invalid_json", "Malformed JSON body");
            return;
        }

        JsonElement toolField = request.get("tool");
        if (toolField == null || !toolField.isJsonPrimitive() || !toolField.getAsJsonPrimitive().isString()) {
            sendError(exchange, 400, "invalid_request", "Field 'tool' must be a string");
            return;
        }

        JsonObject args = new JsonObject();
        JsonElement argsField = request.get("args");
        if (argsField != null && !argsField.isJsonNull()) {
            if (!argsField.isJsonObject()) {
                sendError(exchange, 400, "invalid_request", "Field 'args' must be a JSON object");
                return;
            }
            args = argsField.getAsJsonObject();
        }

        Optional<SaddleTool> tool = registry.find(toolField.getAsString());
        if (tool.isEmpty()) {
            sendError(exchange, 404, "unknown_tool", "Tool is not registered");
            return;
        }

        try {
            JsonElement result = tool.get().execute(args);
            JsonObject body = new JsonObject();
            body.addProperty("ok", true);
            body.add("result", result);
            sendJson(exchange, 200, body);
        } catch (ToolException e) {
            sendError(exchange, 400, e.code(), e.getMessage());
        } catch (Exception e) {
            sendError(exchange, 500, "internal_error", "Tool execution failed");
        }
    }

    private boolean isAllowedHost(String hostHeader) {
        if (hostHeader == null) {
            return false;
        }
        String expectedIp = LOOPBACK_HOST + ":" + port;
        String expectedLocalhost = "localhost:" + port;
        return hostHeader.equals(expectedIp) || hostHeader.equals(expectedLocalhost);
    }

    private boolean isAuthorized(String authHeader) {
        if (authHeader == null) {
            return false;
        }
        byte[] actual = authHeader.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedAuthHeader, actual);
    }

    private static byte[] readBoundedBody(InputStream input) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int total = 0;
        int read;
        while ((read = input.read(chunk)) != -1) {
            total += read;
            if (total > MAX_BODY_BYTES) {
                return null;
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    private static void sendError(HttpExchange exchange, int status, String code, String message)
        throws IOException {
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        JsonObject body = new JsonObject();
        body.addProperty("ok", false);
        body.add("error", error);
        sendJson(exchange, status, body);
    }

    private static void sendJson(HttpExchange exchange, int status, JsonObject body) throws IOException {
        byte[] bytes = (GSON.toJson(body) + "\n").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static String generateToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
