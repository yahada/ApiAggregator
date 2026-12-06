package dev.malashenko.aggregator.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.malashenko.aggregator.model.DataRecord;
import dev.malashenko.aggregator.model.WriteMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

class StorageTest {
	@TempDir
	Path tempDir;

	private ObjectMapper objectMapper;

	@BeforeEach
	void setUp() {
		objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
	}

	@Test
	void jsonStorageCreatesAppendsAndFiltersRecords() throws IOException {
		assertStorageCreatesAppendsAndFiltersRecords(
			new JsonStorage(tempDir.resolve("nested/data.json"), objectMapper)
		);
	}

	@Test
	void csvStorageCreatesAppendsAndFiltersRecords() throws IOException {
		assertStorageCreatesAppendsAndFiltersRecords(
			new CsvStorage(tempDir.resolve("nested/data.csv"), objectMapper)
		);
	}

	private void assertStorageCreatesAppendsAndFiltersRecords(DataStorage storage) throws IOException {
		DataRecord usgs = record("usgs", "1");
		DataRecord kitsu = record("kitsu", "2");

		assertEquals(List.of(), storage.readAll());
		storage.save(List.of(usgs), WriteMode.NEW);
		storage.save(List.of(kitsu), WriteMode.APPEND);

		assertEquals(List.of(usgs, kitsu), storage.readAll());
		assertEquals(List.of(usgs, kitsu), storage.readBySource(null));
		assertEquals(List.of(usgs), storage.readBySource("usgs"));
		assertEquals(List.of(), storage.readBySource("unknown"));
	}

	@Test
	void concurrentAppendsDoNotLoseJsonRecords() throws Exception {
		assertConcurrentAppends(new JsonStorage(tempDir.resolve("concurrent.json"), objectMapper));
	}

	@Test
	void concurrentAppendsDoNotLoseCsvRecords() throws Exception {
		assertConcurrentAppends(new CsvStorage(tempDir.resolve("concurrent.csv"), objectMapper));
	}

	@Test
	void rejectsInvalidCsvHeadersAndInvalidJson() throws IOException {
		Path csvPath = tempDir.resolve("bad.csv");
		Files.writeString(csvPath, "wrong,headers\n");
		assertThrows(IOException.class, () -> new CsvStorage(csvPath, objectMapper).readAll());

		Path jsonPath = tempDir.resolve("bad.json");
		Files.writeString(jsonPath, "not-json");
		assertThrows(IOException.class, () -> new JsonStorage(jsonPath, objectMapper).readAll());
	}

	@Test
	void storageFactorySelectsFormatsCaseInsensitively() {
		StorageFactory factory = new StorageFactory(objectMapper);
		assertInstanceOf(JsonStorage.class, factory.create("JSON", tempDir.resolve("data.json")));
		assertInstanceOf(CsvStorage.class, factory.create("csv", tempDir.resolve("data.csv")));
		assertThrows(IllegalArgumentException.class, () -> factory.create("xml", tempDir.resolve("data.xml")));
	}

	private void assertConcurrentAppends(DataStorage storage) throws IOException, InterruptedException, ExecutionException, TimeoutException {
		int recordCount = 8;
		CyclicBarrier barrier = new CyclicBarrier(recordCount);
		ExecutorService pool = Executors.newFixedThreadPool(recordCount);
		List<Future<?>> writes = new ArrayList<>();
		try {
			storage.save(List.of(), WriteMode.NEW);
			for (int i = 0; i < recordCount; i++) {
				int id = i;
				writes.add(pool.submit(() -> {
					barrier.await(5, TimeUnit.SECONDS);
					storage.save(List.of(record("usgs", Integer.toString(id))), WriteMode.APPEND);
					return null;
				}));
			}
			for (Future<?> write : writes) {
				write.get(5, TimeUnit.SECONDS);
			}
			assertEquals(recordCount, storage.readAll().size());
		} finally {
			pool.shutdownNow();
			assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
		}
	}

	private DataRecord record(String source, String id) {
		return new DataRecord(source, id, Instant.parse("2024-01-01T00:00:00Z"), Map.of("value", id));
	}
}