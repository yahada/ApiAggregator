package dev.malashenko.aggregator.scheduling;

import dev.malashenko.aggregator.model.DataRecord;
import dev.malashenko.aggregator.model.WriteMode;
import dev.malashenko.aggregator.source.ApiSourceRegistry;
import dev.malashenko.aggregator.source.HttpApiSource;
import dev.malashenko.aggregator.storage.DataStorage;
import dev.malashenko.aggregator.storage.StorageFactory;
import jakarta.annotation.PreDestroy;
import lombok.Getter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;

@Component
public class PollingScheduler {
	private static final Logger log = LoggerFactory.getLogger(PollingScheduler.class);

	private final ApiSourceRegistry registry;
	private final StorageFactory storageFactory;
	private final ThreadPoolTaskScheduler executor;
	private final Object lock = new Object();
	private final List<ScheduledFuture<?>> scheduledTasks = new ArrayList<>();
	@Getter
	private volatile boolean isRunning = false;
	@Getter
	private int currentN;
	@Getter
	private int currentT;
	private List<String> activeSources = List.of();
	private DataStorage storage;
	private int activeTasks;

	public PollingScheduler(
		ApiSourceRegistry registry,
		StorageFactory storageFactory,
		PollingConfig defaultConfig,
		ThreadPoolTaskScheduler executor
	) {
		this.registry = registry;
		this.storageFactory = storageFactory;
		this.executor = executor;
		this.storage = storageFactory.create(defaultConfig.getFormat(), Path.of(defaultConfig.getFile()));
	}

	public void start(PollingConfig config) throws IOException {
		synchronized (lock) {
			if (isRunning) {
				throw new IllegalStateException("Polling is already running");
			}

			WriteMode writeMode = validateAndGetMode(config);
			DataStorage nextStorage = storageFactory.create(config.getFormat(), Path.of(config.getFile()));
			List<PollingTask> tasks = createTasks(config, nextStorage);

			if (writeMode == WriteMode.NEW) {
				nextStorage.save(List.of(), WriteMode.NEW);
			}

			executor.setPoolSize(config.getN());
			this.storage = nextStorage;
			this.currentN = config.getN();
			this.currentT = config.getT();
			this.activeSources = List.copyOf(config.getSources().keySet());
			this.isRunning = true;

			try {
				for (PollingTask task : tasks) {
					scheduledTasks.add(executor.scheduleWithFixedDelay(
						() -> execute(task), Instant.now(), Duration.ofSeconds(config.getT())
					));
				}
			} catch (RejectedExecutionException exception) {
				isRunning = false;
				scheduledTasks.forEach(future -> future.cancel(false));
				scheduledTasks.clear();
				activeSources = List.of();
				throw new IllegalStateException("Polling scheduler is shutting down", exception);
			}
			log.info("Started polling with n={}, t={}, mode={}", config.getN(), config.getT(), writeMode);
		}
	}

	public void stop() {
		boolean interrupted = false;
		synchronized (lock) {
			if (!isRunning) {
				return;
			}
			log.info("Stopping polling...");
			isRunning = false;
			scheduledTasks.forEach(future -> future.cancel(false));
			scheduledTasks.clear();
			while (activeTasks > 0) {
				try {
					lock.wait();
				} catch (InterruptedException exception) {
					interrupted = true;
				}
			}
			activeSources = List.of();
		}
		if (interrupted) {
			Thread.currentThread().interrupt();
		}
		log.info("Polling stopped.");
	}

	public List<String> getActiveSources() {
		synchronized (lock) {
			return activeSources;
		}
	}

	public List<DataRecord> readData(String source) throws IOException {
		synchronized (lock) {
			return storage.readBySource(source);
		}
	}

	private WriteMode validateAndGetMode(PollingConfig config) {
		if (config.getN() < 1 || config.getT() < 1) {
			throw new IllegalArgumentException("n and t must be greater than zero");
		}
		if (config.getFormat() == null || config.getFormat().isBlank()
			|| config.getFile() == null || config.getFile().isBlank()) {
			throw new IllegalArgumentException("format and file are required");
		}
		if (config.getSources() == null || config.getSources().isEmpty()) {
			throw new IllegalArgumentException("At least one source is required");
		}
		if (config.getMode() == null || config.getMode().isBlank()) {
			throw new IllegalArgumentException("mode is required");
		}
		return WriteMode.valueOf(config.getMode().toUpperCase(Locale.ROOT));
	}

	private List<PollingTask> createTasks(PollingConfig config, DataStorage storage) {
		List<PollingTask> tasks = new ArrayList<>();
		for (Map.Entry<String, List<Map<String, String>>> entry : config.getSources().entrySet()) {
			String sourceName = entry.getKey();
			List<Map<String, String>> parameterSets = entry.getValue();
			if (sourceName == null || sourceName.isBlank() || parameterSets == null || parameterSets.isEmpty()) {
				throw new IllegalArgumentException("Each source must have at least one parameter set");
			}
			HttpApiSource source = registry.get(sourceName);
			for (Map<String, String> parameters : parameterSets) {
				if (parameters == null || parameters.isEmpty()
					|| parameters.entrySet().stream().anyMatch(parameter -> parameter.getKey() == null
						|| parameter.getKey().isBlank() || parameter.getValue() == null || parameter.getValue().isBlank())) {
					throw new IllegalArgumentException("Invalid query parameters for source " + sourceName);
				}
				tasks.add(new PollingTask(sourceName, source, Map.copyOf(parameters), storage));
			}
		}
		return tasks;
	}

	private void execute(PollingTask task) {
		synchronized (lock) {
			if (!isRunning) {
				return;
			}
			activeTasks++;
		}
		try {
			task.run();
		} finally {
			synchronized (lock) {
				activeTasks--;
				lock.notifyAll();
			}
		}
	}

	@PreDestroy
	public void onDestroy() {
		stop();
	}
}