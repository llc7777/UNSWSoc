package com.unswsoc.backend.repository;

import java.util.UUID;

import com.unswsoc.backend.entity.CredentialCheck;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.Repository;

/** Insert and read only: the log has no update or delete, in code or (see V4) in the database. */
public interface CredentialCheckRepository
		extends Repository<CredentialCheck, UUID>, JpaSpecificationExecutor<CredentialCheck> {

	CredentialCheck save(CredentialCheck check);
}
