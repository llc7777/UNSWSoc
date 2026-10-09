package com.unswsoc.backend.user;

import com.unswsoc.backend.credential.StudentClaims;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Stand-in for H18CBANANA-3/4's account creation. Only ever called with a VALID outcome. */
@Service
public class UserService {

	private final UserRepository users;

	public UserService(UserRepository users) {
		this.users = users;
	}

	@Transactional
	public User findOrCreate(StudentClaims claims) {
		return users.findByStudentId(claims.studentId())
				.orElseGet(() -> users.save(new User(claims.studentId(), claims.fullName())));
	}
}
