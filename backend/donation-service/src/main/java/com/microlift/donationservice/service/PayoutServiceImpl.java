package com.microlift.donationservice.service;

import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.donationservice.entity.Payout;
import com.microlift.donationservice.repository.PayoutRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PayoutServiceImpl implements PayoutService {

    private final PayoutRepository payoutRepository;

    public PayoutServiceImpl(PayoutRepository payoutRepository) {
        this.payoutRepository = payoutRepository;
    }

    @Override
    @Transactional
    public Payout createPayoutRequest(Long beneficiaryId, Double amount) {
        return payoutRepository.save(Payout.builder()
                .beneficiaryId(beneficiaryId)
                .amount(amount)
                .status(Payout.Status.PENDING)
                .build());
    }

    @Override
    @Transactional
    public Payout approvePayout(Long payoutId) {
        Payout payout = payoutRepository.findById(payoutId)
                .orElseThrow(() -> new ResourceNotFoundException("Payout not found"));
        if (payout.getStatus() != Payout.Status.PENDING) {
            throw new ConflictException("Only a pending payout can be approved");
        }
        // The bank transfer itself is still simulated; see docs/adr/0004 for the target design.
        payout.setStatus(Payout.Status.PROCESSED);
        payout.setTransactionReference("payout_" + UUID.randomUUID());
        payout.setProcessedAt(LocalDateTime.now());
        return payoutRepository.save(payout);
    }

    @Override
    public List<Payout> getPayoutsByBeneficiary(Long beneficiaryId) {
        return payoutRepository.findByBeneficiaryId(beneficiaryId);
    }

    @Override
    public List<Payout> getAllPayouts() {
        return payoutRepository.findAll();
    }
}
