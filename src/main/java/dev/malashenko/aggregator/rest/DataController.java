package dev.malashenko.aggregator.rest;

import dev.malashenko.aggregator.model.DataRecord;
import dev.malashenko.aggregator.scheduling.PollingScheduler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/data")
public class DataController {
	private final PollingScheduler scheduler;

	public DataController(PollingScheduler scheduler) {
		this.scheduler = scheduler;
	}

	@GetMapping
	public List<DataRecord> getData(@RequestParam(required = false) String source) throws IOException {
		return scheduler.readData(source);
	}
}