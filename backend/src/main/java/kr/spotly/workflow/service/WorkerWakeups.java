package kr.spotly.workflow.service;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 알림은 대기열 재조회 신호다. 작업 자체는 MySQL에 남는다. */
@Service
@Profile("live-worker")
public class WorkerWakeups {
    private final Set<SseEmitter> clients = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService sender = Executors.newSingleThreadScheduledExecutor();
    private final AtomicBoolean scheduled = new AtomicBoolean();

    public WorkerWakeups() {
        sender.scheduleWithFixedDelay(() -> broadcast(false), 25, 25, TimeUnit.SECONDS);
    }

    public synchronized SseEmitter subscribe() throws IOException {
        if (sender.isShutdown()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        var client = new SseEmitter(TimeUnit.HOURS.toMillis(1));
        client.onCompletion(() -> clients.remove(client));
        client.onTimeout(() -> clients.remove(client));
        client.onError(error -> clients.remove(client));
        clients.add(client);
        try {
            client.send(SseEmitter.event().data("wake"));
            return client;
        } catch (IOException | IllegalStateException failure) {
            clients.remove(client);
            throw failure;
        }
    }

    @TransactionalEventListener
    public synchronized void afterCommit(ApprovalService.JiraJobQueued event) {
        if (!sender.isShutdown() && scheduled.compareAndSet(false, true)) sender.execute(() -> {
            scheduled.set(false);
            broadcast(true);
        });
    }

    private void broadcast(boolean work) {
        for (var client : clients) {
            try {
                client.send(work ? SseEmitter.event().data("wake") : SseEmitter.event().comment("keepalive"));
            } catch (IOException | IllegalStateException disconnected) {
                clients.remove(client);
            }
        }
    }

    // HTTP 서버가 진행 중인 요청을 기다리기 전에 연결을 닫는다. 작업자는 새 연결에서 대기열을 읽는다.
    @EventListener(ContextClosedEvent.class)
    public synchronized void close() {
        sender.shutdownNow();
        for (var client : clients) {
            clients.remove(client);
            try {
                client.complete();
            } catch (IllegalStateException alreadyDisconnected) {
                // 종료 직전에 컨테이너가 이미 비동기 응답을 반환했다.
            }
        }
    }
}
