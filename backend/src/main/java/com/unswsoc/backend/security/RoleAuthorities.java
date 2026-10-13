package com.unswsoc.backend.security;

import com.unswsoc.backend.entity.RoleName;
import java.util.Collection;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** The one place a RoleName becomes a Spring Security authority: STUDENT, EXECUTIVE and ADMIN are ROLE_<name>. */
public final class RoleAuthorities {

	private static final String PREFIX = "ROLE_";

	private RoleAuthorities() {}

	public static List<GrantedAuthority> of(Collection<RoleName> roles) {
		return roles.stream().sorted().<GrantedAuthority>map(r -> new SimpleGrantedAuthority(PREFIX + r.name())).toList();
	}

	/** The role names behind an authentication's authorities, for the API to report. */
	public static List<String> namesOf(Collection<? extends GrantedAuthority> authorities) {
		return authorities.stream()
				.map(GrantedAuthority::getAuthority)
				.filter(a -> a.startsWith(PREFIX))
				.map(a -> a.substring(PREFIX.length()))
				.sorted()
				.toList();
	}
}
