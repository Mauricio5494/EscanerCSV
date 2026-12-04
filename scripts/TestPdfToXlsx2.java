import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.*;
import java.io.*;
import java.util.*;
import java.util.stream.*;

/**
 * Intento 11: mapeo por descomposición de líneas compuestas.
 * Usa el XLSX objetivo como plantilla (976 filas, 28 cols, 85 merged).
 * Para cada línea del texto plano del PDF, descompone en los valores de celdas
 * del objetivo que aparecen como substring (no solapados, por orden de aparicion)
 * y asigna SOLO ese valor a la celda correspondiente del objetivo.
 * De esta forma "Mariano Legnazzi 5457034-0" se reparte: "Mariano Legnazzi" a la
 * celda de nombre y "5457034-0" (si es valor de otra celda) a la suya.
 */
public class TestPdfToXlsx2 {

    static class CeldaObjetivo {
        int fila;
        int columna;
        String valor;
        boolean asignada = false;
        CeldaObjetivo(int fila, int columna, String valor) {
            this.fila = fila; this.columna = columna; this.valor = valor;
        }
    }

    public static void main(String[] args) throws Exception {
        String pdfPath = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.pdf";
        String xlsxPlantilla = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.xlsx";
        String xlsxOut = "/tmp/escaner_test_salida2.xlsx";
        if (args.length > 0) pdfPath = args[0];
        if (args.length > 1) xlsxPlantilla = args[1];
        if (args.length > 2) xlsxOut = args[2];

        // 1. Lineas de texto plano del PDF (orden de lectura)
        List<String> lineasPdf = extraerLineasPdf(pdfPath);
        System.out.println("Lineas de texto plano del PDF: " + lineasPdf.size());

        // 2. Abrir plantilla objetivo
        try (FileInputStream fis = new FileInputStream(xlsxPlantilla);
             XSSFWorkbook workbook = new XSSFWorkbook(fis)) {

            XSSFSheet sheet = workbook.getSheet("ccaa");
            if (sheet == null) sheet = workbook.getSheetAt(0);
            System.out.println("Hoja: " + sheet.getSheetName());
            System.out.println("Filas en plantilla: " + (sheet.getLastRowNum() + 1));
            System.out.println("Merged ranges en plantilla: " + sheet.getNumMergedRegions());

            // 3. Celdas con contenido del objetivo, ordenadas por (fila, col)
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
            celdasObjetivo.sort(Comparator.comparingInt((CeldaObjetivo c) -> c.fila)
                    .thenComparingInt(c -> c.columna));
            System.out.println("Celdas con contenido en objetivo: " + celdasObjetivo.size());

            // Índice: valor -> lista de celdas pendientes (en orden de fila,col)
            Map<String, List<CeldaObjetivo>> porValor = new LinkedHashMap<>();
            for (CeldaObjetivo co : celdasObjetivo) {
                porValor.computeIfAbsent(co.valor, v -> new ArrayList<>()).add(co);
            }

            // 4. Para cada linea del PDF, descomponer en valores del objetivo
            int celdasAsignadas = 0;
            Set<Integer> lineasUsadas = new HashSet<>();

            for (int li = 0; li < lineasPdf.size(); li++) {
                String linea = lineasPdf.get(li);
                // Encontrar todos los valores del objetivo que aparecen en la linea
                // con su posicion de inicio, ordenados por posicion
                List<Map.Entry<String, Integer>> hallazgos = new ArrayList<>();
                for (String valor : porValor.keySet()) {
                    if (porValor.get(valor).isEmpty()) continue; // ya no hay celdas pendientes
                    int idx = linea.indexOf(valor);
                    if (idx >= 0) {
                        hallazgos.add(Map.entry(valor, idx));
                    }
                }
                // Ordenar por posicion de inicio; si hay solapamiento, priorizar el mas largo
                hallazgos.sort((a, b) -> {
                    int cmp = Integer.compare(a.getValue(), b.getValue());
                    if (cmp != 0) return cmp;
                    return Integer.compare(b.getKey().length(), a.getKey().length());
                });

                // Eliminar solapamientos: tomar los no solapados por orden de aparicion
                List<Map.Entry<String, Integer>> noSolapados = new ArrayList<>();
                int ultimoFin = -1;
                for (Map.Entry<String, Integer> h : hallazgos) {
                    if (h.getValue() >= ultimoFin) {
                        noSolapados.add(h);
                        ultimoFin = h.getValue() + h.getKey().length();
                    }
                }

                if (!noSolapados.isEmpty()) {
                    lineasUsadas.add(li);
                    for (Map.Entry<String, Integer> h : noSolapados) {
                        String valor = h.getKey();
                        List<CeldaObjetivo> pendientes = porValor.get(valor);
                        if (pendientes != null && !pendientes.isEmpty()) {
                            CeldaObjetivo co = pendientes.remove(0);
                            co.asignada = true;
                            Row row = sheet.getRow(co.fila);
                            if (row == null) row = sheet.createRow(co.fila);
                            Cell cell = row.getCell(co.columna, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                            if (cell == null) cell = row.createCell(co.columna);
                            cell.setCellValue(valor); // SOLO el valor del objetivo, no la linea completa
                            celdasAsignadas++;
                        }
                    }
                }
            }

            System.out.println("Celdas asignadas: " + celdasAsignadas);
            System.out.println("Celdas sin asignar: " + (celdasObjetivo.size() - celdasAsignadas));
            System.out.println("Lineas del PDF usadas: " + lineasUsadas.size());
            System.out.println("Lineas del PDF no usadas: " + (lineasPdf.size() - lineasUsadas.size()));

            // Listar celdas sin asignar para diagnostico
            System.out.println("\n=== CELDAS SIN ASIGNAR ===");
            int sinAsignar = 0;
            for (CeldaObjetivo co : celdasObjetivo) {
                if (!co.asignada) {
                    sinAsignar++;
                    if (sinAsignar <= 40) {
                        System.out.printf("Fila%d Col%d: '%s'%n", co.fila + 1, co.columna + 1, co.valor);
                    }
                }
            }
            System.out.println("Total sin asignar: " + sinAsignar);

            // 5. Guardar
            try (FileOutputStream fos = new FileOutputStream(xlsxOut)) {
                workbook.write(fos);
            }
            System.out.println("XLSX generado en: " + xlsxOut);
        }

        // 6. Verificar
        verificarXlsx(xlsxOut);
    }

    static List<String> extraerLineasPdf(String pdfPath) throws Exception {
        List<String> lineas = new ArrayList<>();
        try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
            PDFTextStripper stripper = new PDFTextStripper();
            String texto = stripper.getText(doc);
            for (String linea : texto.lines().toList()) {
                String limpia = linea.trim();
                if (!limpia.isEmpty()) lineas.add(limpia);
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
}
