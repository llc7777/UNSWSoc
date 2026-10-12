package com.unswsoc.backend.society;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class SocietyNotFoundException extends RuntimeException {

	public SocietyNotFoundException(Long societyId) {
		super("No society request " + societyId);
	}
}
