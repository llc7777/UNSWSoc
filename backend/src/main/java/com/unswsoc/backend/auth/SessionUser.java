package com.unswsoc.backend.auth;

import com.unswsoc.backend.user.GlobalRole;
import java.io.Serializable;

/** Principal kept in the HTTP session. IDs only, no claims. */
public record SessionUser(Long userId, GlobalRole globalRole) implements Serializable {}
