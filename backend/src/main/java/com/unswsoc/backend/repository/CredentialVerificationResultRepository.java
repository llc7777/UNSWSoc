package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.VerificationPurpose;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CredentialVerificationResultRepository extends JpaRepository<CredentialVerificationResult, UUID> {

	Optional<CredentialVerificationResult> findFirstByApplicationIdAndVerificationPurpose(
			UUID applicationId, VerificationPurpose verificationPurpose);

	List<CredentialVerificationResult> findAllByUserId(UUID userId);
}
