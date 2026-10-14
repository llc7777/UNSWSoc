package com.unswsoc.backend.vc;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Connection to a CredWorks partner runtime. Used only when unswsoc.vc.mode=credworks. */
@ConfigurationProperties("unswsoc.vc.credworks")
public record CredWorksProperties(
		String managementUrl,
		String managementToken,
		@DefaultValue("5s") Duration timeout) {

	/** The token is a secret: keep it out of logs and error messages. */
	@Override
	public String toString() {
		return "CredWorksProperties[managementUrl=" + managementUrl + ", timeout=" + timeout + "]";
	}
}
