package dev.malashenko.aggregator.rest;

import dev.malashenko.aggregator.model.DataRecord;
import dev.malashenko.aggregator.scheduling.PollingConfig;
import dev.malashenko.aggregator.scheduling.PollingScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PollingControllerTest {
	private PollingScheduler scheduler;
	private PollingConfig defaults;
	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		scheduler = mock(PollingScheduler.class);
		when(scheduler.isRunning()).thenReturn(false);
		defaults = defaultConfig();
		mockMvc = MockMvcBuilders.standaloneSetup(new PollingController(scheduler, defaults)).build();
	}

	@Test
	void startsWithDefaultsWhenRequestBodyIsAbsent() throws Exception {
		mockMvc.perform(post("/polling/start"))
			.andExpect(status().isOk())
			.andExpect(content().string("Polling started"));

		ArgumentCaptor<PollingConfig> config = ArgumentCaptor.forClass(PollingConfig.class);
		verify(scheduler).start(config.capture());
		assertConfig(config.getValue(), 2, 10, "json", "results.json", "new");
		assertEquals(defaults.getSources(), config.getValue().getSources());
	}

	@Test
	void overridesProvidedFieldsAndReplacesOnlyProvidedSourceParameters() throws Exception {
		String request = """
			{"n":4,"format":"csv","sources":{"usgs":[{"limit":"5"}]}}
			""";

		mockMvc.perform(post("/polling/start")
			                .contentType("application/json")
			                .content(request))
			.andExpect(status().isOk());

		ArgumentCaptor<PollingConfig> config = ArgumentCaptor.forClass(PollingConfig.class);
		verify(scheduler).start(config.capture());
		assertConfig(config.getValue(), 4, 10, "csv", "results.json", "new");
		assertEquals(List.of(Map.of("limit", "5")), config.getValue().getSources().get("usgs"));
		assertEquals(defaults.getSources().get("kitsu"), config.getValue().getSources().get("kitsu"));
	}

	@Test
	void returnsBadRequestWhenSchedulerRejectsStartParameters() throws Exception {
		doThrow(new IllegalArgumentException("n must be greater than zero"))
			.when(scheduler).start(any(PollingConfig.class));

		mockMvc.perform(post("/polling/start"))
			.andExpect(status().isBadRequest())
			.andExpect(content().string("n must be greater than zero"));
	}

	@Test
	void returnsConflictWhenPollingIsAlreadyRunning() throws Exception {
		when(scheduler.isRunning()).thenReturn(true);

		mockMvc.perform(post("/polling/start"))
			.andExpect(status().isConflict())
			.andExpect(content().string("Polling has already started"));
		verify(scheduler, never()).start(any(PollingConfig.class));
	}

	@Test
	void stopsRunningPollingAndRejectsStopWhenAlreadyStopped() throws Exception {
		when(scheduler.isRunning()).thenReturn(false, true);

		mockMvc.perform(post("/polling/stop"))
			.andExpect(status().isConflict())
			.andExpect(content().string("Polling has already stopped"));
		verify(scheduler, never()).stop();
		mockMvc.perform(post("/polling/stop"))
			.andExpect(status().isOk())
			.andExpect(content().string("Polling stopped"));
		verify(scheduler).stop();
	}

	@Test
	void returnsStoppedAndRunningStatus() throws Exception {
		when(scheduler.isRunning()).thenReturn(false, true);
		when(scheduler.getActiveSources()).thenReturn(List.of("usgs"));
		when(scheduler.getCurrentN()).thenReturn(3);
		when(scheduler.getCurrentT()).thenReturn(15);

		mockMvc.perform(get("/polling/status"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.running", is(false)))
			.andExpect(jsonPath("$.n", is(2)))
			.andExpect(jsonPath("$.t", is(10)));

		mockMvc.perform(get("/polling/status"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.running", is(true)))
			.andExpect(jsonPath("$.n", is(3)))
			.andExpect(jsonPath("$.t", is(15)))
			.andExpect(jsonPath("$.activeSources[0]", is("usgs")));
	}

	@Test
	void returnsDataAndPassesOptionalSourceFilter() throws Exception {
		DataRecord record = new DataRecord("usgs", "event-1", Instant.parse("2024-01-01T00:00:00Z"), Map.of("place", "Alaska"));
		when(scheduler.readData("usgs")).thenReturn(List.of(record));

		mockMvc.perform(get("/polling/data").param("source", "usgs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].source", is("usgs")))
			.andExpect(jsonPath("$[0].entityId", is("event-1")));
		verify(scheduler).readData("usgs");
	}

	private PollingConfig defaultConfig() {
		PollingConfig config = new PollingConfig();
		config.setN(2);
		config.setT(10);
		config.setFormat("json");
		config.setFile("results.json");
		config.setMode("new");
		config.setSources(Map.of(
			"usgs", List.of(Map.of("limit", "10"), Map.of("limit", "20")),
			"kitsu", List.of(Map.of("page[limit]", "5"))
		));
		return config;
	}

	private void assertConfig(PollingConfig config, int n, int t, String format, String file, String mode) {
		assertEquals(n, config.getN());
		assertEquals(t, config.getT());
		assertEquals(format, config.getFormat());
		assertEquals(file, config.getFile());
		assertEquals(mode, config.getMode());
	}
}