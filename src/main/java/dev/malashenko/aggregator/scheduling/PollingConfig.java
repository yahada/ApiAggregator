package dev.malashenko.aggregator.scheduling;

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
	private int n = 3;
	private int t = 15;
	private String format = "json";
	private String file = "out.json";
	private String mode = "new";
	private Map<String, List<Map<String, String>>> sources = new LinkedHashMap<>();

}