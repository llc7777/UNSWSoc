package com.unswsoc.backend.auth;

import com.unswsoc.backend.user.GlobalRole;

/** What the frontend needs to build guards and nav. Society memberships are added by H18CBANANA-6. */
public record MeResponse(Long userId, String displayName, GlobalRole globalRole) {}
