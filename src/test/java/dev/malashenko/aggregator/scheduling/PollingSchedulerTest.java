package dev.malashenko.aggregator.scheduling;

import dev.malashenko.aggregator.model.DataRecord;
import dev.malashenko.aggregator.model.WriteMode;
import dev.malashenko.aggregator.source.ApiSourceRegistry;
import dev.malashenko.aggregator.source.HttpApiSource;
import dev.malashenko.aggregator.storage.DataStorage;
import dev.malashenko.aggregator.storage.StorageFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PollingSchedulerTest {
	private HttpApiSource source;
	private DataStorage storage;
	private StorageFactory storageFactory;
	private PollingScheduler scheduler;

	@BeforeEach
	void setUp() {
		source = mock(HttpApiSource.class);
		storage = mock(DataStorage.class);
		ApiSourceRegistry registry = mock(ApiSourceRegistry.class);
		when(registry.get("usgs")).thenReturn(source);
		storageFactory = mock(StorageFactory.class);
		when(storageFactory.create("csv", Path.of("polling.csv"))).thenReturn(storage);
		scheduler = new PollingScheduler(registry, storageFactory);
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

	@Test
	void readsEmptyDataBeforePollingStarts() throws Exception {
		assertEquals(List.of(), scheduler.readData("usgs"));
		scheduler.stop();
		assertFalse(scheduler.isRunning());
	}

	@Test
	void startsWithNewStorageAndExposesCurrentState() throws Exception {
		PollingConfig pollingConfig = config(30);
		pollingConfig.setN(3);
		pollingConfig.setMode("new");
		when(source.fetch(anyMap())).thenReturn(List.of());

		try {
			scheduler.start(pollingConfig);

			assertTrue(scheduler.isRunning());
			assertEquals(3, scheduler.getCurrentN());
			assertEquals(30, scheduler.getCurrentT());
			List<String> activeSources = scheduler.getActiveSources();
			assertEquals(List.of("usgs"), activeSources);
			verify(storageFactory).create("csv", Path.of("polling.csv"));
			verify(storage).save(List.of(), WriteMode.NEW);
		} finally {
			scheduler.stop();
		}

		assertFalse(scheduler.isRunning());
		assertEquals(List.of(), scheduler.getActiveSources());
	}

	@Test
	void readsDataFromStorageUsingOptionalSourceFilter() throws Exception {
		List<DataRecord> records = List.of(
			new DataRecord("usgs", "event-1", Instant.EPOCH, Map.of("place", "Alaska"))
		);
		when(source.fetch(anyMap())).thenReturn(List.of());
		when(storage.readBySource("usgs")).thenReturn(records);
		when(storage.readBySource(null)).thenReturn(records);

		try {
			scheduler.start(config(30));
			assertEquals(records, scheduler.readData("usgs"));
			assertEquals(records, scheduler.readData(null));
			verify(storage).readBySource("usgs");
			verify(storage).readBySource(null);
		} finally {
			scheduler.stop();
		}
	}

	@Test
	void destroyStopsPollingAndClearsActiveSources() throws Exception {
		when(source.fetch(anyMap())).thenReturn(List.of());
		scheduler.start(config(30));
		assertTrue(scheduler.isRunning());

		scheduler.onDestroy();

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