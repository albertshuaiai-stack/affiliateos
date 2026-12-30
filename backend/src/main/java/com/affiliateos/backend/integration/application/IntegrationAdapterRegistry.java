package com.affiliateos.backend.integration.application;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Registry of {@link IntegrationAdapter} beans keyed by provider code.
 * A provider without a registered adapter cannot be connected (409
 * INTEGRATION_ADAPTER_NOT_AVAILABLE) and is never called.
 */
@Component
public class IntegrationAdapterRegistry {

    private final Map<String, IntegrationAdapter> adapters;

    public IntegrationAdapterRegistry(List<IntegrationAdapter> adapters) {
        Map<String, IntegrationAdapter> byCode = new LinkedHashMap<>();
        if (adapters != null) {
            for (IntegrationAdapter adapter : adapters) {
                String code = adapter.providerCode();
                if (code == null || code.isBlank()) {
                    throw new IllegalStateException(
                            "Integration adapter " + adapter.getClass().getName()
                                    + " must declare a provider code"
                    );
                }
                if (byCode.putIfAbsent(code, adapter) != null) {
                    throw new IllegalStateException(
                            "Duplicate integration adapter for provider code " + code
                    );
                }
            }
        }
        this.adapters = Map.copyOf(byCode);
    }

    public Optional<IntegrationAdapter> find(String providerCode) {
        if (providerCode == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(adapters.get(providerCode));
    }

    public IntegrationAdapter require(String providerCode) {
        return find(providerCode)
                .orElseThrow(IntegrationAdapterNotAvailableException::new);
    }

    public boolean hasAdapter(String providerCode) {
        return providerCode != null && adapters.containsKey(providerCode);
    }
}
