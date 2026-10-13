package com.unswsoc.backend.auth;

import com.unswsoc.backend.user.GlobalRole;
import java.io.Serializable;
import java.util.UUID;

/** Principal kept in the HTTP session. IDs only, no claims. */
public record SessionUser(UUID userId, GlobalRole globalRole) implements Serializable {}
