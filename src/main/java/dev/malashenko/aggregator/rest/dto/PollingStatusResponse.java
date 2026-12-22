package dev.malashenko.aggregator.rest.dto;

import java.util.List;

public record PollingStatusResponse(boolean running, int n, int t, List<String> activeSources) {
}
