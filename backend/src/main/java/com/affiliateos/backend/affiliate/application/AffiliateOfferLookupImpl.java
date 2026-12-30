package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.api.AffiliateOfferLookup;
import com.affiliateos.backend.affiliate.domain.AffiliateNetwork;
import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class AffiliateOfferLookupImpl implements AffiliateOfferLookup {

    private final OfferRepository offerRepository;
    private final ProgramRepository programRepository;
    private final NetworkAccountRepository accountRepository;
    private final AffiliateNetworkRepository networkRepository;

    public AffiliateOfferLookupImpl(
            OfferRepository offerRepository,
            ProgramRepository programRepository,
            NetworkAccountRepository accountRepository,
            AffiliateNetworkRepository networkRepository
    ) {
        this.offerRepository = offerRepository;
        this.programRepository = programRepository;
        this.accountRepository = accountRepository;
        this.networkRepository = networkRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OfferSnapshot> findOffer(UUID workspaceId, UUID offerId) {
        if (workspaceId == null || offerId == null) {
            return Optional.empty();
        }
        return offerRepository.findByIdAndWorkspaceId(offerId, workspaceId)
                .flatMap(offer -> programRepository
                        .findByIdAndWorkspaceId(offer.getProgramId(), workspaceId)
                        .flatMap(program -> accountRepository
                                .findByIdAndWorkspaceId(program.getNetworkAccountId(), workspaceId)
                                .map(account -> snapshot(offer, account))));
    }

    private OfferSnapshot snapshot(Offer offer, NetworkAccount account) {
        String networkCode = networkRepository.findById(account.getNetworkId())
                .map(AffiliateNetwork::getCode)
                .orElse("");
        return new OfferSnapshot(
                offer.getId(),
                offer.getWorkspaceId(),
                offer.getName(),
                offer.getExternalOfferId(),
                offer.getLandingUrl(),
                offer.getTrackingUrl(),
                offer.getCountries(),
                offer.getStatus().name(),
                account.getId(),
                networkCode,
                account.getExternalAccountId()
        );
    }
}
