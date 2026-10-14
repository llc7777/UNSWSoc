package com.unswsoc.backend.exception;

import org.springframework.security.access.AccessDeniedException;

/**
 * The caller holds the executive role, but not for this society. It is still an AccessDeniedException, so
 * the security handler answers 403, and nothing runs. The handler uses the type to say why.
 */
public class NotSocietyExecutiveException extends AccessDeniedException {

	public NotSocietyExecutiveException() {
		super("Not an executive of this society");
	}
}
