package dev.malashenko.aggregator.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.malashenko.aggregator.model.DataRecord;
import dev.malashenko.aggregator.model.WriteMode;
import dev.malashenko.aggregator.scheduling.PollingTask;
import dev.malashenko.aggregator.source.HttpApiSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConcurrentStorageTest {
	private static final int TASK_COUNT = 12;

	@TempDir
	Path tempDir;

	@Test
	void jsonStorageKeepsAllConcurrentResultsAfterNewModeClear()
		throws IOException, InterruptedException, ExecutionException {
		DataStorage storage = new JsonStorage(
			tempDir.resolve("data.json"),
			new ObjectMapper().registerModule(new JavaTimeModule())
		);

		assertAllResultsAreSaved(storage);
	}

	@Test
	void csvStorageKeepsAllConcurrentResultsAfterNewModeClear()
		throws IOException, InterruptedException, ExecutionException {
		DataStorage storage = new CsvStorage(
			tempDir.resolve("data.csv"),
			new ObjectMapper().registerModule(new JavaTimeModule())
		);

		assertAllResultsAreSaved(storage);
	}

	private void assertAllResultsAreSaved(DataStorage storage)
		throws IOException, InterruptedException, ExecutionException {
		storage.save(List.of(), WriteMode.NEW);
		CountDownLatch fetched = new CountDownLatch(TASK_COUNT);
		HttpApiSource source = new HttpApiSource() {
			@Override
			public Map<String, String> defaultParams() {
				return Map.of();
			}

			@Override
			public List<DataRecord> fetch(Map<String, String> parameters) throws IOException, InterruptedException {
				fetched.countDown();
				if (!fetched.await(5, TimeUnit.SECONDS)) {
					throw new IOException("Concurrent tasks did not start");
				}
				return List.of(new DataRecord(
					"test", parameters.get("id"), Instant.now(), Map.of()
				));
			}

			@Override
			public List<DataRecord> map(String json) {
				return List.of();
			}
		};

		ExecutorService executor = Executors.newFixedThreadPool(TASK_COUNT);
		try {
			List<Future<?>> tasks = new ArrayList<>();
			for (int i = 0; i < TASK_COUNT; i++) {
				tasks.add(executor.submit(new PollingTask(
					"test", source, Map.of("id", String.valueOf(i)), storage
				)));
			}
			for (Future<?> task : tasks) {
				task.get();
			}
		} finally {
			executor.shutdownNow();
		}

		assertEquals(TASK_COUNT, storage.readAll().size());
	}
}