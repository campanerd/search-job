package br.com.searchjob.sync.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SingleThreadSyncExecutorTests {

	@Test
	void runsTheTaskOnItsOwnThreadNotOnTheCaller() throws Exception {
		SingleThreadSyncExecutor executor = new SingleThreadSyncExecutor();
		try {
			CompletableFuture<String> threadName = new CompletableFuture<>();

			executor.execute(() -> threadName.complete(Thread.currentThread().getName()));

			assertThat(threadName.get(5, TimeUnit.SECONDS)).isEqualTo("sync-runner")
				.isNotEqualTo(Thread.currentThread().getName());
		}
		finally {
			executor.destroy();
		}
	}

	@Test
	void runsTasksOneAtATimeInTheOrderTheyWereGiven() throws Exception {
		SingleThreadSyncExecutor executor = new SingleThreadSyncExecutor();
		try {
			List<Integer> order = Collections.synchronizedList(new ArrayList<>());
			CountDownLatch done = new CountDownLatch(3);
			for (int i = 1; i <= 3; i++) {
				int number = i;
				executor.execute(() -> {
					order.add(number);
					done.countDown();
				});
			}

			assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
			assertThat(order).containsExactly(1, 2, 3);
		}
		finally {
			executor.destroy();
		}
	}

	@Test
	void isBusyFromTheMomentATaskIsGivenUntilItFinishes() throws Exception {
		SingleThreadSyncExecutor executor = new SingleThreadSyncExecutor();
		try {
			CountDownLatch started = new CountDownLatch(1);
			CountDownLatch release = new CountDownLatch(1);
			CountDownLatch queuedRan = new CountDownLatch(1);
			assertThat(executor.busy()).isFalse();

			executor.execute(() -> {
				started.countDown();
				await(release);
			});
			executor.execute(queuedRan::countDown);

			assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
			// One is running and one is waiting in the queue
			assertThat(executor.busy()).isTrue();
			release.countDown();
			assertThat(queuedRan.await(5, TimeUnit.SECONDS)).isTrue();
			waitUntilNotBusy(executor);
			assertThat(executor.busy()).isFalse();
		}
		finally {
			executor.destroy();
		}
	}

	@Test
	void aTaskThatThrowsDoesNotLeaveTheExecutorBusyForGood() throws Exception {
		SingleThreadSyncExecutor executor = new SingleThreadSyncExecutor();
		try {
			executor.execute(() -> {
				throw new IllegalStateException("task failed (test)");
			});

			waitUntilNotBusy(executor);

			assertThat(executor.busy()).isFalse();
		}
		finally {
			executor.destroy();
		}
	}

	@Test
	void aRefusedTaskDoesNotMakeTheExecutorBusy() {
		SingleThreadSyncExecutor executor = new SingleThreadSyncExecutor();
		executor.destroy();

		assertThatThrownBy(() -> executor.execute(() -> {
		})).isInstanceOf(RejectedExecutionException.class);

		assertThat(executor.busy()).isFalse();
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(5, TimeUnit.SECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	private static void waitUntilNotBusy(SingleThreadSyncExecutor executor) throws InterruptedException {
		for (int i = 0; i < 500 && executor.busy(); i++) {
			Thread.sleep(10);
		}
	}

}
