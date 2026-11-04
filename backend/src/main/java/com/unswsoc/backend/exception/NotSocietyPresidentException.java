package com.unswsoc.backend.exception;

import org.springframework.security.access.AccessDeniedException;

/** Only a society's president assigns and removes its executives. Answered with 403 like any denial. */
public class NotSocietyPresidentException extends AccessDeniedException {

	public NotSocietyPresidentException() {
		super("Only this society's president can change its executives");
	}
}
