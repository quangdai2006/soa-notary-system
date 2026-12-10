package com.vku.soa.client.net;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

public class GatewayApiClient {
    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();
    private final String baseUrl;
    private final HttpClient httpClient;

    public static class ApiResponse {
        public final int statusCode;
        public final String correlationId;
        public final String transactionId;
        public final String rawJson;
        public final JsonObject json;

        public ApiResponse(int statusCode, String correlationId, String transactionId, String rawJson) {
            this.statusCode = statusCode;
            this.correlationId = correlationId;
            this.transactionId = transactionId;
            this.rawJson = rawJson;
            JsonObject parsed = null;
            try {
                parsed = JsonParser.parseString(rawJson).getAsJsonObject();
            } catch (Exception ignored) {
            }
            this.json = parsed;
        }

        public String prettyBody() {
            return json != null ? PRETTY_GSON.toJson(json) : rawJson;
        }
    }

    public GatewayApiClient(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public ApiResponse notarize(String fileName, String author, byte[] fileBytes, boolean simulateFailure) throws Exception {
        String cid = "UI-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        JsonObject payload = new JsonObject();
        payload.addProperty("fileName", fileName);
        payload.addProperty("author", author);
        payload.addProperty("contentBase64", Base64.getEncoder().encodeToString(fileBytes));
        payload.addProperty("simulateFailure", simulateFailure);

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/notarize"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("X-Correlation-ID", cid)
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        String respCid = resp.headers().firstValue("X-Correlation-ID").orElse(cid);
        String respTx = resp.headers().firstValue("X-Transaction-ID").orElse("-");
        return new ApiResponse(resp.statusCode(), respCid, respTx, resp.body());
    }

    public ApiResponse verify(byte[] fileBytes) throws Exception {
        String cid = "VRF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        JsonObject payload = new JsonObject();
        payload.addProperty("contentBase64", Base64.getEncoder().encodeToString(fileBytes));

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/verify"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("X-Correlation-ID", cid)
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        String respCid = resp.headers().firstValue("X-Correlation-ID").orElse(cid);
        return new ApiResponse(resp.statusCode(), respCid, "-", resp.body());
    }

    public ApiResponse getNodes() throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/nodes"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new ApiResponse(resp.statusCode(), "-", "-", resp.body());
    }

    public ApiResponse getMetrics() throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/metrics"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new ApiResponse(resp.statusCode(), "-", "-", resp.body());
    }
}