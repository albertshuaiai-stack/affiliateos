package com.affiliateos.backend.tracking.application;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Component
public class PostbackAdapterRegistry {

    private final Map<String, PostbackAdapter> adaptersByNetworkCode = new HashMap<>();

    public PostbackAdapterRegistry(List<PostbackAdapter> adapters) {
        for (PostbackAdapter adapter : adapters) {
            for (String code : adapter.networkCodes()) {
                adaptersByNetworkCode.put(code.trim().toUpperCase(Locale.ROOT), adapter);
            }
        }
    }

    public Optional<PostbackAdapter> forNetworkCode(String networkCode) {
        if (networkCode == null || networkCode.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(adaptersByNetworkCode.get(networkCode.trim().toUpperCase(Locale.ROOT)));
    }

    public boolean supports(String networkCode) {
        return forNetworkCode(networkCode).isPresent();
    }
}
