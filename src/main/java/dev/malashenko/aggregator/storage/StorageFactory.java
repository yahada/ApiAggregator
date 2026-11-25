package dev.malashenko.aggregator.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Locale;

@Component
public class StorageFactory {
	private final ObjectMapper objectMapper;

	public StorageFactory(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public DataStorage create(String format, Path path) {
		return switch (format.toLowerCase(Locale.ROOT)) {
			case "json" -> new JsonStorage(path, objectMapper);
			case "csv" -> new CsvStorage(path, objectMapper);
			default -> throw new IllegalArgumentException("Unsupported format: " + format);
		};
	}
}