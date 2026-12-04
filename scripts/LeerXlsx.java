import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.FileInputStream;

public class LeerXlsx {
    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.out.println("Uso: java LeerXlsx <archivo.xlsx>");
            return;
        }
        try (FileInputStream fis = new FileInputStream(args[0]);
             XSSFWorkbook wb = new XSSFWorkbook(fis)) {
            for (int s = 0; s < wb.getNumberOfSheets(); s++) {
                Sheet sheet = wb.getSheetAt(s);
                System.out.println("=== Hoja: " + sheet.getSheetName() + " ===");
                for (Row row : sheet) {
                    StringBuilder sb = new StringBuilder();
                    for (Cell cell : row) {
                        switch (cell.getCellType()) {
                            case STRING -> sb.append(cell.getStringCellValue());
                            case NUMERIC -> sb.append(cell.getNumericCellValue());
                            case BOOLEAN -> sb.append(cell.getBooleanCellValue());
                            default -> sb.append("");
                        }
                        sb.append(" | ");
                    }
                    System.out.println(sb);
                }
            }
        }
    }
}
