package dev.malashenko.aggregator.scheduling;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Setter
@Getter
@ConfigurationProperties(prefix = "polling")
public class PollingConfig {
	private int n;
	private int t;
	private String format;
	private String file;
	private String mode;
	private Map<String, List<Map<String, String>>> sources;
}