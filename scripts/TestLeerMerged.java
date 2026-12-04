import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.*;
import java.io.*;

public class TestLeerMerged {
    public static void main(String[] args) throws Exception {
        String xlsxPath = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.xlsx";
        try (FileInputStream fis = new FileInputStream(xlsxPath);
             XSSFWorkbook wb = new XSSFWorkbook(fis)) {
            XSSFSheet sheet = wb.getSheet("ccaa");
            if (sheet == null) sheet = wb.getSheetAt(0);
            System.out.println("Hoja: " + sheet.getSheetName());
            System.out.println("Merged regions: " + sheet.getNumMergedRegions());
            for (CellRangeAddress r : sheet.getMergedRegions()) {
                System.out.printf("Fila %d-%d Col %d-%d%n", r.getFirstRow()+1, r.getLastRow()+1, r.getFirstColumn()+1, r.getLastColumn()+1);
            }
        }
    }
}
