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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Component
public class PollingScheduler {

	private final ApiSourceRegistry registry;
	private final StorageFactory storageFactory;
	private final ObjectProvider<ScheduledThreadPoolExecutor> pools;
	private ScheduledThreadPoolExecutor executor;
	private final AtomicBoolean isRunning = new AtomicBoolean(false);
	@Getter
	private int currentN;
	@Getter
	private int currentT;
	private List<String> activeSources = List.of();
	private DataStorage storage;

	public PollingScheduler(ApiSourceRegistry registry,
	                        StorageFactory storageFactory,
	                        ObjectProvider<ScheduledThreadPoolExecutor> pools
	) {
		this.registry = registry;
		this.storageFactory = storageFactory;
		this.pools = pools;
	}

	public synchronized void start(PollingConfig config) throws IOException {
		if (isRunning.get()) {
			throw new IllegalStateException("Polling has already started");
		}

		validateConfig(config);
		WriteMode writeMode = WriteMode.valueOf(config.getMode().toUpperCase());
		this.currentN = config.getN();
		this.currentT = config.getT();

		log.info("Starting polling with n={}, t={}, mode={}", currentN, currentT, writeMode);

		this.storage = storageFactory.create(config.getFormat(), Path.of(config.getFile()));
		if (writeMode == WriteMode.NEW) {
			storage.save(List.of(), WriteMode.NEW);
		}

		this.activeSources = new ArrayList<>(config.getSources().keySet());
		executor = pools.getObject();
		this.executor.setCorePoolSize(currentN);

		long delay = currentT == 0 ? 1 : currentT;
		TimeUnit unit = currentT == 0 ? TimeUnit.NANOSECONDS : TimeUnit.SECONDS;

		for (Map.Entry<String, List<Map<String, String>>> entry : config.getSources().entrySet()) {
			String sourceName = entry.getKey();
			HttpApiSource source = registry.get(sourceName);
			Set<Map<String, String>> seen = new HashSet<>();

			for (Map<String, String> params : entry.getValue()) {
				if (currentT > 0 && !seen.add(Map.copyOf(params))) {
					continue;
				}

				PollingTask task = new PollingTask(sourceName, source, params, storage);
				executor.scheduleWithFixedDelay(task, 0, delay, unit);
			}
		}

		this.isRunning.set(true);
		log.info("Polling started successfully");
	}

	public synchronized void stop() {
		if (!isRunning.get()) {
			return;
		}
		log.info("Stopping polling...");

		if (executor != null) {
			executor.shutdown();
			try {
				if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
					log.warn("Tasks did not finish in time, forcing shutdown");
					executor.shutdownNow();

				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				executor.shutdownNow();
			}
		}

		this.isRunning.set(false);
		this.activeSources = List.of();
		log.info("Polling stopped.");
	}

	public boolean isRunning() {
		return isRunning.get();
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
		if (config.getT() < 0) {
			throw new IllegalArgumentException("t must be greater than or equal to zero");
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

		for (var source : config.getSources().entrySet()) {
			String name = source.getKey();
			if (name == null) {
				throw new IllegalArgumentException("Source name must not be null");
			}
			if (source.getValue() == null) {
				throw new IllegalArgumentException("Parameter sets must not be null for source: " + name);
			}
			for (Map<String, String> params : source.getValue()) {
				if (params == null || params.entrySet().stream()
					                      .anyMatch(param -> param.getKey() == null || param.getValue() == null)) {
					throw new IllegalArgumentException("Parameters must not contain null for source: " + name);
				}
			}
		}
	}

	@PreDestroy
	public void onDestroy() {
		stop();
	}
}