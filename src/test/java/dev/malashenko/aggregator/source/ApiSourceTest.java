package dev.malashenko.aggregator.source;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.malashenko.aggregator.http.HttpResponder;
import dev.malashenko.aggregator.model.DataRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApiSourceTest {
	private final ObjectMapper objectMapper = new ObjectMapper();
	private HttpResponder responder;
	private EarthquakeUsgsHttpApiSource usgs;
	private HackerNewsHttpApiSource hackerNews;
	private KitsuHttpApiSource kitsu;

	@BeforeEach
	void setUp() {
		responder = mock(HttpResponder.class);
		usgs = new EarthquakeUsgsHttpApiSource(responder, objectMapper);
		hackerNews = new HackerNewsHttpApiSource(responder, objectMapper);
		kitsu = new KitsuHttpApiSource(responder, objectMapper);
	}

	@Test
	void mapsUsgsFeaturesAndUsesDefaultsForMissingFields() throws Exception {
		List<DataRecord> records = usgs.map("""
			{"features":[
			  {"id":"event-1","properties":{"time":1000,"place":"Alaska","mag":5.2,"type":"earthquake"}},
			  {"properties":{}}
			]}
			""");

		assertEquals(2, records.size());
		assertEquals("usgs", records.getFirst().source());
		assertEquals("event-1", records.getFirst().entityId());
		assertEquals(Instant.ofEpochMilli(1000), records.getFirst().timestamp());
		assertEquals("Alaska", records.getFirst().metrics().get("place"));
		assertEquals(5.2, records.getFirst().metrics().get("magnitude"));
		assertEquals("unknown", records.get(1).entityId());
		assertEquals("unknown", records.get(1).metrics().get("place"));
		assertEquals("earthquake", records.get(1).metrics().get("type"));
		assertFalse(records.get(1).metrics().containsKey("magnitude"));
	}

	@Test
	void fetchesUsgsUsingEncodedQueryParameters() throws Exception {
		when(responder.get("https://earthquake.usgs.gov/fdsnws/event/1/query?format=geojson&search=Alaska+quake"))
			.thenReturn("{\"features\":[]}");

		assertEquals(List.of(), usgs.fetch(Map.of("search", "Alaska quake")));
		verify(responder).get("https://earthquake.usgs.gov/fdsnws/event/1/query?format=geojson&search=Alaska+quake");
	}

	@Test
	void mapsHackerNewsHitsAndOmitsMissingNumericPoints() throws Exception {
		List<DataRecord> records = hackerNews.map("""
			{"hits":[
			  {"objectID":"42","created_at_i":10,"title":"Java","points":7,"url":"https://example.test","num_comments":2},
			  {"created_at_i":0,"title":"Spring"}
			]}
			""");

		assertEquals(2, records.size());
		assertEquals("hackernews", records.getFirst().source());
		assertEquals("42", records.getFirst().entityId());
		assertEquals(Instant.ofEpochSecond(10), records.getFirst().timestamp());
		assertEquals(7, records.getFirst().metrics().get("points"));
		assertEquals("", records.get(1).metrics().get("url"));
		assertEquals(0, records.get(1).metrics().get("num_comments"));
		assertFalse(records.get(1).metrics().containsKey("points"));
	}

	@Test
	void fetchesHackerNewsAndMapsResponse() throws Exception {
		when(responder.get("https://hn.algolia.com/api/v1/search?query=java"))
			.thenReturn("{\"hits\":[{\"objectID\":\"1\"}]}");

		assertEquals("1", hackerNews.fetch(Map.of("query", "java")).getFirst().entityId());
		verify(responder).get("https://hn.algolia.com/api/v1/search?query=java");
	}

	@Test
	void mapsKitsuItemsAndUsesAttributeDefaults() throws Exception {
		List<DataRecord> records = kitsu.map("""
			{"data":[
			  {"id":"anime-1","attributes":{"createdAt":"2024-01-02T03:04:05Z","titles":{"en":"Example"},"averageRating":85.5,"status":"current","episodeCount":12}},
			  {"id":"anime-2","attributes":{}}
			]}
			""");

		assertEquals(2, records.size());
		assertEquals("kitsu", records.getFirst().source());
		assertEquals("anime-1", records.getFirst().entityId());
		assertEquals(Instant.parse("2024-01-02T03:04:05Z"), records.getFirst().timestamp());
		assertEquals("Example", records.getFirst().metrics().get("title"));
		assertEquals(85.5, records.getFirst().metrics().get("averageRating"));
		assertEquals("unknown", records.get(1).metrics().get("title"));
		assertEquals("unknown", records.get(1).metrics().get("status"));
		assertEquals(0, records.get(1).metrics().get("episodeCount"));
	}

	@Test
	void fetchesKitsuWithEmptyParametersAndRejectsInvalidTimestamp() throws Exception {
		when(responder.get("https://kitsu.io/api/edge/anime")).thenReturn("{\"data\":[]}");

		assertEquals(List.of(), kitsu.fetch(Map.of()));
		verify(responder).get("https://kitsu.io/api/edge/anime");
		assertThrows(java.time.format.DateTimeParseException.class,
			() -> kitsu.map("{\"data\":[{\"attributes\":{\"createdAt\":\"bad-date\"}}]}"));
	}

	@Test
	void registryProvidesKnownSourcesAndRejectsUnknownNames() {
		ApiSourceRegistry registry = new ApiSourceRegistry(responder, objectMapper);

		assertInstanceOf(EarthquakeUsgsHttpApiSource.class, registry.get("usgs"));
		assertInstanceOf(HackerNewsHttpApiSource.class, registry.get("hackernews"));
		assertInstanceOf(KitsuHttpApiSource.class, registry.get("kitsu"));
		assertThrows(IllegalArgumentException.class, () -> registry.get("unknown"));
	}
}