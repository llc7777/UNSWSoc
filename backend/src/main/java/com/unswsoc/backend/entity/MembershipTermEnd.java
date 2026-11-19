package com.unswsoc.backend.entity;

// Why a membership term ended before its expiry (H18CBANANA-70). Running out at its expiry needs no reason.
public enum MembershipTermEnd {
	REVOKED,
	RENEWED,
	REJOINED
}
