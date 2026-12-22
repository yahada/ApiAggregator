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
import java.util.LinkedHashMap;
import java.util.List;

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
		try {
			scheduler.start(createConfigToRun(request));
			return ResponseEntity.ok("Polling started");
		} catch (IllegalArgumentException exception) {
			return ResponseEntity.badRequest().body(exception.getMessage());
		} catch (IllegalStateException exception) {
			return ResponseEntity.status(HttpStatus.CONFLICT).body(exception.getMessage());
		}
	}

	@PostMapping("/stop")
	public ResponseEntity<String> stop() {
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

	private PollingConfig createConfigToRun(StartPollingRequest request) {
		if (request == null) {
			return defaultConfig;
		}

		PollingConfig config = new PollingConfig();
		config.setN(request.n() == null ? defaultConfig.getN() : request.n());
		config.setT(request.t() == null ? defaultConfig.getT() : request.t());
		config.setFormat(request.format() == null ? defaultConfig.getFormat() : request.format());
		config.setFile(request.file() == null ? defaultConfig.getFile() : request.file());
		config.setMode(request.mode() == null ? defaultConfig.getMode() : request.mode());

		var sources = new LinkedHashMap<>(defaultConfig.getSources());
		if (request.sources() != null) {
			sources.putAll(request.sources());
		}
		config.setSources(sources);
		return config;
	}
}
