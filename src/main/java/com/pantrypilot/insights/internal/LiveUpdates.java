package com.pantrypilot.insights.internal;

import com.pantrypilot.shared.HouseholdAccess;
import com.pantrypilot.shared.events.DishCooked;
import com.pantrypilot.shared.events.InventoryChanged;
import com.pantrypilot.shared.events.ItemExpiringSoon;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Server-sent events telling every open dashboard of a household that something changed, so it
 * reloads instead of waiting for a manual refresh. Events carry no household data: clients re-read
 * through the normal member-checked endpoints.
 */
@Service
class LiveUpdates {
    record Listener(long userId, SseEmitter emitter) {}

    private final HouseholdAccess access;
    private final Duration timeout;
    private final Map<Long, Set<Listener>> listeners = new ConcurrentHashMap<>();

    LiveUpdates(HouseholdAccess access, @Value("${pantrypilot.insights.live-timeout:PT30M}") Duration timeout) {
        this.access = access;
        this.timeout = timeout;
    }

    SseEmitter open(long household, long user) {
        if (!access.isMember(household, user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Household membership required");
        }
        var emitter = new SseEmitter(timeout.toMillis());
        var listener = new Listener(user, emitter);
        listeners.computeIfAbsent(household, k -> new CopyOnWriteArraySet<>()).add(listener);
        Runnable remove = () -> drop(household, listener);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        send(household, listener, "ready");
        return emitter;
    }

    int listening(long household) {
        return listeners.getOrDefault(household, Set.of()).size();
    }

    // After commit, so a client that reloads straight away sees the change.
    @TransactionalEventListener(fallbackExecution = true)
    void inventory(InventoryChanged event) {
        broadcast(event.householdId(), "inventory");
    }

    @TransactionalEventListener(fallbackExecution = true)
    void cooked(DishCooked event) {
        broadcast(event.householdId(), "notification");
    }

    @TransactionalEventListener(fallbackExecution = true)
    void expiring(ItemExpiringSoon event) {
        broadcast(event.householdId(), "notification");
    }

    @TransactionalEventListener(fallbackExecution = true)
    void settings(InsightsSettings.Changed event) {
        broadcast(event.householdId(), "settings");
    }

    // Lets proxies and clients notice a dead connection.
    @Scheduled(fixedDelayString = "${pantrypilot.insights.live-heartbeat:PT20S}")
    void heartbeat() {
        listeners.forEach((household, set) -> set.forEach(listener -> {
            try {
                listener.emitter().send(SseEmitter.event().comment("ping"));
            } catch (IOException | IllegalStateException gone) {
                drop(household, listener);
            }
        }));
    }

    void broadcast(long household, String kind) {
        for (var listener : List.copyOf(listeners.getOrDefault(household, Set.of()))) {
            // A member removed from the household stops getting updates.
            if (!access.isMember(household, listener.userId())) {
                listener.emitter().complete();
                drop(household, listener);
                continue;
            }
            send(household, listener, kind);
        }
    }

    private void send(long household, Listener listener, String kind) {
        try {
            listener.emitter().send(SseEmitter.event().name("changed").data(kind + " " + Instant.now(),
                    MediaType.TEXT_PLAIN));
        } catch (IOException | IllegalStateException gone) {
            drop(household, listener);
        }
    }

    private void drop(long household, Listener listener) {
        listeners.computeIfPresent(household, (k, set) -> {
            set.remove(listener);
            return set.isEmpty() ? null : set;
        });
    }

    @RestController
    static class Controller {
        private final LiveUpdates live;

        Controller(LiveUpdates live) {
            this.live = live;
        }

        @GetMapping(path = "/api/insights/households/{household}/live", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        SseEmitter live(@PathVariable long household, @RequestParam long userId) {
            return live.open(household, userId);
        }
    }
}
