package com.unswsoc.backend.dto;

import java.net.URI;
import java.net.URISyntaxException;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.unswsoc.backend.entity.SocietyLink;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SocietyLinkRequest(
		@NotBlank @Size(max = 80) String label,
		@NotBlank @Size(max = 2048) String url) {

	@JsonIgnore
	@AssertTrue(message = "url must be an absolute HTTP or HTTPS URL without credentials")
	public boolean isValidUrl() {
		if (url == null || url.chars().anyMatch(character -> Character.isISOControl(character) || character == '\\')) {
			return false;
		}
		try {
			URI uri = new URI(url);
			return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
					&& uri.getHost() != null && uri.getRawUserInfo() == null
					&& (uri.getPort() == -1 || (uri.getPort() > 0 && uri.getPort() <= 65535));
		} catch (URISyntaxException exception) {
			return false;
		}
	}

	public SocietyLink toEntity() {
		return new SocietyLink(label.trim(), url.trim());
	}
}
