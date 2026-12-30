package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.AffiliateNetwork;
import com.affiliateos.backend.affiliate.domain.AffiliateNetworkStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AffiliateNetworkRepository extends JpaRepository<AffiliateNetwork, UUID> {

    Optional<AffiliateNetwork> findByCode(String code);

    boolean existsByCode(String code);

    List<AffiliateNetwork> findAllByStatusOrderByCodeAsc(AffiliateNetworkStatus status);
}
