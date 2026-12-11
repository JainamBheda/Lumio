package com.lumio.outreach.api;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import jakarta.annotation.PreDestroy;

import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Live draft progress for the candidate's open pages, over server-sent events. {@code draft} carries a whole draft
 * after its change is committed; {@code delta} carries text as the model writes it ({@code reset} means start over);
 * {@code queue} carries the send queue's state after it changes.
 * Held in memory, so it assumes one backend instance; a page that reconnects reloads the list.
 */
@Component
public class OutreachStream {

	static final int PER_USER = 5;
	private static final long TIMEOUT = Duration.ofMinutes(30).toMillis();

	public record Delta(UUID id, String text, boolean reset) { }

	private final Map<UUID, List<SseEmitter>> open = new ConcurrentHashMap<>();

	public SseEmitter open(UUID user) {
		SseEmitter emitter = new SseEmitter(TIMEOUT);
		List<SseEmitter> mine = open.computeIfAbsent(user, key -> new CopyOnWriteArrayList<>());
		mine.add(emitter);
		while (mine.size() > PER_USER) {
			SseEmitter oldest = mine.remove(0);
			oldest.complete();
		}
		Runnable remove = () -> drop(user, emitter);
		emitter.onCompletion(remove);
		emitter.onTimeout(remove);
		emitter.onError(error -> remove.run());
		try {
			emitter.send(SseEmitter.event().comment("open").reconnectTime(5000));
		}
		catch (IOException closed) {
			drop(user, emitter);
		}
		return emitter;
	}

	/** Sends the draft once the current transaction commits (at once outside a transaction). */
	public void draft(UUID user, OutreachResponses.Draft draft) {
		afterCommit(() -> send(user, "draft", draft));
	}

	/** Sends the candidate's send queue state once the current transaction commits. */
	public void queue(UUID user, OutreachResponses.SendQueue state) {
		afterCommit(() -> send(user, "queue", state));
	}

	public void delta(UUID user, UUID draftId, String text) {
		if (text != null && !text.isEmpty()) send(user, "delta", new Delta(draftId, text, false));
	}

	public void reset(UUID user, UUID draftId) {
		send(user, "delta", new Delta(draftId, "", true));
	}

	/** Keeps proxies from closing quiet connections. */
	@Scheduled(fixedDelayString = "${lumio.outreach.heartbeat-ms:25000}", initialDelayString = "${lumio.outreach.heartbeat-ms:25000}")
	public void heartbeat() {
		open.forEach((user, emitters) -> emitters.forEach(emitter -> {
			try {
				emitter.send(SseEmitter.event().comment("ping"));
			}
			catch (IOException | IllegalStateException closed) {
				drop(user, emitter);
			}
		}));
	}

	int connections(UUID user) {
		return open.getOrDefault(user, List.of()).size();
	}

	/** Ends every open stream on shutdown, so a graceful shutdown doesn't wait for them; pages reconnect on their own. */
	@PreDestroy
	void closeAll() {
		open.values().forEach(emitters -> emitters.forEach(emitter -> {
			try {
				emitter.complete();
			}
			catch (IllegalStateException alreadyClosed) {
				// Nothing to do.
			}
		}));
		open.clear();
	}

	private void send(UUID user, String name, Object data) {
		for (SseEmitter emitter : open.getOrDefault(user, List.of())) {
			try {
				emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
			}
			catch (IOException | IllegalStateException closed) {
				drop(user, emitter);
			}
		}
	}

	private void drop(UUID user, SseEmitter emitter) {
		open.computeIfPresent(user, (key, emitters) -> {
			emitters.remove(emitter);
			return emitters.isEmpty() ? null : emitters;
		});
	}

	private static void afterCommit(Runnable action) {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					action.run();
				}
			});
		}
		else {
			action.run();
		}
	}
}
