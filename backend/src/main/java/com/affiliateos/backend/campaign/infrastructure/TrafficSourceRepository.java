package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.TrafficSource;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TrafficSourceRepository extends JpaRepository<TrafficSource, UUID> {

    Optional<TrafficSource> findByCode(String code);

    List<TrafficSource> findAllByOrderByCodeAsc();
}
