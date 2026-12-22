package dev.malashenko.aggregator.rest.dto;

import java.util.List;
import java.util.Map;

public record StartPollingRequest(
	Integer n, Integer t, String format, String file, String mode,
	Map<String, List<Map<String, String>>> sources
) {
}