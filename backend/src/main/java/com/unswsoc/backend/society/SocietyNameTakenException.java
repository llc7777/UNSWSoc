package com.unswsoc.backend.society;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class SocietyNameTakenException extends RuntimeException {

	public SocietyNameTakenException(String name) {
		super("A society called '" + name + "' already exists or is pending");
	}
}
