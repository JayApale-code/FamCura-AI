package com.famcura.service.chat;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * Thread-safe Server-Sent Events (SSE) broker for real-time Family Chat updates.
 *
 * Uses Spring MVC {@link SseEmitter} (built into spring-boot-starter-webmvc):
 * - Zero extra dependencies.
 * - Authenticated via standard Authorization: Bearer JWT header (never in URL query string).
 * - Compatible with Render HTTP/HTTPS reverse proxies.
 * - Tracks live online participant IDs per group and revokes streams immediately on removal.
 */
@Slf4j
@Component
public class ChatEventBroker {

    private static final long SSE_TIMEOUT_MS = 30L * 60L * 1000L; // 30 min (client auto-reconnects)

    private record Subscriber(Long userId, SseEmitter emitter) {}

    private final Map<Long, CopyOnWriteArrayList<Subscriber>> groupSubscribers = new ConcurrentHashMap<>();

    public SseEmitter subscribe(Long groupId, Long userId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        Subscriber subscriber = new Subscriber(userId, emitter);

        CopyOnWriteArrayList<Subscriber> list =
                groupSubscribers.computeIfAbsent(groupId, k -> new CopyOnWriteArrayList<>());
        boolean wasOffline = list.stream().noneMatch(s -> s.userId().equals(userId));
        list.add(subscriber);

        Runnable cleanup = () -> {
            CopyOnWriteArrayList<Subscriber> current = groupSubscribers.get(groupId);
            if (current != null) {
                current.remove(subscriber);
                boolean stillOnline = current.stream().anyMatch(s -> s.userId().equals(userId));
                if (current.isEmpty()) {
                    groupSubscribers.remove(groupId, current);
                }
                if (!stillOnline) {
                    broadcast(groupId, "presence", Map.of(
                            "groupId", groupId,
                            "onlineUserIds", getOnlineUserIds(groupId)
                    ));
                }
            }
        };

        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> {
            cleanup.run();
            emitter.complete();
        });
        emitter.onError(ex -> cleanup.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of(
                            "groupId", groupId,
                            "onlineUserIds", getOnlineUserIds(groupId),
                            "timestamp", Instant.now().toString()
                    )));
        } catch (IOException ex) {
            cleanup.run();
            emitter.completeWithError(ex);
            return emitter;
        }

        if (wasOffline) {
            broadcast(groupId, "presence", Map.of(
                    "groupId", groupId,
                    "onlineUserIds", getOnlineUserIds(groupId)
            ));
        }

        return emitter;
    }

    public Set<Long> getOnlineUserIds(Long groupId) {
        CopyOnWriteArrayList<Subscriber> list = groupSubscribers.get(groupId);
        if (list == null || list.isEmpty()) {
            return Set.of();
        }
        return list.stream().map(Subscriber::userId).collect(Collectors.toSet());
    }

    public void broadcast(Long groupId, String eventName, Object payload) {
        CopyOnWriteArrayList<Subscriber> list = groupSubscribers.get(groupId);
        if (list == null || list.isEmpty()) return;

        List<Subscriber> dead = new ArrayList<>();
        for (Subscriber sub : list) {
            try {
                sub.emitter().send(SseEmitter.event().name(eventName).data(payload));
            } catch (Exception ex) {
                dead.add(sub);
            }
        }
        if (!dead.isEmpty()) {
            list.removeAll(dead);
            if (list.isEmpty()) {
                groupSubscribers.remove(groupId, list);
            }
        }
    }

    public void disconnectUser(Long groupId, Long userId) {
        CopyOnWriteArrayList<Subscriber> list = groupSubscribers.get(groupId);
        if (list == null) return;
        List<Subscriber> toClose = list.stream()
                .filter(s -> s.userId().equals(userId))
                .toList();
        for (Subscriber sub : toClose) {
            list.remove(sub);
            try {
                sub.emitter().send(SseEmitter.event()
                        .name("access.revoked")
                        .data(Map.of("groupId", groupId)));
                sub.emitter().complete();
            } catch (Exception ignored) {
                // Already closed
            }
        }
        broadcast(groupId, "presence", Map.of(
                "groupId", groupId,
                "onlineUserIds", getOnlineUserIds(groupId)
        ));
    }

    @Scheduled(fixedRate = 25000L)
    public void sendHeartbeats() {
        for (Map.Entry<Long, CopyOnWriteArrayList<Subscriber>> entry : groupSubscribers.entrySet()) {
            CopyOnWriteArrayList<Subscriber> list = entry.getValue();
            if (list == null || list.isEmpty()) continue;
            List<Subscriber> dead = new ArrayList<>();
            for (Subscriber sub : list) {
                try {
                    sub.emitter().send(SseEmitter.event().comment("ping"));
                } catch (Exception ex) {
                    dead.add(sub);
                }
            }
            if (!dead.isEmpty()) {
                list.removeAll(dead);
            }
        }
    }
}
