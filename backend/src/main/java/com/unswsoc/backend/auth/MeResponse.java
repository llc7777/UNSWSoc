package com.unswsoc.backend.auth;

import com.unswsoc.backend.user.GlobalRole;
import java.util.UUID;

/** What the frontend needs to build guards and nav. Society memberships are added by H18CBANANA-6. */
public record MeResponse(UUID userId, GlobalRole globalRole) {}
