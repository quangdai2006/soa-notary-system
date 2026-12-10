package com.vku.soa.gateway;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.vku.soa.contract.rmi.ServiceBrokerRemote;
import com.vku.soa.gateway.metrics.GatewayMetrics;
import com.vku.soa.gateway.rmi.TopologyManager;
import com.vku.soa.gateway.saga.NotarySagaOrchestrator;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.UploadedFile;

import java.nio.charset.StandardCharsets;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class GatewayApplication {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static void main(String[] args) {
        try {
            String brokerHost = args.length >= 1 ? args[0] : "172.30.192.1";
            int brokerPort = args.length >= 2 ? Integer.parseInt(args[1]) : 1099;
            String gatewayHost = args.length >= 3 ? args[2] : "172.30.192.1";
            int httpPort = args.length >= 4 ? Integer.parseInt(args[3]) : 8080;

            System.setProperty("java.rmi.server.hostname", gatewayHost);

            Registry registry = LocateRegistry.getRegistry(brokerHost, brokerPort);
            ServiceBrokerRemote broker = (ServiceBrokerRemote) registry.lookup("ServiceBroker");

            GatewayMetrics metrics = new GatewayMetrics();
            TopologyManager topologyManager = new TopologyManager("gateway-win-1", broker);
            NotarySagaOrchestrator orchestrator = new NotarySagaOrchestrator(broker, metrics);

            Javalin app = Javalin.create().start(httpPort);

            app.before(ctx -> {
                String cid = ctx.header("X-Correlation-ID");
                if (cid == null || cid.isBlank()) {
                    cid = "CID-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
                }
                ctx.attribute("correlationId", cid);
                ctx.header("X-Correlation-ID", cid);
                ctx.contentType("application/json; charset=utf-8");
            });

            // 1. Health check
            app.get("/api/health", ctx -> {
                Map<String, Object> health = new LinkedHashMap<>();
                health.put("status", "UP");
                health.put("gateway", "gateway-win-1");
                health.put("broker", brokerHost + ":" + brokerPort);
                health.put("registeredNodesCount", topologyManager.getNodesSnapshot().size());
                ctx.result(GSON.toJson(health));
            });

            // 2. Danh sách Node & Sự kiện Topology thời gian thực
            app.get("/api/nodes", ctx -> {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("nodes", topologyManager.getNodesSnapshot());
                payload.put("recentEvents", topologyManager.getRecentEvents());
                ctx.result(GSON.toJson(payload));
            });

            // 3. Thống kê hiệu năng & Giao dịch Saga
            app.get("/api/metrics", ctx -> ctx.result(GSON.toJson(metrics.snapshot())));

            // 4. Công chứng tài liệu phân tán (Multipart hoặc JSON)
            app.post("/api/notarize", ctx -> handleNotarize(ctx, orchestrator));

            // 5. Xác minh tính toàn vẹn & Chữ ký số RSA-2048
            app.post("/api/verify", ctx -> handleVerify(ctx, orchestrator));

            System.out.println("==========================================================");
            System.out.println("  SOA API GATEWAY & SAGA ORCHESTRATOR ONLINE");
            System.out.println("  HTTP/1.1 : http://localhost:" + httpPort);
            System.out.println("  RMI Host : " + gatewayHost + " (Callback Enabled)");
            System.out.println("  Broker   : " + brokerHost + ":" + brokerPort);
            System.out.println("==========================================================");

        } catch (Exception e) {
            System.err.println("[FATAL] GatewayApplication loi khoi dong: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void handleNotarize(Context ctx, NotarySagaOrchestrator orchestrator) {
        String cid = ctx.attribute("correlationId");
        try {
            String fileName;
            String author;
            byte[] fileBytes;
            boolean simulateFailure;

            String contentType = ctx.contentType() != null ? ctx.contentType() : "";
            if (contentType.contains("multipart/form-data")) {
                UploadedFile uploaded = ctx.uploadedFile("file");
                if (uploaded == null) {
                    ctx.status(400).result(GSON.toJson(Map.of("error", "Thieu truong tep 'file'")));
                    return;
                }
                fileName = uploaded.filename();
                author = ctx.formParam("author") != null ? ctx.formParam("author") : "Anonymous";
                simulateFailure = Boolean.parseBoolean(ctx.formParam("simulateFailure"));
                fileBytes = uploaded.content().readAllBytes();
            } else {
                JsonObject json = GSON.fromJson(ctx.body(), JsonObject.class);
                fileName = json.has("fileName") ? json.get("fileName").getAsString() : "document.txt";
                author = json.has("author") ? json.get("author").getAsString() : "Anonymous";
                simulateFailure = json.has("simulateFailure") && json.get("simulateFailure").getAsBoolean();
                if (json.has("contentBase64")) {
                    fileBytes = Base64.getDecoder().decode(json.get("contentBase64").getAsString());
                } else if (json.has("contentText")) {
                    fileBytes = json.get("contentText").getAsString().getBytes(StandardCharsets.UTF_8);
                } else {
                    ctx.status(400).result(GSON.toJson(Map.of("error", "Thieu noi dung tai lieu")));
                    return;
                }
            }

            NotarySagaOrchestrator.SagaExecutionResponse response =
                    orchestrator.executeNotarizeSaga(cid, fileName, author, fileBytes, simulateFailure);

            Object txId = response.body.get("txId");
            if (txId != null) {
                ctx.header("X-Transaction-ID", txId.toString());
            }
            ctx.status(response.httpStatus).result(GSON.toJson(response.body));
        } catch (Exception e) {
            ctx.status(500).result(GSON.toJson(Map.of("error", "Loi Gateway: " + e.getMessage(), "correlationId", cid)));
        }
    }

    private static void handleVerify(Context ctx, NotarySagaOrchestrator orchestrator) {
        String cid = ctx.attribute("correlationId");
        try {
            byte[] fileBytes;
            String contentType = ctx.contentType() != null ? ctx.contentType() : "";
            if (contentType.contains("multipart/form-data")) {
                UploadedFile uploaded = ctx.uploadedFile("file");
                if (uploaded == null) {
                    ctx.status(400).result(GSON.toJson(Map.of("error", "Thieu truong tep 'file'")));
                    return;
                }
                fileBytes = uploaded.content().readAllBytes();
            } else {
                JsonObject json = GSON.fromJson(ctx.body(), JsonObject.class);
                if (json.has("contentBase64")) {
                    fileBytes = Base64.getDecoder().decode(json.get("contentBase64").getAsString());
                } else {
                    fileBytes = json.get("contentText").getAsString().getBytes(StandardCharsets.UTF_8);
                }
            }

            Map<String, Object> result = orchestrator.verifyDocument(cid, fileBytes);
            ctx.status(200).result(GSON.toJson(result));
        } catch (Exception e) {
            ctx.status(500).result(GSON.toJson(Map.of("error", "Loi xac minh: " + e.getMessage(), "correlationId", cid)));
        }
    }
}