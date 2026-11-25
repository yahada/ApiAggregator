package dev.malashenko.aggregator.scheduling;

import dev.malashenko.aggregator.model.DataRecord;
import dev.malashenko.aggregator.model.WriteMode;
import dev.malashenko.aggregator.source.ApiSourceRegistry;
import dev.malashenko.aggregator.source.HttpApiSource;
import dev.malashenko.aggregator.storage.DataStorage;
import dev.malashenko.aggregator.storage.StorageFactory;
import jakarta.annotation.PreDestroy;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class PollingScheduler {

	private final ApiSourceRegistry registry;
	private final StorageFactory storageFactory;
	private final PollingConfig defaultConfig;

	private ScheduledExecutorService executor;
	@Getter
	private volatile boolean isRunning = false;
	@Getter
	private int currentN;
	@Getter
	private int currentT;
	private List<String> activeSources = List.of();
	private DataStorage storage;

	public PollingScheduler(ApiSourceRegistry registry, StorageFactory storageFactory, PollingConfig defaultConfig) {
		this.registry = registry;
		this.storageFactory = storageFactory;
		this.defaultConfig = defaultConfig;
	}

	public synchronized void start(PollingConfig config) throws IOException {
		if (isRunning) {
			throw new IllegalStateException("Polling is already running");
		}

		validateConfig(config);
		WriteMode writeMode = WriteMode.valueOf(config.getMode().toUpperCase(Locale.ROOT));

		log.info("Starting polling with n={}, t={}, mode={}", config.getN(), config.getT(), writeMode);

		this.storage = storageFactory.create(config.getFormat(), Path.of(config.getFile()));
		if (writeMode == WriteMode.NEW) {
			storage.save(List.of(), WriteMode.NEW);
		}

		this.currentN = config.getN();
		this.currentT = config.getT();
		this.activeSources = new ArrayList<>(config.getSources().keySet());

		this.executor = Executors.newScheduledThreadPool(config.getN());

		for (Map.Entry<String, List<Map<String, String>>> entry : config.getSources().entrySet()) {
			String sourceName = entry.getKey();
			HttpApiSource source = registry.get(sourceName);
			for (Map<String, String> params : entry.getValue()) {
				PollingTask task = new PollingTask(sourceName, source, params, storage);
				executor.scheduleWithFixedDelay(task, 0, config.getT(), TimeUnit.SECONDS);
			}
		}

		this.isRunning = true;
		log.info("Polling started successfully");
	}

	public synchronized void stop() {
		if (!isRunning) {
			return;
		}
		log.info("Stopping polling...");

		if (executor != null) {
			executor.shutdown();
			try {
				if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
					log.warn("Tasks did not finish in time, forcing shutdown");
					executor.shutdownNow();
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				executor.shutdownNow();
			}
		}

		this.isRunning = false;
		this.activeSources = List.of();
		log.info("Polling stopped.");
	}

	public synchronized List<String> getActiveSources() {
		return List.copyOf(activeSources);
	}

	public synchronized List<DataRecord> readData(String source) throws IOException {
		if (storage == null) {
			return List.of();
		}
		return storage.readBySource(source);
	}

	private void validateConfig(PollingConfig config) {
		if (config.getN() < 1) {
			throw new IllegalArgumentException("n must be greater than zero");
		}
		if (config.getT() < 1) {
			throw new IllegalArgumentException("t must be greater than zero");
		}
		if (config.getFormat() == null || config.getFormat().isBlank()) {
			throw new IllegalArgumentException("format is required");
		}
		if (config.getFile() == null || config.getFile().isBlank()) {
			throw new IllegalArgumentException("file is required");
		}
		if (config.getMode() == null || config.getMode().isBlank()) {
			throw new IllegalArgumentException("mode is required");
		}
		if (config.getSources() == null || config.getSources().isEmpty()) {
			throw new IllegalArgumentException("At least one source is required");
		}
	}

	@PreDestroy
	public void onDestroy() {
		stop();
	}
}