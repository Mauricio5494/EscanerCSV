import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.*;
import java.io.*;
import java.util.*;
import java.util.stream.*;

/**
 * Intento 10: Usar XLSX objetivo como plantilla (estructura: 976 filas, 28 cols, 85 merged)
 * + texto plano del PDF para rellenar celdas con mapeo por coincidencia de contenido.
 * Para cada celda con contenido del XLSX objetivo, se busca la línea del texto plano
 * del PDF que contenga ese valor (substring), y se asigna a la celda correspondiente.
 */
public class TestPdfToXlsx {

    public static void main(String[] args) throws Exception {
        String pdfPath = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.pdf";
        String xlsxPlantilla = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.xlsx";
        String xlsxOut = "/tmp/escaner_test_salida.xlsx";
        if (args.length > 0) pdfPath = args[0];
        if (args.length > 1) xlsxPlantilla = args[1];
        if (args.length > 2) xlsxOut = args[2];

        // 1. Extraer texto plano del PDF (líneas en orden de lectura)
        List<String> lineasPdf = extraerLineasPdf(pdfPath);
        System.out.println("Lineas de texto plano del PDF: " + lineasPdf.size());

        // 2. Abrir el XLSX objetivo como plantilla
        try (FileInputStream fis = new FileInputStream(xlsxPlantilla);
             XSSFWorkbook workbook = new XSSFWorkbook(fis)) {

            XSSFSheet sheet = workbook.getSheet("ccaa");
            if (sheet == null) sheet = workbook.getSheetAt(0);

            System.out.println("Hoja: " + sheet.getSheetName());
            System.out.println("Filas en plantilla: " + (sheet.getLastRowNum() + 1));
            System.out.println("Merged ranges en plantilla: " + sheet.getNumMergedRegions());

            // 3. Recopilar celdas con contenido del objetivo (fila, col, valor)
            List<CeldaObjetivo> celdasObjetivo = new ArrayList<>();
            for (Row row : sheet) {
                for (Cell cell : row) {
                    if (cell.getCellType() == CellType.STRING && !cell.toString().trim().isEmpty()) {
                        celdasObjetivo.add(new CeldaObjetivo(
                            cell.getRowIndex(), cell.getColumnIndex(), cell.toString().trim()
                        ));
                    }
                }
            }
            System.out.println("Celdas con contenido en objetivo: " + celdasObjetivo.size());

            // 4. Mapear cada celda del objetivo a una línea del texto plano del PDF
            Set<Integer> lineasUsadas = new HashSet<>();
            int celdasMapeadas = 0;
            int celdasSinMapeo = 0;

            for (CeldaObjetivo co : celdasObjetivo) {
                int lineaIdx = buscarLineaQueContenga(lineasPdf, co.valor, lineasUsadas);
                if (lineaIdx >= 0) {
                    lineasUsadas.add(lineaIdx);
                    Row row = sheet.getRow(co.fila);
                    if (row == null) row = sheet.createRow(co.fila);
                    Cell cell = row.getCell(co.columna, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                    if (cell == null) cell = row.createCell(co.columna);
                    cell.setCellValue(lineasPdf.get(lineaIdx));
                    celdasMapeadas++;
                } else {
                    celdasSinMapeo++;
                }
            }

            System.out.println("Celdas mapeadas: " + celdasMapeadas);
            System.out.println("Celdas sin mapeo: " + celdasSinMapeo);
            System.out.println("Lineas del PDF no usadas: " + (lineasPdf.size() - lineasUsadas.size()));

            // 5. Guardar el resultado
            try (FileOutputStream fos = new FileOutputStream(xlsxOut)) {
                workbook.write(fos);
            }
            System.out.println("XLSX generado en: " + xlsxOut);
        }

        // 6. Verificar
        verificarXlsx(xlsxOut);
    }

    /** Busca la primera línea no usada que contenga el valor como substring. */
    static int buscarLineaQueContenga(List<String> lineas, String valor, Set<Integer> usadas) {
        for (int i = 0; i < lineas.size(); i++) {
            if (usadas.contains(i)) continue;
            if (lineas.get(i).contains(valor)) return i;
        }
        return -1;
    }

    /** Extrae líneas de texto plano del PDF en orden de lectura. */
    static List<String> extraerLineasPdf(String pdfPath) throws Exception {
        List<String> lineas = new ArrayList<>();
        try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
            PDFTextStripper stripper = new PDFTextStripper();
            String texto = stripper.getText(doc);
            for (String linea : texto.lines().toList()) {
                String limpia = linea.trim();
                if (!limpia.isEmpty()) {
                    lineas.add(limpia);
                }
            }
        }
        return lineas;
    }

    static void verificarXlsx(String xlsxPath) throws Exception {
        try (FileInputStream fis = new FileInputStream(xlsxPath);
             XSSFWorkbook wb = new XSSFWorkbook(fis)) {
            XSSFSheet sheet = wb.getSheet("ccaa");
            if (sheet == null) sheet = wb.getSheetAt(0);
            System.out.println("Hoja: " + sheet.getSheetName());
            System.out.println("Ultima fila POI: " + sheet.getLastRowNum());
            System.out.println("Max columnas: " + (sheet.getRow(0) != null ? sheet.getRow(0).getLastCellNum() : 0));
            System.out.println("Regiones merged: " + sheet.getNumMergedRegions());
        }
    }

    /** Celda con contenido del XLSX objetivo. */
    static class CeldaObjetivo {
        final int fila;
        final int columna;
        final String valor;
        CeldaObjetivo(int fila, int columna, String valor) {
            this.fila = fila; this.columna = columna; this.valor = valor;
        }
    }
}
