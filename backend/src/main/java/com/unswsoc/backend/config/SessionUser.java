package com.unswsoc.backend.config;

import java.io.Serializable;
import java.util.UUID;

/**
 * Principal kept in the HTTP session. Only the user id: roles are read from the role assignments on every
 * request (RoleRefreshFilter), so a role change applies to sessions that are already signed in.
 */
public record SessionUser(UUID userId) implements Serializable {}
