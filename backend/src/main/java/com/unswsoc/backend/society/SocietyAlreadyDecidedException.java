package com.unswsoc.backend.society;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class SocietyAlreadyDecidedException extends RuntimeException {

	public SocietyAlreadyDecidedException(Long societyId, SocietyStatus status) {
		super("Society request " + societyId + " is already " + status);
	}
}
