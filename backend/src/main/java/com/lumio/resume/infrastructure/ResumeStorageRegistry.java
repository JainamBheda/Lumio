package com.lumio.resume.infrastructure;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

@Component
public final class ResumeStorageRegistry {
	private final Map<String, ResumeObjectStorage> providers;
	private final String currentProvider;

	public ResumeStorageRegistry(ResumeStorageProperties properties, java.util.List<ResumeObjectStorage> storage) {
		this.providers = storage.stream().collect(Collectors.toUnmodifiableMap(
				ResumeObjectStorage::provider, Function.identity()));
		this.currentProvider = properties.provider();
		if (!providers.containsKey(currentProvider)) {
			throw new IllegalStateException("Configured resume storage provider is unavailable.");
		}
	}

	public ResumeObjectStorage current() { return forProvider(currentProvider); }

	public ResumeObjectStorage forProvider(String provider) {
		ResumeObjectStorage storage = providers.get(provider);
		if (storage == null) throw new IllegalStateException("Resume storage provider is unavailable.");
		return storage;
	}
}
