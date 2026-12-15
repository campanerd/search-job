package br.com.searchjob.ai;

import br.com.searchjob.ai.client.AiClient;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.client.AiResponse;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for the model in the tests: answers with the texts the test queued and keeps
 * the requests it received. It never touches the network.
 */
public class FakeAiClient implements AiClient {

	public static final String MODEL = "fake-model";

	private final Queue<Object> replies = new LinkedList<>();

	private final List<AiRequest> requests = new CopyOnWriteArrayList<>();

	private final List<Boolean> transactionOpenDuringCalls = new CopyOnWriteArrayList<>();

	/** The next call answers with this text (JSON written by the test). */
	public synchronized void reply(String text) {
		this.replies.add(text);
	}

	/** The next call throws this exception. */
	public synchronized void fail(RuntimeException exception) {
		this.replies.add(exception);
	}

	public synchronized void reset() {
		this.replies.clear();
		this.requests.clear();
		this.transactionOpenDuringCalls.clear();
	}

	public List<AiRequest> requests() {
		return new ArrayList<>(this.requests);
	}

	/** For each call, whether a transaction was open in the calling thread. */
	public List<Boolean> transactionOpenDuringCalls() {
		return new ArrayList<>(this.transactionOpenDuringCalls);
	}

	public AiRequest lastRequest() {
		return this.requests.get(this.requests.size() - 1);
	}

	@Override
	public synchronized AiResponse complete(AiRequest request) {
		this.requests.add(request);
		this.transactionOpenDuringCalls.add(TransactionSynchronizationManager.isActualTransactionActive());
		Object next = this.replies.poll();
		if (next == null) {
			throw new IllegalStateException("The test queued no reply for this call");
		}
		if (next instanceof RuntimeException exception) {
			throw exception;
		}
		return new AiResponse((String) next, MODEL);
	}

}
