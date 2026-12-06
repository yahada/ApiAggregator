package dev.malashenko.aggregator.scheduling;

import dev.malashenko.aggregator.model.DataRecord;
import dev.malashenko.aggregator.model.WriteMode;
import dev.malashenko.aggregator.source.HttpApiSource;
import dev.malashenko.aggregator.storage.DataStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PollingTaskTest {
	private HttpApiSource source;
	private DataStorage storage;

	@BeforeEach
	void setUp() {
		source = mock(HttpApiSource.class);
		storage = mock(DataStorage.class);
	}

	@Test
	void fetchesAndAppendsRecords() throws IOException, InterruptedException {
		List<DataRecord> records = List.of(new DataRecord("usgs", "1", Instant.EPOCH, Map.of()));
		when(source.fetch(anyMap())).thenReturn(records);

		runTask(Map.of("limit", "1"));

		verify(source).fetch(Map.of("limit", "1"));
		verify(storage).save(records, WriteMode.APPEND);
	}

	@Test
	void handlesFetchFailureWithoutWriting() throws IOException, InterruptedException {
		when(source.fetch(anyMap())).thenThrow(new IOException("offline"));

		runTask(Map.of());

		verify(storage, never()).save(anyList(), any());
	}

	@Test
	void handlesStorageFailureAfterSuccessfulFetch() throws IOException, InterruptedException {
		when(source.fetch(anyMap())).thenReturn(List.of());
		doThrow(new IOException("disk full")).when(storage).save(anyList(), eq(WriteMode.APPEND));

		runTask(Map.of());

		verify(storage).save(List.of(), WriteMode.APPEND);
	}

	private void runTask(Map<String, String> parameters) {
		new PollingTask("usgs", source, parameters, storage).run();
	}
}