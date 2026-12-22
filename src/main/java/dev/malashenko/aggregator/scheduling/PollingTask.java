package dev.malashenko.aggregator.scheduling;

import dev.malashenko.aggregator.model.DataRecord;
import dev.malashenko.aggregator.model.WriteMode;
import dev.malashenko.aggregator.source.HttpApiSource;
import dev.malashenko.aggregator.storage.DataStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class PollingTask implements Runnable {
	private static final Logger log = LoggerFactory.getLogger(PollingTask.class);

	private final String sourceName;
	private final HttpApiSource source;
	private final Map<String, String> params;
	private final DataStorage storage;

	public PollingTask(String sourceName, HttpApiSource source, Map<String, String> params, DataStorage storage) {
		this.sourceName = sourceName;
		this.source = source;
		this.params = params;
		this.storage = storage;
	}

	@Override
	public void run() {
		String paramsStr = params.entrySet().stream()
			                   .map(e -> e.getKey() + "=" + e.getValue())
			                   .collect(Collectors.joining(" "));

		log.info("[START] {} {}", sourceName, paramsStr);
		String result = "ERROR";
		try {
			List<DataRecord> records = source.fetch(params);
			storage.save(records, WriteMode.APPEND);
			result = "OK records=" + records.size();
		} catch (IOException | RuntimeException exception) {
			result = "ERROR: " + exception.getMessage();
			log.warn("Polling {} failed: {}", sourceName, exception.getMessage());
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			result = "INTERRUPTED";
		} finally {
			log.info("[END] {} {} {}", sourceName, paramsStr, result);
		}
	}
}