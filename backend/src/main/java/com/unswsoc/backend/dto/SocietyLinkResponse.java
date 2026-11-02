package com.unswsoc.backend.dto;

import com.unswsoc.backend.entity.SocietyLink;

public record SocietyLinkResponse(String label, String url) {

	public static SocietyLinkResponse from(SocietyLink link) {
		return new SocietyLinkResponse(link.getLabel(), link.getUrl());
	}
}
