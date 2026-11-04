package com.unswsoc.backend.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.RecordComponent;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import org.junit.jupiter.api.Test;

class RevocationResponsesTest {

	private static final Instant NOW = Instant.parse("2026-11-03T01:00:00Z");

	private final User member = new User("Member", "member@revoke.test", UserStatus.ACTIVE);
	private final User exec = new User("Exec", "exec@revoke.test", UserStatus.ACTIVE);
	private final Society society = new Society("revoke-chess", "Revoke Chess", "About", SocietyStatus.APPROVED);

	private Membership revoked() {
		Membership membership = new Membership(member, society, MembershipStatus.ACTIVE,
				NOW.minus(Duration.ofDays(10)), NOW.plus(Duration.ofDays(60)));
		membership.revoke(exec, "Removed for conduct", NOW);
		return membership;
	}

	@Test
	void executivesSeeWhenAndWhyAMembershipWasRevoked() {
		MemberResponse response = MemberResponse.from(revoked());

		assertThat(response.status()).isEqualTo(MembershipStatus.REVOKED);
		assertThat(response.revokedAt()).isEqualTo(NOW);
		assertThat(response.revocationReason()).isEqualTo("Removed for conduct");
	}

	@Test
	void theMemberSeesThatItWasRevokedAndWhenButNeverTheReason() {
		MyMembershipResponse response = MyMembershipResponse.from(revoked(), NOW.plus(Duration.ofDays(1)));

		// Revoked even though the term would still be running
		assertThat(response.status()).isEqualTo(MembershipStatus.REVOKED);
		assertThat(response.revokedAt()).isEqualTo(NOW);
		assertThat(Arrays.stream(MyMembershipResponse.class.getRecordComponents()).map(RecordComponent::getName))
				.noneMatch(name -> name.toLowerCase().contains("reason") || name.toLowerCase().contains("revokedby"));
	}

	@Test
	void anUnrevokedMembershipCarriesNoRevocationRecord() {
		Membership active = new Membership(member, society, MembershipStatus.ACTIVE,
				NOW.minus(Duration.ofDays(10)), NOW.plus(Duration.ofDays(60)));

		assertThat(MemberResponse.from(active).revokedAt()).isNull();
		assertThat(MemberResponse.from(active).revocationReason()).isNull();
		assertThat(MyMembershipResponse.from(active, NOW).revokedAt()).isNull();
	}
}
