import com.google.gson.*;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

import static java.nio.charset.StandardCharsets.UTF_8;

final class ScanHttpServer implements AutoCloseable {
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private static final int MAX_BODY = 4096;
    private final HttpServer server;
    private final ExecutorService workers = Executors.newFixedThreadPool(4);
    private final Map<String, String> tokens;
    private final BarcodeProcessor processor;

    ScanHttpServer(InputConfig config, BarcodeProcessor processor) throws IOException {
        this.processor = processor;
        tokens = config.tokens();
        server = HttpServer.create(new InetSocketAddress(config.bind(), config.httpPort()), 32);
        server.createContext("/api/scans", this::handle);
        server.setExecutor(workers);
        server.start();
    }

    int port() { return server.getAddress().getPort(); }

    private String station(HttpExchange request) {
        var headers = request.getRequestHeaders().get("Authorization");
        if (headers == null || headers.size() != 1) return null;
        String header = headers.get(0);
        if (!header.regionMatches(true, 0, "Bearer ", 0, 7)) return null;
        byte[] token = header.substring(7).getBytes(UTF_8);
        for (var entry : tokens.entrySet()) {
            if (MessageDigest.isEqual(entry.getValue().getBytes(UTF_8), token)) return entry.getKey();
        }
        return null;
    }

    private static void reject(HttpExchange request, int status) throws IOException {
        org.slf4j.LoggerFactory.getLogger(ScanHttpServer.class).warn("Rejected HTTP scan status={}", status);
        request.sendResponseHeaders(status, -1);
    }

    private void handle(HttpExchange request) throws IOException {
        try (request) {
            if (!request.getRequestURI().getRawPath().equals("/api/scans")) {
                reject(request, 404);
                return;
            }
            if (!"POST".equals(request.getRequestMethod())) {
                request.getResponseHeaders().set("Allow", "POST");
                reject(request, 405);
                return;
            }
            String id = station(request);
            if (id == null) {
                request.getResponseHeaders().set("WWW-Authenticate", "Bearer");
                reject(request, 401);
                return;
            }
            String type = request.getRequestHeaders().getFirst("Content-Type");
            String mime = type == null ? "" : type.split(";", 2)[0].trim();
            boolean json = "application/json".equalsIgnoreCase(mime);
            if (!json && !"text/plain".equalsIgnoreCase(mime)) {
                reject(request, 415);
                return;
            }
            byte[] body = request.getRequestBody().readNBytes(MAX_BODY + 1);
            if (body.length > MAX_BODY) {
                reject(request, 413);
                return;
            }
            String barcode;
            try {
                barcode = UTF_8.newDecoder().decode(ByteBuffer.wrap(body)).toString();
                if (json) {
                    JsonObject obj = JSON.fromJson(barcode, JsonObject.class);
                    JsonElement code = obj == null ? null : obj.get("barcode");
                    if (code == null || obj.size() != 1 || !code.isJsonPrimitive()
                            || !code.getAsJsonPrimitive().isString()) {
                        reject(request, 400);
                        return;
                    }
                    barcode = code.getAsString();
                }
            } catch (JsonParseException | CharacterCodingException invalid) {
                reject(request, 400);
                return;
            }
            var result = processor.process(new ScanEvent(id, barcode.strip(), Instant.now(), ScanEvent.Source.HTTP, id));
            int status = switch (result) {
                case SELECTED, ASSIGNED -> 200;
                case INVALID -> 422;
                case NO_CONTAINER -> 409;
                case WRITE_FAILED -> 500;
            };
            byte[] response = JSON.toJson(Map.of("result", result)).getBytes(UTF_8);
            request.getResponseHeaders().set("Content-Type", "application/json");
            request.sendResponseHeaders(status, response.length);
            request.getResponseBody().write(response);
        }
    }

    @Override public void close() {
        server.stop(1);
        workers.shutdownNow();
    }
}
