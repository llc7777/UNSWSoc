package com.unswsoc.backend.user;

import java.util.UUID;

/** What the auth layer needs to know about a user: who they are and their portal-wide role. */
public record UserAccount(UUID id, GlobalRole globalRole) {}
