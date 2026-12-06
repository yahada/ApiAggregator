
package dev.malashenko.aggregator.http;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class HttpResponderTest {

	private HttpClient client;
	private HttpResponder responder;

	@BeforeEach
	void setUp() {
		client = mock(HttpClient.class);
		responder = new HttpResponder(client);
	}

	@SuppressWarnings("unchecked")
	private HttpResponse<String> createResponse(int statusCode, String body) {
		HttpResponse<String> response = mock(HttpResponse.class);
		when(response.statusCode()).thenReturn(statusCode);
		when(response.body()).thenReturn(body);
		return response;
	}

	private void mockClientResponse(HttpResponse<String> response) throws Exception {
		when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
	}

	private String executeRequest() throws IOException, InterruptedException {
		return responder.get("https://example.test/api");
	}

	@Test
	void returnsBodyForSuccessfulResponse() throws Exception {
		mockClientResponse(createResponse(200, "response body"));
		assertEquals("response body", executeRequest());
	}

	@Test
	void throwsIoExceptionForUnsuccessfulResponse() throws Exception {
		mockClientResponse(createResponse(503, "unavailable"));
		IOException exception = assertThrows(IOException.class, this::executeRequest);
		assertEquals("HTTP error: 503", exception.getMessage());
	}

	@Test
	void rejectsInvalidUrlBeforeSendingRequest() throws Exception {
		assertThrows(IllegalArgumentException.class, () -> responder.get("not a url"));
		verify(client, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
	}
}
