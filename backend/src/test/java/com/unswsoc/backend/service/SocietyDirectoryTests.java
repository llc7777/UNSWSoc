package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.ExecutiveResponse;
import com.unswsoc.backend.dto.PageResponse;
import com.unswsoc.backend.dto.SocietyDetailResponse;
import com.unswsoc.backend.dto.SocietySummaryResponse;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyCategory;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@Transactional
class SocietyDirectoryTests {

	// Every test society name contains this, so searches ignore rows from other tests.
	private static final String TOKEN = "Qzx";

	@Autowired
	private SocietyDirectoryService directory;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private UserRepository users;

	@Autowired
	private RoleRepository roles;

	@Autowired
	private RoleAssignmentRepository roleAssignments;

	private Society society(String name, SocietyCategory category, SocietyStatus status) {
		String fullName = TOKEN + " " + name;
		return societies.save(new Society(SocietyService.slugOf(fullName), fullName, "About " + name,
				category, status));
	}

	private List<String> namesFound(String search, SocietyCategory category) {
		return directory.browse(search, category, 0, 50).content().stream()
				.map(SocietySummaryResponse::name).toList();
	}

    // Unapproved societies are hidden
	@Test
	void browseHidesSocietiesThatAreNotApproved() {
		society("Approved Club", SocietyCategory.SPORT, SocietyStatus.APPROVED);
		society("Pending Club", SocietyCategory.SPORT, SocietyStatus.PENDING);
		society("Rejected Club", SocietyCategory.SPORT, SocietyStatus.REJECTED);
		society("Suspended Club", SocietyCategory.SPORT, SocietyStatus.SUSPENDED);

		assertEquals(List.of(TOKEN + " Approved Club"), namesFound(TOKEN, null));
	}

    // Ignore case when searching society names
	@Test
	void searchIgnoresCaseAndMatchesPartOfName() {
		society("Chess Club", SocietyCategory.SPECIAL_INTEREST, SocietyStatus.APPROVED);
		society("Rowing Club", SocietyCategory.SPORT, SocietyStatus.APPROVED);

		assertEquals(List.of(TOKEN + " Chess Club"), namesFound("QZX CHE", null));
	}

    // Category filter check
	@Test
	void categoryFilterKeepsOnlyThatCategory() {
		society("Chess Club", SocietyCategory.SPECIAL_INTEREST, SocietyStatus.APPROVED);
		society("Rowing Club", SocietyCategory.SPORT, SocietyStatus.APPROVED);

		assertEquals(List.of(TOKEN + " Rowing Club"), namesFound(TOKEN, SocietyCategory.SPORT));
	}

    // Requested pages are returned
	@Test
	void pagingReturnsRequestedPageSortedByName() {
		society("Charlie Club", SocietyCategory.SPORT, SocietyStatus.APPROVED);
		society("Alpha Club", SocietyCategory.SPORT, SocietyStatus.APPROVED);
		society("Bravo Club", SocietyCategory.SPORT, SocietyStatus.APPROVED);

		PageResponse<SocietySummaryResponse> first = directory.browse(TOKEN, null, 0, 2);
		PageResponse<SocietySummaryResponse> second = directory.browse(TOKEN, null, 1, 2);

		assertEquals(List.of(TOKEN + " Alpha Club", TOKEN + " Bravo Club"),
				first.content().stream().map(SocietySummaryResponse::name).toList());
		assertEquals(List.of(TOKEN + " Charlie Club"),
				second.content().stream().map(SocietySummaryResponse::name).toList());
		assertEquals(3, first.totalElements());
		assertEquals(2, first.totalPages());
	}

    // Cannot see details of societies that dont exist or are pending
	@Test
	void detailOfMissingOrUnapprovedSocietyIsNotFound() {
		Society pending = society("Pending Club", SocietyCategory.SPORT, SocietyStatus.PENDING);

		assertThrows(SocietyNotFoundException.class, () -> directory.get(pending.getId()));
		assertThrows(SocietyNotFoundException.class, () -> directory.get(UUID.randomUUID()));
	}

    // Exec details
	@Test
	void detailListsExecutivesByTitleAndDisplayName() {
		Society chess = society("Chess Club", SocietyCategory.SPECIAL_INTEREST, SocietyStatus.APPROVED);
		Role executive = roles.findById(RoleName.EXECUTIVE)
				.orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		User president = users.save(new User("Pat President", "pat.qzx@example.test", UserStatus.ACTIVE));
		User helper = users.save(new User("Sam Helper", "sam.qzx@example.test", UserStatus.ACTIVE));
		roleAssignments.save(new RoleAssignment(president, executive, chess, "President"));
		roleAssignments.save(new RoleAssignment(helper, executive, chess));

		SocietyDetailResponse detail = directory.get(chess.getId());

		assertEquals(SocietyCategory.SPECIAL_INTEREST, detail.category());
		assertEquals(List.of(new ExecutiveResponse("President", "Pat President"),
				new ExecutiveResponse("Executive", "Sam Helper")), detail.executives());
	}

    // Data not exposed
	@Test
	void publicDtosExposeNoMemberPersonalData() {
		assertEquals(List.of("title", "displayName"), fieldsOf(ExecutiveResponse.class));
		assertEquals(List.of("id", "slug", "name", "description", "category"),
				fieldsOf(SocietySummaryResponse.class));
		assertEquals(List.of("id", "slug", "name", "description", "category", "executives", "links"),
				fieldsOf(SocietyDetailResponse.class));
	}

	private static List<String> fieldsOf(Class<? extends Record> type) {
		return Arrays.stream(type.getRecordComponents()).map(component -> component.getName()).toList();
	}
}
