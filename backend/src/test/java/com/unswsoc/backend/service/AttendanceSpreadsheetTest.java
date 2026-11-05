package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.AttendanceExport;
import com.unswsoc.backend.dto.AttendanceExportRow;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class AttendanceSpreadsheetTest {

	private static Sheet sheetOf(AttendanceExport export) throws IOException {
		XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(AttendanceSpreadsheet.write(export)));
		return workbook.getSheet("Attendance");
	}

	private static AttendanceExport export(List<AttendanceExportRow> attendees) {
		return new AttendanceExport(UUID.randomUUID(), "Robotics Build Night", "robotics-build-night",
				Instant.parse("2026-10-16T10:00:00Z"), attendees);
	}

	@Test
	void onlyArcsFieldsEachRowVerifiedThenTheTotal() throws IOException {
		Sheet sheet = sheetOf(export(List.of(
				new AttendanceExportRow("Alex N.", "z5000001", Instant.parse("2026-10-16T07:04:00Z")),
				new AttendanceExportRow("Sam K.", "z5000002", Instant.parse("2026-10-16T06:55:00Z")))));

		assertEquals("Robotics Build Night", sheet.getRow(0).getCell(0).getStringCellValue());
		// 10:00 UTC on 16 Oct is 9:00 pm in Sydney (daylight time)
		assertEquals("Ended 16 Oct 2026, 9:00 PM (Sydney time)", sheet.getRow(1).getCell(0).getStringCellValue());

		Row header = sheet.getRow(3);
		assertEquals(List.of("Display name", "zID", "Check-in time (Sydney)", "Verification"),
				List.of(header.getCell(0).getStringCellValue(), header.getCell(1).getStringCellValue(),
						header.getCell(2).getStringCellValue(), header.getCell(3).getStringCellValue()));
		assertEquals(4, header.getLastCellNum());

		Row first = sheet.getRow(4);
		assertEquals("Alex N.", first.getCell(0).getStringCellValue());
		assertEquals("z5000001", first.getCell(1).getStringCellValue());
		// 7:04 UTC on 16 Oct is 6:04 pm in Sydney (daylight time)
		assertEquals(LocalDateTime.parse("2026-10-16T18:04:00"), first.getCell(2).getLocalDateTimeCellValue());
		assertEquals("Credential-verified", first.getCell(3).getStringCellValue());
		assertEquals("Sam K.", sheet.getRow(5).getCell(0).getStringCellValue());

		// A blank row, then the total
		Row total = sheet.getRow(7);
		assertEquals("Total verified attendees", total.getCell(0).getStringCellValue());
		assertEquals(2, (int) total.getCell(1).getNumericCellValue());
	}

	@Test
	void aNameThatLooksLikeAFormulaStaysText() throws IOException {
		Sheet sheet = sheetOf(export(List.of(
				new AttendanceExportRow("=HYPERLINK(\"http://evil.test\")", "z5000003", Instant.now()))));

		assertEquals(CellType.STRING, sheet.getRow(4).getCell(0).getCellType());
		assertEquals("=HYPERLINK(\"http://evil.test\")", sheet.getRow(4).getCell(0).getStringCellValue());
	}

	@Test
	void anEventWithNoVerifiedAttendeesStillHasAHeaderAndATotalOfZero() throws IOException {
		Sheet sheet = sheetOf(export(List.of()));

		assertEquals("Display name", sheet.getRow(3).getCell(0).getStringCellValue());
		assertEquals(0, (int) sheet.getRow(5).getCell(1).getNumericCellValue());
	}
}
