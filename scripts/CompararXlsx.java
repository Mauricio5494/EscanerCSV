import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.*;
import java.io.*;

public class CompararXlsx {
    public static void main(String[] args) throws Exception {
        String objetivoPath = args.length > 0 ? args[0] : "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.xlsx";
        String generadoPath = args.length > 1 ? args[1] : "/tmp/escaner_test_salida.xlsx";

        try (FileInputStream fis1 = new FileInputStream(objetivoPath);
             XSSFWorkbook wb1 = new XSSFWorkbook(fis1);
             FileInputStream fis2 = new FileInputStream(generadoPath);
             XSSFWorkbook wb2 = new XSSFWorkbook(fis2)) {

            XSSFSheet s1 = wb1.getSheet("ccaa");
            XSSFSheet s2 = wb2.getSheet("ccaa");

            int filas1 = s1.getLastRowNum() + 1;
            int filas2 = s2.getLastRowNum() + 1;
            System.out.println("Objetivo filas: " + filas1 + ", Generado filas: " + filas2);
            System.out.println("Objetivo merged: " + s1.getNumMergedRegions() + ", Generado merged: " + s2.getNumMergedRegions());

            int celdasDiferentes = 0;
            int celdasComparadas = 0;
            int celdasVaciasAmbas = 0;

            int maxFilas = Math.max(filas1, filas2);
            int maxCols = 28;

            for (int r = 0; r < maxFilas; r++) {
                Row row1 = s1.getRow(r);
                Row row2 = s2.getRow(r);
                for (int c = 0; c < maxCols; c++) {
                    Cell cel1 = row1 != null ? row1.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL) : null;
                    Cell cel2 = row2 != null ? row2.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL) : null;

                    String v1 = cel1 != null ? cel1.toString().trim() : "";
                    String v2 = cel2 != null ? cel2.toString().trim() : "";

                    if (v1.isEmpty() && v2.isEmpty()) {
                        celdasVaciasAmbas++;
                        continue;
                    }

                    celdasComparadas++;
                    if (!v1.equals(v2)) {
                        celdasDiferentes++;
                        if (celdasDiferentes <= 30) {
                            System.out.printf("DIF Fila%d Col%d: objetivo='%s' generado='%s'%n",
                                r+1, c+1, v1, v2);
                        }
                    }
                }
            }

            System.out.println("\n=== RESUMEN ===");
            System.out.println("Celdas comparadas (no vacías en ambas): " + celdasComparadas);
            System.out.println("Celdas vacías en ambas: " + celdasVaciasAmbas);
            System.out.println("Celdas diferentes: " + celdasDiferentes);
            if (celdasComparadas > 0) {
                double porcentaje = 100.0 * (celdasComparadas - celdasDiferentes) / celdasComparadas;
                System.out.printf("Coincidencia: %.2f%%%n", porcentaje);
            }
        }
    }
}
