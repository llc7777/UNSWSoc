package com.unswsoc.backend.user;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Account creation on first sign-in (H18CBANANA-4). Only ever called after a VALID result. */
@Service
public class UserService {

	private final UserRepository users;

	public UserService(UserRepository users) {
		this.users = users;
	}

	@Transactional
	public User findOrCreate(String studentId) {
		return users.findByStudentId(studentId)
				.orElseGet(() -> users.save(new User(studentId)));
	}
}
