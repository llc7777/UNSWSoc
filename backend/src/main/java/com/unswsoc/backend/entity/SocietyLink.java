package com.unswsoc.backend.entity;

import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SocietyLink {

	@Column(nullable = false, length = 80)
	private String label;

	@Column(nullable = false, length = 2048)
	private String url;

	public SocietyLink(String label, String url) {
		this.label = Objects.requireNonNull(label, "label is required");
		this.url = Objects.requireNonNull(url, "url is required");
	}
}
