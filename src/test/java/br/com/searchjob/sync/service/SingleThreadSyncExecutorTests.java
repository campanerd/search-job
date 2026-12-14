package br.com.searchjob.sync.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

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

}
