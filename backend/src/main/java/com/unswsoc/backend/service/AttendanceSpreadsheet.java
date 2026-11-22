package com.unswsoc.backend.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import com.unswsoc.backend.dto.AttendanceExport;
import com.unswsoc.backend.dto.AttendanceExportRow;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Writes an attendance export as an Excel spreadsheet. The event's name and end time come first, so the file still
 * says which event it is if it's renamed; then one row per verified attendee with only the fields Arc requires, each
 * marked credential-verified; then the total.
 */
public final class AttendanceSpreadsheet {

	public static final String CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
	public static final String VERIFIED = "Credential-verified";

	// Check-in times are shown as they were on campus
	private static final ZoneId SYDNEY = ZoneId.of("Australia/Sydney");
	private static final DateTimeFormatter ENDED = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH);
	private static final int HEADER_ROW = 3;
	private static final String[] HEADERS = {"Display name", "zID", "Check-in time (Sydney)", "Verification"};
	// Fixed widths, in 1/256ths of a character: auto-sizing needs desktop font libraries the server may not have
	private static final int[] WIDTHS = {28 * 256, 12 * 256, 24 * 256, 22 * 256};

	private AttendanceSpreadsheet() {
	}

	public static byte[] write(AttendanceExport export) {
		try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			Sheet sheet = workbook.createSheet("Attendance");
			CellStyle bold = workbook.createCellStyle();
			Font boldFont = workbook.createFont();
			boldFont.setBold(true);
			bold.setFont(boldFont);
			CellStyle time = workbook.createCellStyle();
			time.setDataFormat(workbook.createDataFormat().getFormat("d mmm yyyy h:mm AM/PM"));

			Row title = sheet.createRow(0);
			title.createCell(0).setCellValue(export.eventTitle());
			title.getCell(0).setCellStyle(bold);
			sheet.createRow(1).createCell(0).setCellValue(
					"Ended " + ENDED.format(LocalDateTime.ofInstant(export.endsAt(), SYDNEY)) + " (Sydney time)");

			Row header = sheet.createRow(HEADER_ROW);
			for (int column = 0; column < HEADERS.length; column++) {
				header.createCell(column).setCellValue(HEADERS[column]);
				header.getCell(column).setCellStyle(bold);
				sheet.setColumnWidth(column, WIDTHS[column]);
			}

			int next = HEADER_ROW + 1;
			for (AttendanceExportRow attendee : export.attendees()) {
				Row row = sheet.createRow(next++);
				// Text cells, never formulas, so a name that starts with "=" stays a name
				row.createCell(0).setCellValue(attendee.displayName());
				row.createCell(1).setCellValue(attendee.studentId());
				row.createCell(2).setCellValue(LocalDateTime.ofInstant(attendee.checkedInAt(), SYDNEY));
				row.getCell(2).setCellStyle(time);
				row.createCell(3).setCellValue(VERIFIED);
			}

			Row total = sheet.createRow(next + 1);
			total.createCell(0).setCellValue("Total verified attendees");
			total.getCell(0).setCellStyle(bold);
			total.createCell(1).setCellValue(export.total());

			workbook.write(out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException("Couldn't write the attendance spreadsheet", e);
		}
	}
}
