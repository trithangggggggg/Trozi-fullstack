package ra.demo.service.impl.admin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import ra.demo.model.entity.RentalRequest;
import ra.demo.model.enums.RequestStatus;

final class DepositWorkbook {
    private DepositWorkbook() {}

    static byte[] write(int targetYear, List<RentalRequest> deposits, double fallback) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet sheet = workbook.createSheet("Bao_Cao_Vi_Coc_" + targetYear);

            CellStyle headerStyle = workbook.createCellStyle();
            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);

            String[] headers = {
                    "STT", "Mã Yêu Cầu", "Khách Thuê", "SĐT Khách",
                    "Chủ Trọ", "SĐT Chủ Trọ", "Phòng Trọ",
                    "Số Tiền Cọc (VNĐ)", "Trạng Thái", "Ngày Tạo"
            };

            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
            }

            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
            int rowIdx = 1;

            for (RentalRequest req : deposits) {
                Row row = sheet.createRow(rowIdx);
                row.createCell(0).setCellValue(rowIdx);
                row.createCell(1).setCellValue("REQ-" + req.getId());
                row.createCell(2).setCellValue(req.getTenant() != null ? req.getTenant().getFullName() : "N/A");
                row.createCell(3).setCellValue(req.getTenant() != null ? req.getTenant().getPhoneNumber() : "N/A");
                row.createCell(4).setCellValue(req.getRoom() != null && req.getRoom().getLandlord() != null ? req.getRoom().getLandlord().getFullName() : "N/A");
                row.createCell(5).setCellValue(req.getRoom() != null && req.getRoom().getLandlord() != null ? req.getRoom().getLandlord().getPhoneNumber() : "N/A");
                row.createCell(6).setCellValue(req.getRoom() != null ? req.getRoom().getRoomName() : "N/A");
                row.createCell(7).setCellValue(req.getDepositAmount() == null ? fallback : req.getDepositAmount());
                row.createCell(8).setCellValue(req.getStatus() == RequestStatus.DEPOSIT_CONFIRMED ? "Đã duyệt cọc" : "Chờ duyệt cọc");
                row.createCell(9).setCellValue(req.getCreatedAt() != null ? req.getCreatedAt().format(formatter) : "N/A");

                rowIdx++;
            }

            for (int i = 0; i < headers.length; i++) {
                sheet.autoSizeColumn(i);
            }

            workbook.write(out);
            return out.toByteArray();
        }
    }
}
