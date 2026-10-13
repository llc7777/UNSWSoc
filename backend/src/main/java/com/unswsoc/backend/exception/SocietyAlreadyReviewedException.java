package com.unswsoc.backend.exception;

import java.util.UUID;

import com.unswsoc.backend.entity.SocietyStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class SocietyAlreadyReviewedException extends RuntimeException {

	public SocietyAlreadyReviewedException(UUID societyId, SocietyStatus status) {
		super("Society " + societyId + " is already " + status);
	}
}
