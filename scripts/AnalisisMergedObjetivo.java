import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import java.io.*;
import java.util.*;

public class AnalisisMergedObjetivo {
    public static void main(String[] args) throws Exception {
        String xlsxPath = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.xlsx";
        try (FileInputStream fis = new FileInputStream(xlsxPath);
             XSSFWorkbook workbook = new XSSFWorkbook(fis)) {
            XSSFSheet sheet = workbook.getSheet("ccaa");
            if (sheet == null) sheet = workbook.getSheetAt(0);

            System.out.println("Hoja: " + sheet.getSheetName());
            System.out.println("Filas: " + (sheet.getLastRowNum() + 1));
            System.out.println("Merged regions: " + sheet.getNumMergedRegions());

            // Construir mapa de celdas por (fila, col) para lookup rápido
            Map<String, String> contenido = new HashMap<>();
            int maxCols = 0;
            for (Row row : sheet) {
                maxCols = Math.max(maxCols, row.getLastCellNum());
                for (Cell cell : row) {
                    String key = cell.getRowIndex() + "," + cell.getColumnIndex();
                    contenido.put(key, cell.toString());
                }
            }

            System.out.println("\n=== TODAS LAS " + sheet.getNumMergedRegions() + " MERGED RANGES ===");
            int idx = 1;
            for (CellRangeAddress range : sheet.getMergedRegions()) {
                int fr = range.getFirstRow(); int lr = range.getLastRow();
                int fc = range.getFirstColumn(); int lc = range.getLastColumn();
                String celdaOrigen = contenido.getOrDefault(fr + "," + fc, "(vacía)");
                String tipo = (fr == lr) ? "HORIZONTAL" : (fc == lc) ? "VERTICAL" : "AMBOS";
                int ancho = lc - fc + 1;
                int alto = lr - fr + 1;
                System.out.printf("%3d. Fila %d-%d Col %d-%d | %s | %dx%d celdas | origen='%s'%n",
                    idx, fr+1, lr+1, fc+1, lc+1, tipo, ancho, alto, celdaOrigen);
                idx++;
            }

            // Analizar patrón: filas con múltiples merged horizontales
            System.out.println("\n=== FILAS CON MÚLTIPLES MERGED HORIZONTALES ===");
            Map<Integer, List<CellRangeAddress>> mergedPorFila = new HashMap<>();
            for (CellRangeAddress range : sheet.getMergedRegions()) {
                if (range.getFirstRow() == range.getLastRow()) {
                    mergedPorFila.computeIfAbsent(range.getFirstRow(), k -> new ArrayList<>()).add(range);
                }
            }
            for (Map.Entry<Integer, List<CellRangeAddress>> e : mergedPorFila.entrySet()) {
                if (e.getValue().size() > 1) {
                    System.out.print("Fila " + (e.getKey()+1) + ": ");
                    for (CellRangeAddress r : e.getValue()) {
                        System.out.print("col " + (r.getFirstColumn()+1) + "-" + (r.getLastColumn()+1) + "  ");
                    }
                    System.out.println();
                }
            }

            // Analizar patrón de merged verticales
            System.out.println("\n=== MERGED VERTICALES (múltiples filas) ===");
            for (CellRangeAddress range : sheet.getMergedRegions()) {
                if (range.getFirstRow() != range.getLastRow() && range.getFirstColumn() == range.getLastColumn()) {
                    String celda = contenido.getOrDefault(range.getFirstRow() + "," + range.getFirstColumn(), "(vacía)");
                    System.out.printf("Col %d: filas %d-%d, valor='%s'%n",
                        range.getFirstColumn()+1, range.getFirstRow()+1, range.getLastRow()+1, celda);
                }
            }
        }
    }
}
