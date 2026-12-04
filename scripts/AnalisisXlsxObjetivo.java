import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import java.io.*;

/**
 * Analiza el XLSX objetivo: filas, columnas, merged ranges, contenido de celdas clave.
 */
public class AnalisisXlsxObjetivo {
    public static void main(String[] args) throws Exception {
        String xlsxPath = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.xlsx";
        try (FileInputStream fis = new FileInputStream(xlsxPath);
             XSSFWorkbook workbook = new XSSFWorkbook(fis)) {
            XSSFSheet sheet = workbook.getSheet("ccaa");
            if (sheet == null) {
                sheet = workbook.getSheetAt(0);
                System.out.println("Hoja 'ccaa' no encontrada, usando: " + sheet.getSheetName());
            } else {
                System.out.println("Hoja: " + sheet.getSheetName());
            }
            System.out.println("Ultima fila POI: " + (sheet.getLastRowNum() + 1));
            System.out.println("Regiones merged: " + sheet.getNumMergedRegions());

            int maxCols = 0;
            for (Row row : sheet) {
                maxCols = Math.max(maxCols, row.getLastCellNum());
            }
            System.out.println("Max columnas: " + maxCols);

            System.out.println("\n=== Primeras 15 filas ===");
            for (int i = 0; i < Math.min(15, sheet.getLastRowNum() + 1); i++) {
                Row row = sheet.getRow(i);
                if (row == null) continue;
                StringBuilder sb = new StringBuilder("F" + (i+1) + ": ");
                for (int j = 0; j < maxCols; j++) {
                    Cell cell = row.getCell(j);
                    String val = (cell != null) ? cell.toString() : "";
                    if (!val.isEmpty()) sb.append("[").append(val).append("@c").append(j).append("]");
                }
                System.out.println(sb);
            }

            System.out.println("\n=== Filas con contenido alrededor de la mitad ===");
            int mitad = sheet.getLastRowNum() / 2;
            for (int i = Math.max(0, mitad - 5); i <= Math.min(sheet.getLastRowNum(), mitad + 5); i++) {
                Row row = sheet.getRow(i);
                if (row == null) continue;
                StringBuilder sb = new StringBuilder("F" + (i+1) + ": ");
                for (int j = 0; j < maxCols; j++) {
                    Cell cell = row.getCell(j);
                    String val = (cell != null) ? cell.toString() : "";
                    if (!val.isEmpty()) sb.append("[").append(val).append("@c").append(j).append("]");
                }
                if (sb.length() > 6) System.out.println(sb);
            }

            System.out.println("\n=== Ultimas 10 filas ===");
            for (int i = Math.max(0, sheet.getLastRowNum() - 9); i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) continue;
                StringBuilder sb = new StringBuilder("F" + (i+1) + ": ");
                for (int j = 0; j < maxCols; j++) {
                    Cell cell = row.getCell(j);
                    String val = (cell != null) ? cell.toString() : "";
                    if (!val.isEmpty()) sb.append("[").append(val).append("@c").append(j).append("]");
                }
                System.out.println(sb);
            }

            System.out.println("\n=== Merged ranges (primeros 20) ===");
            int count = 0;
            for (CellRangeAddress range : sheet.getMergedRegions()) {
                if (count < 20) {
                    System.out.println("Merged: fila " + (range.getFirstRow()+1) + "-" + (range.getLastRow()+1) +
                                       " col " + (range.getFirstColumn()+1) + "-" + (range.getLastColumn()+1));
                }
                count++;
            }
            System.out.println("Total merged: " + count);
        }
    }
}
