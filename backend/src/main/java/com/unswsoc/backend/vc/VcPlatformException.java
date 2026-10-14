package com.unswsoc.backend.vc;

/** EDU_VC could not start a presentation request. The message never contains claims or capabilities. */
public class VcPlatformException extends RuntimeException {

	public VcPlatformException(String message) {
		super(message);
	}

	public VcPlatformException(String message, Throwable cause) {
		super(message, cause);
	}
}
