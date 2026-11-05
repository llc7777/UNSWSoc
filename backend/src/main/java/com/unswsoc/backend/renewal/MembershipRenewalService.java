package com.unswsoc.backend.renewal;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Remote native renewal calls run after the authorization/input transaction has committed. */
@Service
public class MembershipRenewalService {
    private final MembershipRenewalTransactions transactions;
    private final MembershipRenewalProvider provider;
    private final Clock clock;

    public MembershipRenewalService(MembershipRenewalTransactions transactions, MembershipRenewalProvider provider, Clock clock) {
        this.transactions = transactions;
        this.provider = provider;
        this.clock = clock;
    }

    public RenewalEligibility eligibility(UUID owner, UUID society) {
        return transactions.eligibility(owner, society);
    }

    public RenewalResponse request(UUID owner, UUID society) {
        return transactions.request(owner, society);
    }

    public List<RenewalResponse> mine(UUID owner) {
        return transactions.mine(owner);
    }

    public List<RenewalResponse> pending(UUID executive, UUID society) {
        return transactions.pending(executive, society);
    }

    public RenewalPolicy policy(UUID executive, UUID society) {
        return transactions.policy(executive, society);
    }

    public RenewalPolicy policy(UUID executive, UUID society, RenewalPolicy policy) {
        return transactions.policy(executive, society, policy);
    }

    public RenewalResponse approve(UUID executive, UUID society, UUID renewal) {
        return transactions.review(executive, society, renewal, null);
    }

    public RenewalResponse reject(UUID executive, UUID society, UUID renewal, String reason) {
        return transactions.review(executive, society, renewal, reason);
    }

    public RenewalResponse offer(UUID owner, UUID society, UUID renewal) {
        var prepared = transactions.prepare(owner, society, renewal);
        if (prepared.dispatch() == null || prepared.providerRenewalId() != null) {
            return prepared.response();
        }
        try {
            // The private idempotency key and full request body were persisted before this call.
            // Native replay recovers the same ceremony even if the first response was lost.
            var handoff = provider.create(prepared.dispatch());
            var response = transactions.handoff(owner, society, renewal, prepared.dispatch(), handoff);
            if ("OFFERED".equals(response.status()) && response.offerExpiresAt() != null
                    && !clock.instant().isBefore(response.offerExpiresAt())) {
                return result(owner, society, renewal);
            }
            return response;
        } catch (AccessDeniedException | ResponseStatusException denied) {
            throw denied;
        } catch (MembershipRenewalProvider.UnavailableException unavailable) {
            return transactions.unavailable(owner, society, renewal, unavailable.uncertain(), "PROVIDER_UNAVAILABLE");
        } catch (RuntimeException unavailable) {
            return transactions.unavailable(owner, society, renewal, true, "PROVIDER_UNAVAILABLE");
        }
    }

    public RenewalResponse result(UUID owner, UUID society, UUID renewal) {
        var prepared = transactions.prepare(owner, society, renewal);
        if (prepared.dispatch() == null) {
            return prepared.response();
        }
        if (prepared.providerRenewalId() == null) {
            return offer(owner, society, renewal);
        }
        try {
            var receipt = provider.poll(prepared.dispatch(), prepared.providerRenewalId());
            return transactions.receipt(owner, society, renewal, prepared.dispatch(), prepared.providerRenewalId(), receipt);
        } catch (AccessDeniedException | ResponseStatusException denied) {
            throw denied;
        } catch (RuntimeException unavailable) {
            return transactions.unavailable(owner, society, renewal, true, "PROVIDER_UNAVAILABLE");
        }
    }

    public RenewalResponse simulate(UUID owner, UUID society, UUID renewal, boolean successful) {
        if (!provider.simulated()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Renewal simulation is disabled");
        }
        var prepared = transactions.prepare(owner, society, renewal);
        if (prepared.dispatch() == null || prepared.providerRenewalId() == null
                || !"OFFERED".equals(prepared.response().status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No approved renewal offer is awaiting a test wallet");
        }
        provider.complete(prepared.providerRenewalId(), successful);
        return result(owner, society, renewal);
    }
}
