package dev.malashenko.aggregator.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.malashenko.aggregator.http.HttpResponder;
import dev.malashenko.aggregator.scheduling.PollingConfig;
import dev.malashenko.aggregator.source.ApiSourceRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.net.http.HttpClient;

@Configuration
public class AppConfig {
	@Bean
	public ObjectMapper objectMapper() {
		return new ObjectMapper()
			       .registerModule(new JavaTimeModule())
			       .registerModule(new Jdk8Module())
			       .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
	}

	@Bean
	public HttpClient httpClient() {
		return HttpClient.newHttpClient();
	}

	@Bean
	public HttpResponder httpResponder(HttpClient httpClient) {
		return new HttpResponder(httpClient);
	}

	@Bean
	public ApiSourceRegistry apiSourceRegistry(HttpResponder httpResponder, ObjectMapper objectMapper) {
		return new ApiSourceRegistry(httpResponder, objectMapper);
	}

	@Bean
	public ThreadPoolTaskScheduler pollingTaskScheduler(PollingConfig config) {
		ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
		scheduler.setPoolSize(config.getN());
		scheduler.setThreadNamePrefix("polling-");
		scheduler.setWaitForTasksToCompleteOnShutdown(true);
		scheduler.setAwaitTerminationSeconds(15);
		scheduler.setRemoveOnCancelPolicy(true);
		return scheduler;
	}
}