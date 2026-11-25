package dev.malashenko.aggregator.rest;

import dev.malashenko.aggregator.model.DataRecord;
import dev.malashenko.aggregator.rest.dto.PollingStatusResponse;
import dev.malashenko.aggregator.rest.dto.StartPollingRequest;
import dev.malashenko.aggregator.scheduling.PollingConfig;
import dev.malashenko.aggregator.scheduling.PollingScheduler;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/polling")
public class PollingController {
	private final PollingScheduler scheduler;
	private final PollingConfig defaultConfig;

	public PollingController(PollingScheduler scheduler, PollingConfig defaultConfig) {
		this.scheduler = scheduler;
		this.defaultConfig = defaultConfig;
	}

	@PostMapping("/start")
	public ResponseEntity<String> start(@RequestBody(required = false) StartPollingRequest request) throws IOException {
		if (scheduler.isRunning()) {
			return ResponseEntity.status(HttpStatus.CONFLICT).body("Polling has already started");
		}

		try {
			scheduler.start(createConfigToRun(request));
			return ResponseEntity.ok("Polling started");
		} catch (IllegalArgumentException exception) {
			return ResponseEntity.badRequest().body(exception.getMessage());
		}
	}

	private PollingConfig createConfigToRun(StartPollingRequest request) {
		PollingConfig config = new PollingConfig();
		config.setN(request == null || request.n() == null ? defaultConfig.getN() : request.n());
		config.setT(request == null || request.t() == null ? defaultConfig.getT() : request.t());
		config.setFormat(request == null || request.format() == null ? defaultConfig.getFormat() : request.format());
		config.setFile(request == null || request.file() == null ? defaultConfig.getFile() : request.file());
		config.setMode(request == null || request.mode() == null ? defaultConfig.getMode() : request.mode());

		Map<String, List<Map<String, String>>> sources = new HashMap<>(defaultConfig.getSources());

		if (request != null && request.sources() != null) {
			sources.putAll(request.sources());
		}

		config.setSources(sources);
		return config;
	}

	@PostMapping("/stop")
	public ResponseEntity<String> stop() {
		if (!scheduler.isRunning()) {
			return ResponseEntity.status(HttpStatus.CONFLICT).body("Polling has already stopped");
		}

		scheduler.stop();
		return ResponseEntity.ok("Polling stopped");
	}

	@GetMapping("/status")
	public ResponseEntity<PollingStatusResponse> status() {
		boolean running = scheduler.isRunning();
		int n = running ? scheduler.getCurrentN() : defaultConfig.getN();
		int t = running ? scheduler.getCurrentT() : defaultConfig.getT();
		return ResponseEntity.ok(new PollingStatusResponse(running, n, t, scheduler.getActiveSources()));
	}

	@GetMapping("/data")
	public ResponseEntity<List<DataRecord>> getData(@RequestParam(required = false) String source) throws IOException {
		return ResponseEntity.ok(scheduler.readData(source));
	}
}