package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.ModelPricing;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface ModelPricingRepository extends JpaRepository<ModelPricing, UUID> {

    Optional<ModelPricing> findFirstByProviderAndModelAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
            String provider, String model, LocalDate onDate);
}
