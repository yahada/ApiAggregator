package dev.malashenko.aggregator.scheduling;

import dev.malashenko.aggregator.model.WriteMode;
import dev.malashenko.aggregator.source.ApiSourceRegistry;
import dev.malashenko.aggregator.source.HttpApiSource;
import dev.malashenko.aggregator.storage.DataStorage;
import dev.malashenko.aggregator.storage.StorageFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PollingSchedulerTest {
	private HttpApiSource source;
	private DataStorage storage;
	private ScheduledThreadPoolExecutor pool;
	private PollingScheduler scheduler;

	@BeforeEach
	void setUp() {
		source = mock(HttpApiSource.class);
		storage = mock(DataStorage.class);
		ApiSourceRegistry registry = mock(ApiSourceRegistry.class);
		when(registry.get("usgs")).thenReturn(source);
		StorageFactory storageFactory = mock(StorageFactory.class);
		when(storageFactory.create("csv", Path.of("polling.csv"))).thenReturn(storage);
		@SuppressWarnings("unchecked")
		ObjectProvider<ScheduledThreadPoolExecutor> pools = mock(ObjectProvider.class);
		when(pools.getObject()).thenAnswer(invocation -> pool = new ScheduledThreadPoolExecutor(1));
		scheduler = new PollingScheduler(registry, storageFactory, pools);
	}

	@Test
	void rejectsInvalidConfigurationValuesBeforeStarting() {
		PollingConfig invalid = config(30);
		invalid.setN(0);
		assertInvalidConfig(invalid, "n must be greater than zero");

		invalid = config(30);
		invalid.setT(-1);
		assertInvalidConfig(invalid, "t must be greater than or equal to zero");

		invalid = config(30);
		invalid.setFormat(" ");
		assertInvalidConfig(invalid, "format is required");

		invalid = config(30);
		invalid.setFile("");
		assertInvalidConfig(invalid, "file is required");

		invalid = config(30);
		invalid.setMode(null);
		assertInvalidConfig(invalid, "mode is required");

		invalid = config(30);
		invalid.setSources(Map.of());
		assertInvalidConfig(invalid, "At least one source is required");

		assertFalse(scheduler.isRunning());
	}

	@Test
	void rejectsUnknownWriteMode() {
		PollingConfig invalid = config(30);
		invalid.setMode("unknown");

		assertThrows(IllegalArgumentException.class, () -> scheduler.start(invalid));
		assertFalse(scheduler.isRunning());
	}

	@AfterEach
	void stopPolling() {
		scheduler.stop();
	}

	@Test
	void limitsConcurrentPolls() throws Exception {
		CountDownLatch firstTwo = new CountDownLatch(2);
		CountDownLatch third = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Map<String, String> thirdRequest = Map.of("limit", "3");
		when(source.fetch(anyMap())).thenAnswer(call -> {
			if (thirdRequest.equals(call.getArgument(0))) {
				third.countDown();
			} else {
				firstTwo.countDown();
				release.await();
			}
			return List.of();
		});

		PollingConfig config = config(30);
		config.setSources(Map.of("usgs", List.of(
			Map.of("limit", "1"), Map.of("limit", "2"), thirdRequest
		)));

		try {
			scheduler.start(config);
			assertTrue(firstTwo.await(5, TimeUnit.SECONDS));
			assertFalse(third.await(200, TimeUnit.MILLISECONDS));
		} finally {
			release.countDown();
		}
		assertTrue(third.await(5, TimeUnit.SECONDS));
	}

	@Test
	void repeatsAfterThePreviousWriteFinishes() throws Exception {
		AtomicInteger polls = new AtomicInteger();
		AtomicLong firstWriteEnd = new AtomicLong();
		AtomicLong delay = new AtomicLong();
		CountDownLatch firstWrite = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch repeated = new CountDownLatch(1);

		doAnswer(call -> {
			if (firstWriteEnd.get() == 0) {
				firstWrite.countDown();
				release.await();
				firstWriteEnd.set(System.nanoTime());
			}
			return null;
		}).when(storage).save(List.of(), WriteMode.APPEND);

		when(source.fetch(anyMap())).thenAnswer(call -> {
			if (polls.incrementAndGet() == 2) {
				long writeEnd = firstWriteEnd.get();
				delay.set(writeEnd == 0 ? -1 : System.nanoTime() - writeEnd);
				repeated.countDown();
			}
			return List.of();
		});

		try {
			scheduler.start(config(1));
			assertTrue(firstWrite.await(5, TimeUnit.SECONDS));
			assertFalse(repeated.await(1100, TimeUnit.MILLISECONDS));
		} finally {
			release.countDown();
		}
		assertTrue(repeated.await(5, TimeUnit.SECONDS));
		assertTrue(delay.get() >= TimeUnit.SECONDS.toNanos(1));
	}

	@Test
	void closesPoolWhenContextIsDestroyed() throws Exception {
		PollingConfig config = config(30);
		config.setMode("new");
		scheduler.start(config);
		verify(storage).save(List.of(), WriteMode.NEW);

		scheduler.onDestroy();

		assertTrue(pool.isTerminated());
		assertFalse(scheduler.isRunning());
		assertEquals(List.of(), scheduler.getActiveSources());
	}

	private PollingConfig config(int t) {
		PollingConfig config = new PollingConfig();
		config.setN(2);
		config.setT(t);
		config.setFormat("csv");
		config.setFile("polling.csv");
		config.setMode("append");
		config.setSources(Map.of("usgs", List.of(Map.of("query", "same"), Map.of("query", "same"))));
		return config;
	}

	private void assertInvalidConfig(PollingConfig config, String message) {
		IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> scheduler.start(config));
		assertEquals(message, exception.getMessage());
	}
}
