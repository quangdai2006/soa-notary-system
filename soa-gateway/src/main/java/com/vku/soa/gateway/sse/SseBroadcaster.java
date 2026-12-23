package com.vku.soa.gateway.sse;

import com.google.gson.Gson;
import io.javalin.http.sse.SseClient;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public class SseBroadcaster {
    private static final Gson GSON = new Gson();
    private final Set<SseClient> clients = new CopyOnWriteArraySet<>();
    private final AtomicLong eventSeq = new AtomicLong(0);
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "gateway-sse-heartbeat");
        t.setDaemon(true);
        return t;
    });

    public SseBroadcaster() {
        heartbeat.scheduleAtFixedRate(this::sendHeartbeat, 10, 10, TimeUnit.SECONDS);
    }

    public void register(SseClient client, Object initialSnapshot) {
        client.keepAlive();
        clients.add(client);
        client.onClose(() -> clients.remove(client));
        try {
            client.sendEvent("snapshot", GSON.toJson(initialSnapshot), String.valueOf(eventSeq.incrementAndGet()));
        } catch (Exception e) {
            clients.remove(client);
        }
    }

    public void broadcast(String eventName, Object payload) {
        if (clients.isEmpty()) return;
        String id = String.valueOf(eventSeq.incrementAndGet());
        String json = (payload instanceof String s) ? s : GSON.toJson(payload);
        for (SseClient c : clients) {
            if (c.terminated()) {
                clients.remove(c);
                continue;
            }
            try {
                c.sendEvent(eventName, json, id);
            } catch (Exception e) {
                clients.remove(c);
            }
        }
    }

    private void sendHeartbeat() {
        for (SseClient c : clients) {
            if (c.terminated()) {
                clients.remove(c);
                continue;
            }
            try {
                c.sendComment("ping");
            } catch (Exception e) {
                clients.remove(c);
            }
        }
    }
}
