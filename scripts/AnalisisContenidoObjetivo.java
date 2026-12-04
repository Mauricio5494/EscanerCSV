import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.*;
import java.io.*;

public class AnalisisContenidoObjetivo {
    public static void main(String[] args) throws Exception {
        String xlsxPath = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.xlsx";
        try (FileInputStream fis = new FileInputStream(xlsxPath);
             XSSFWorkbook wb = new XSSFWorkbook(fis)) {
            XSSFSheet sheet = wb.getSheet("ccaa");
            if (sheet == null) sheet = wb.getSheetAt(0);

            int filasConContenido = 0;
            int totalCeldasConContenido = 0;

            System.out.println("=== FILAS CON CONTENIDO (no vacías) ===");
            for (Row row : sheet) {
                boolean filaTieneContenido = false;
                int celdasConContenido = 0;
                for (Cell cell : row) {
                    if (cell.getCellType() == CellType.STRING && !cell.toString().trim().isEmpty()) {
                        filaTieneContenido = true;
                        celdasConContenido++;
                        totalCeldasConContenido++;
                    }
                }
                if (filaTieneContenido) {
                    filasConContenido++;
                    System.out.printf("Fila %d: %d celdas con contenido%n", row.getRowNum()+1, celdasConContenido);
                }
            }

            System.out.println("\n=== RESUMEN ===");
            System.out.println("Total filas: " + (sheet.getLastRowNum() + 1));
            System.out.println("Filas con contenido: " + filasConContenido);
            System.out.println("Total celdas con contenido: " + totalCeldasConContenido);
        }
    }
}
